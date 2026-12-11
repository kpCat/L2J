package org.l2jmobius.gameserver.phantoms.combat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** A committed entry refers to the original course, terminal chain and verified generation.
 * Membership is switched only after the immutable entry is durable. No episode is copied or reweighted. */
final class AcademyRepository implements AutoCloseable
{
	private static final int INDEX_LIMIT = 1024 * 1024;
	private static final int MEMBER_LIMIT = AcademyKnowledge.CURRICULUM_MAX_BYTES + 8 * 1024 * 1024;
	private static final String INDEX = "ACADEMY_MEMBERS/066/1\n";
	private static final String SCHEMA = "ACADEMY_CONTRIBUTION/066/1";
	private final Path root;
	private final Path members;
	private final FileChannel channel;
	private final FileLock lock;

	record Contribution(String course, String compatibility, String manifest, String terminal, String generation,
		Set<String> closed, List<String> rows, Map<String, Integer> coverage, String fit, List<Witness> witnesses)
	{
		Contribution(String course, String compatibility, String manifest, String terminal, String generation,
			Set<String> closed, List<String> rows, Map<String, Integer> coverage, String fit)
		{ this(course, compatibility, manifest, terminal, generation, closed, rows, coverage, fit, List.of()); }

		Contribution(String course, String compatibility, String manifest, String terminal, String generation,
			Set<String> closed, List<String> rows, Map<String, Integer> coverage)
		{ this(course, compatibility, manifest, terminal, generation, closed, rows, coverage, digest(new AcademyFitHistory().encode())); }

		Contribution
		{
			if (!(course.matches("(?:06[67]-[A-Za-z0-9][A-Za-z0-9_-]{0,31}|069-(?:course069a|qa069))")
				|| course.startsWith("070-") && AcademyProgram070.segmentName(course.substring(4)))
				|| !List.of(compatibility, manifest, terminal, generation, fit).stream().allMatch(s -> s.matches("[0-9a-f]{64}")))
			{ throw new IllegalArgumentException("ACADEMY_CONTRIBUTION_KEY"); }
			closed = Set.copyOf(closed);
			rows = List.copyOf(rows);
			coverage = Map.copyOf(coverage);
			witnesses = List.copyOf(witnesses);
			final var bound = new HashSet<String>();
			final var published = Set.copyOf(rows);
			final var accepted = new HashSet<String>();
			for (var witness : witnesses)
			{
				if (!bound.add(witness.objective())) { throw new IllegalArgumentException("ACADEMY_WITNESS_BINDING"); }
				if (witness.verified() && published.contains(witness.row())) { accepted.add(witness.objective()); }
			}
			if (!witnesses.isEmpty() && (!accepted.equals(closed) || !Set.copyOf(localRows(witnesses)).equals(published)))
			{ throw new IllegalArgumentException("ACADEMY_WITNESS_COVERAGE"); }
			if (closed.stream().anyMatch(key -> !field(key)) || coverage.entrySet().stream().anyMatch(e -> !field(e.getKey()) || e.getValue() < 0)
				|| rows.stream().anyMatch(s -> s.contains("\n") || s.contains("\r") || s.split("\t", -1).length < 3))
			{ throw new IllegalArgumentException("ACADEMY_CONTRIBUTION_CONTENT"); }
		}

		String encode()
		{
			final var out = new StringBuilder(String.join("\t", SCHEMA, course, compatibility, manifest, terminal, generation, fit)).append('\n');
			new TreeSet<>(closed).forEach(id -> out.append("closed\t").append(id).append('\n'));
			new TreeMap<>(coverage).forEach((key, value) -> out.append("coverage\t").append(key).append('\t').append(value).append('\n'));
			rows.stream().sorted().forEach(row -> out.append("row\t").append(row).append('\n'));
			final Set<String> published = Set.copyOf(rows);
			witnesses.stream().map(Witness::row).filter(row -> !published.contains(row)).distinct().sorted()
				.forEach(row -> out.append("claim\t").append(row).append('\n'));
			witnesses.stream().sorted(Comparator.comparing(Witness::objective)).forEach(w -> out.append(w.encode()).append('\n'));
			return CombatTrainingCourseLedger.seal(out.toString());
		}

		static Contribution parse(String text) throws IOException
		{
			final var lines = CombatTrainingCourseLedger.checked(text).lines().iterator();
			final String[] header = lines.next().split("\t", -1);
			if (header.length != 7 || !header[0].equals(SCHEMA)) { throw new IOException("ACADEMY_CONTRIBUTION_SCHEMA"); }
			final var closed = new TreeSet<String>();
			final var rows = new ArrayList<String>();
			final var byDigest = new HashMap<String, String>();
			final var witnesses = new ArrayList<Witness>();
			final var counts = new TreeMap<String, Integer>();
			while (lines.hasNext())
			{
				final String line = lines.next();
				if (line.startsWith("closed\t")) { closed.add(line.substring(7)); }
				else if (line.startsWith("row\t"))
				{
					final String row = line.substring(4);
					rows.add(row);
					byDigest.put(digest(row), row);
				}
				else if (line.startsWith("witness\t")) { witnesses.add(Witness.parse(line, byDigest)); }
				else if (line.startsWith("claim\t")) { final String row = line.substring(6); byDigest.put(digest(row), row); }
				else if (line.startsWith("negative\t")) { witnesses.add(Witness.parse(line, byDigest)); }
				else if (line.startsWith("coverage\t"))
				{
					final String[] fields = line.split("\t");
					if (fields.length != 3) { throw new IOException("ACADEMY_CONTRIBUTION_COUNT"); }
					counts.put(fields[1], Integer.valueOf(fields[2]));
				}
				else { throw new IOException("ACADEMY_CONTRIBUTION_ROW"); }
			}
			final var result = new Contribution(header[1], header[2], header[3], header[4], header[5], closed, rows, counts, header[6], witnesses);
			if (!result.encode().equals(text)) { throw new IOException("ACADEMY_CONTRIBUTION_CANONICAL"); }
			return result;
		}
	}

	enum Verdict { VERIFIED, BLIND_REJECTED, PREVIOUS_REJECTED }

	/** The frozen prediction and its actual decisive holdout, including a failed comparison with the previous generation. */
	record Witness(String objective, String row, Map<Long, Double> blind, Verdict verdict)
	{
		Witness(String objective, String row, Map<Long, Double> blind) { this(objective, row, blind, Verdict.VERIFIED); }

		Witness
		{
			blind = Map.copyOf(blind);
			if (!field(objective) || row == null || row.contains("\r") || row.contains("\n") || row.split("\t", -1).length != 5 || verdict == null || blind.size() != 24
				|| blind.values().stream().anyMatch(x -> !Double.isFinite(x)))
			{ throw new IllegalArgumentException("ACADEMY_WITNESS_FORMAT"); }
		}

		boolean verified() { return verdict == Verdict.VERIFIED; }

		boolean supports(double prediction)
		{
			if (!verified()) { return false; }
			if (AcademyKnowledge.probabilityFeature(row)) { return AcademyAdaptivePlanner.probabilityHoldout(prediction, null, List.copyOf(blind.values())); }
			if (row.startsWith("CHOICE\t") || row.startsWith("SEQUENCE\t") || row.startsWith("GROUP\t"))
			{ return prediction == prediction(row); }
			return AcademyAdaptivePlanner.calibrated(row.startsWith("COMPONENT\t"), prediction, List.copyOf(blind.values()));
		}

		String encode()
		{
			final var out = new StringBuilder(verified() ? "witness\t" : "negative\t" + verdict + "\t").append(objective).append('\t').append(digest(row));
			new TreeMap<>(blind).forEach((seed, observation) -> out.append('\t').append(seed).append('=').append(observation));
			return out.toString();
		}

		static Witness parse(String line, Map<String, String> rows) throws IOException
		{
			final String[] f = line.split("\t", -1);
			final int offset = f[0].equals("negative") ? 1 : 0;
			if (f.length != 27 + offset || !rows.containsKey(f[2 + offset])) { throw new IOException("ACADEMY_WITNESS_BINDING"); }
			final var samples = new TreeMap<Long, Double>();
			for (int n = 3 + offset; n < f.length; n++)
			{
				final String[] pair = f[n].split("=", -1);
				if (pair.length != 2 || samples.put(Long.valueOf(pair[0]), Double.valueOf(pair[1])) != null)
				{ throw new IOException("ACADEMY_WITNESS_SEED"); }
			}
			return new Witness(f[1 + offset], rows.get(f[2 + offset]), samples, offset == 0 ? Verdict.VERIFIED : Verdict.valueOf(f[1]));
		}
	}

	static List<String> localRows(List<Witness> witnesses)
	{
		final var rows = new TreeMap<String, String>();
		final var disputed = new HashSet<String>();
		final var rejected = new HashMap<String, Set<Double>>();
		for (var w : witnesses)
		{
			final String feature = key(w.row());
			if (!w.verified()) { rejected.computeIfAbsent(feature, ignored -> new HashSet<>()).add(prediction(w.row())); continue; }
			final String prior = rows.putIfAbsent(feature, w.row());
			if (prior != null && !prior.equals(w.row())) { disputed.add(feature); }
		}
		disputed.forEach(rows::remove);
		rows.entrySet().removeIf(e -> rejected.getOrDefault(e.getKey(), Set.of()).contains(prediction(e.getValue())));
		return List.copyOf(rows.values());
	}

	static String key(String row) { return row.substring(0, row.indexOf('\t', row.indexOf('\t') + 1)); }
	private static double prediction(String row) { return Double.parseDouble(row.split("\t", 5)[2]); }

	record Snapshot(List<String> members, Set<String> closed, List<String> rows, Map<String, Long> coverage, Set<String> conflicts,
		AcademyFitHistory fit, Map<String, AcademyContinuation.State> continuation)
	{
		String proof() { return digest(String.join("\n", members) + "\n"); }
	}

	private static boolean field(String key)
	{
		return !key.isBlank() && key.length() <= 1024 && key.chars().noneMatch(Character::isISOControl);
	}

	static String compatibility(String engine, String stock, String trainer)
	{
		return digest("academy/protocol/067/1\n" + engine + "\n" + stock + "\n" + trainer + "\n");
	}

	static AcademyRepository open(Path path) throws IOException
	{
		final Path root = AcademyCampaign.plain(path);
		final var channel = FileChannel.open(root.resolve("repository.lock"), StandardOpenOption.WRITE, StandardOpenOption.CREATE, NOFOLLOW_LINKS);
		try
		{
			final FileLock lock;
			try { lock = channel.tryLock(); }
			catch (OverlappingFileLockException busy) { throw new IOException("ACADEMY_REPOSITORY_BUSY", busy); }
			if (lock == null) { throw new IOException("ACADEMY_REPOSITORY_BUSY"); }
			return new AcademyRepository(root, channel, lock);
		}
		catch (IOException | RuntimeException failure) { channel.close(); throw failure; }
	}

	/** Immutable member files allow a dry plan to follow one atomically committed index without a writer lease. */
	static Snapshot readSnapshot(Path path, String scope) throws IOException
	{
		return new AcademyRepository(AcademyCampaign.plain(path), null, null).snapshot(scope);
	}

	record VerifiedMember(Contribution contribution, AcademyContinuation.Archive archive, String pin, String raw, String fit) { }

	static VerifiedMember verifiedMember(Path root, String id) throws IOException
	{
		final var repository = new AcademyRepository(AcademyCampaign.plain(root), null, null);
		final String pin = repository.index().get(id);
		if (pin == null || !id.equals("069-course069a")) { throw new IOException("ACADEMY_070_SOURCE_MEMBER_MISSING"); }
		final String raw = read(repository.members.resolve(id + ".tsv"), MEMBER_LIMIT);
		final var contribution = Contribution.parse(raw);
		final String fit = read(repository.members.resolve(id + ".fit"), AcademyFitHistory.LIMIT);
		if (!digest(raw).equals(pin) || !contribution.course().equals(id) || !digest(fit).equals(contribution.fit()))
		{ throw new IOException("ACADEMY_070_SOURCE_MEMBER_DIGEST"); }
		return new VerifiedMember(contribution, AcademyContinuation.Archive.parse(fit), pin, raw, fit);
	}

	private AcademyRepository(Path root, FileChannel channel, FileLock lock) throws IOException
	{
		this.root = root;
		this.channel = channel;
		this.lock = lock;
		members = root.resolve("members");
		if (lock == null) { AcademyCampaign.plain(members); return; }
		if (Files.notExists(members, NOFOLLOW_LINKS)) { Files.createDirectory(members); }
		AcademyCampaign.plain(members);
		if (Files.notExists(root.resolve("membership.tsv"), NOFOLLOW_LINKS))
		{
			try (var existing = Files.list(members))
			{
				if (existing.findAny().isPresent()) { throw new IOException("ACADEMY_MEMBERSHIP_MISSING"); }
			}
			AcademyCourseStorage.seal(root.resolve("membership.tsv"), CombatTrainingCourseLedger.seal(INDEX), INDEX_LIMIT);
		}
	}

	private TreeMap<String, String> index() throws IOException
	{
		final var result = new TreeMap<String, String>();
		final String body = CombatTrainingCourseLedger.checked(read(root.resolve("membership.tsv"), INDEX_LIMIT));
		if (!body.startsWith(INDEX)) { throw new IOException("ACADEMY_MEMBERSHIP_SCHEMA"); }
		for (String line : body.substring(INDEX.length()).lines().toList())
		{
			final String[] fields = line.split("\t", -1);
		if (fields.length != 2 || !fields[0].matches("(?:06[67]-[A-Za-z0-9][A-Za-z0-9_-]{0,31}|069-(?:course069a|qa069))") || !fields[1].matches("[0-9a-f]{64}")
				|| result.putIfAbsent(fields[0], fields[1]) != null) { throw new IOException("ACADEMY_MEMBERSHIP_FORMAT"); }
		}
		return result;
	}

	void commit(Contribution value) throws IOException
	{ commit(value, new AcademyFitHistory().encode()); }

	void commit(Contribution value, String fit) throws IOException
	{
		if (!value.fit().equals(digest(fit))) { throw new IOException("ACADEMY_FIT_PRIOR_DIGEST"); }
		final var index = index();
		final String body = value.encode();
		final String pin = digest(body);
		final String previous = index.putIfAbsent(value.course(), pin);
		if (previous != null && !previous.equals(pin)) { throw new IOException("ACADEMY_COURSE_ID_CONFLICT"); }
		final Path entry = members.resolve(value.course() + ".tsv");
		if (previous != null)
		{
			if (!read(entry, MEMBER_LIMIT).equals(body) || !read(members.resolve(value.course() + ".fit"), AcademyFitHistory.LIMIT).equals(fit))
			{ throw new IOException("ACADEMY_CONTRIBUTION_CONFLICT"); }
			return;
		}
		for (String id : index.keySet())
		{
			if (id.equals(value.course())) { continue; }
			final String existing = read(members.resolve(id + ".tsv"), MEMBER_LIMIT);
			if (!digest(existing).equals(index.get(id))) { throw new IOException("ACADEMY_CONTRIBUTION_CHECKSUM"); }
			if (Contribution.parse(existing).manifest().equals(value.manifest())) { throw new IOException("ACADEMY_DUPLICATE_COURSE_PROOF"); }
		}
		final var continuation = AcademyContinuation.Archive.parse(fit).states();
		if (!continuation.isEmpty())
		{
			index.remove(value.course());
			final var prior = snapshot(value.compatibility(), index).continuation();
			index.put(value.course(), pin);
			for (var next : continuation.entrySet())
			{
				final var parent = prior.get(next.getKey());
				if (!next.getValue().parent().equals(parent == null ? AcademyContinuation.EMPTY : parent.pin())
					|| parent != null && (parent.terminal() || !parent.binding().equals(next.getValue().binding())))
				{ throw new IOException("ACADEMY_CONTINUATION_CONFLICT"); }
			}
		}
		AcademyCourseStorage.seal(members.resolve(value.course() + ".fit"), fit, AcademyFitHistory.LIMIT);
		AcademyCourseStorage.seal(entry, body, MEMBER_LIMIT);
		final var next = new StringBuilder(INDEX);
		index.forEach((key, hash) -> next.append(key).append('\t').append(hash).append('\n'));
		AcademyCourseStorage.atomicWrite(root.resolve("membership.tsv"), CombatTrainingCourseLedger.seal(next.toString()), INDEX_LIMIT, true);
	}

	Snapshot snapshot(String compatibility) throws IOException
	{ return snapshot(compatibility, index()); }

	private Snapshot snapshot(String compatibility, Map<String, String> selected) throws IOException
	{
		final var membership = new ArrayList<String>();
		final var closed = new TreeSet<String>();
		final var rows = new TreeMap<String, String>();
		final var conflicts = new TreeSet<String>();
		final var offers = new TreeMap<String, List<Offer>>();
		final var covered = new TreeMap<String, Long>();
		final var proofs = new HashSet<String>();
		final var accumulated = new AcademyFitHistory();
		final Map<String, Map<String, AcademyContinuation.State>> revisions = new TreeMap<>();
		int offerCount = 0;
		for (var entry : selected.entrySet())
		{
			final String body = read(members.resolve(entry.getKey() + ".tsv"), MEMBER_LIMIT);
			if (!digest(body).equals(entry.getValue())) { throw new IOException("ACADEMY_CONTRIBUTION_CHECKSUM"); }
			final var value = Contribution.parse(body);
			if (!entry.getKey().equals(value.course())) { throw new IOException("ACADEMY_MEMBER_BINDING"); }
			if (!value.compatibility().equals(compatibility)) { continue; }
			if (!proofs.add(value.manifest())) { throw new IOException("ACADEMY_DUPLICATE_COURSE_PROOF"); }
			final String history = read(members.resolve(value.course() + ".fit"), AcademyFitHistory.LIMIT);
			if (!digest(history).equals(value.fit())) { throw new IOException("ACADEMY_FIT_PRIOR_DIGEST"); }
			final var archive = AcademyContinuation.Archive.parse(history);
			accumulated.merge(archive.fit());
			archive.states().forEach((id, state) -> revisions.computeIfAbsent(id, ignored -> new TreeMap<>()).put(state.pin(), state));
			membership.add(entry.getKey() + "\t" + entry.getValue());
			closed.addAll(value.closed());
			value.coverage().forEach((key, n) -> covered.merge(key, n.longValue(), Math::addExact));
			for (Offer offer : offers(value))
			{
				offers.computeIfAbsent(key(offer.row()), ignored -> new ArrayList<>()).add(offer);
				offerCount++;
			}
			if (covered.size() > 262144 || closed.size() > 500000 || offers.size() > AcademyKnowledge.CURRICULUM_MAX_ROWS || offerCount > 262144)
			{ throw new IOException("ACADEMY_GLOBAL_INDEX_BUDGET"); }
		}
		final var disputed = new HashSet<String>();
		final var supported = new HashSet<String>();
		for (var feature : offers.entrySet())
		{
			final var claims = feature.getValue();
			final String winner = resolve(claims);
			if (winner == null) { conflicts.add(feature.getKey()); }
			else { rows.put(feature.getKey(), winner); }
			for (var claim : claims)
			{
				disputed.addAll(claim.ids());
				if (winner != null)
				{
					if (claim.facts().isEmpty() && claim.row().equals(winner)) { supported.addAll(claim.ids()); }
					else { claim.facts().stream().filter(w -> w.verified() && (w.row().equals(winner) || w.supports(prediction(winner))))
						.forEach(w -> supported.add(w.objective())); }
				}
			}
		}
		disputed.removeAll(supported);
		closed.removeAll(disputed);
		closed.addAll(supported);
		return new Snapshot(List.copyOf(membership), Set.copyOf(closed), List.copyOf(rows.values()), Map.copyOf(covered), Set.copyOf(conflicts),
			accumulated, AcademyContinuation.latest(revisions));
	}

	static List<Offer> offers(Contribution value)
	{
		final var witnesses = value.witnesses().stream().collect(java.util.stream.Collectors.groupingBy(Witness::row));
		final var courseRows = new TreeSet<>(value.rows());
		courseRows.addAll(witnesses.keySet());
		final var offers = new ArrayList<Offer>();
		for (String row : courseRows)
		{
			final var facts = witnesses.getOrDefault(row, List.of());
			final var objectives = facts.isEmpty() ? value.closed() : facts.stream().map(Witness::objective).collect(java.util.stream.Collectors.toSet());
			offers.add(new Offer(value.course(), row, facts, objectives));
		}
		return offers;
	}

	record Offer(String course, String row, List<Witness> facts, Set<String> ids)
	{
		boolean hasVerified() { return facts.isEmpty() || facts.stream().anyMatch(Witness::verified); }
	}

	/** Count at most one independent vote per course or connected group of courses sharing any stock-blind seed. */
	private static List<List<Offer>> independent(List<Offer> claims)
	{
		final var cohorts = new ArrayList<List<Offer>>();
		final var owners = new HashMap<Long, List<Offer>>();
		final var courses = new HashMap<String, List<Offer>>();
		for (Offer claim : claims)
		{
			final var seeds = new TreeSet<Long>();
			claim.facts().forEach(w -> seeds.addAll(w.blind().keySet()));
			final Set<List<Offer>> overlaps = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
			if (courses.containsKey(claim.course())) { overlaps.add(courses.get(claim.course())); }
			for (long seed : seeds) { if (owners.containsKey(seed)) { overlaps.add(owners.get(seed)); } }
			final var group = new ArrayList<Offer>();
			for (var previous : cohorts)
			{
				if (overlaps.contains(previous)) { group.addAll(previous); }
			}
			cohorts.removeIf(overlaps::contains);
			group.add(claim);
			cohorts.add(group);
			for (Offer member : group)
			{
				courses.put(member.course(), group);
				member.facts().forEach(w -> w.blind().keySet().forEach(seed -> owners.put(seed, group)));
			}
		}
		return cohorts;
	}

	static String resolve(List<Offer> claims)
	{
		final String first = claims.getFirst().row();
		final boolean negative = claims.stream().anyMatch(c -> c.facts().stream().anyMatch(w -> !w.verified()));
		if (!negative && claims.stream().allMatch(c -> c.row().equals(first))) { return first; }
		// Candidates must have been verified somewhere. A rejected prediction cannot promote itself.
		if (claims.size() > 256) { return null; }
		final var candidates = new TreeMap<Double, String>();
		for (Offer c : claims)
		{
			if (c.hasVerified()) { candidates.merge(prediction(c.row()), c.row(), (a, b) -> a.compareTo(b) <= 0 ? a : b); }
		}
		if (candidates.size() == 1 && claims.stream().noneMatch(c -> prediction(c.row()) == candidates.firstKey()
			&& c.facts().stream().anyMatch(w -> !w.verified()))) { return candidates.firstEntry().getValue(); }
		final var groups = independent(claims);
		String best = null;
		Set<Integer> bestVoters = Set.of();
		double bestError = Double.POSITIVE_INFINITY;
		boolean ambiguous = false;
		final var winners = new ArrayList<Map.Entry<Double, String>>();
		final var replicated = new HashMap<Double, Set<Integer>>();
		int maximum = 0;
		for (var candidate : candidates.entrySet())
		{
			final double point = candidate.getKey();
			final var voters = new TreeSet<Integer>();
			int eligible = 0;
			for (int i = 0; i < groups.size(); i++)
			{
				final var group = groups.get(i);
				// An unrelated rejected point does not enter this comparison's denominator.
				if (group.stream().noneMatch(c -> c.hasVerified() || prediction(c.row()) == point)) { continue; }
				eligible++;
				if (group.stream().anyMatch(Offer::hasVerified) && group.stream().allMatch(c -> !c.facts().isEmpty() &&
					c.facts().stream().allMatch(w -> w.verified() ? w.supports(point) : prediction(w.row()) != point))) { voters.add(i); }
			}
			if (voters.size() < 2 || voters.size() * 2 <= eligible || voters.size() < maximum) { continue; }
			if (voters.size() > maximum) { winners.clear(); maximum = voters.size(); }
			winners.add(candidate);
			replicated.put(point, voters);
		}
		for (var candidate : winners)
		{
			final var voters = replicated.get(candidate.getKey());
			if (!bestVoters.isEmpty() && !bestVoters.equals(voters)) { return null; }
			bestVoters = voters;
			double error = 0;
			for (int i : voters)
			{
				// Replayed seeds cannot gain weight, even in the tie breaker.
				final var residuals = new TreeMap<Long, Double>();
				for (Offer c : groups.get(i)) { c.facts().stream().filter(Witness::verified).forEach(w -> w.blind().forEach((seed, v) ->
				{
					final double residual = v - candidate.getKey();
					residuals.merge(seed, AcademyKnowledge.probabilityFeature(w.row()) ? residual * residual : Math.abs(residual), Math::max);
				})); }
				error += residuals.values().stream().mapToDouble(Double::doubleValue).average().orElseThrow();
			}
			if (error < bestError) { best = candidate.getValue(); bestError = error; ambiguous = false; }
			else if (error == bestError) { ambiguous = true; }
		}
		return ambiguous ? null : best;
	}

	Path freezePrevious(Path run, String scope, String stock) throws IOException
	{
		for (String pointer : List.of("staged.tsv", "last-good.tsv"))
		{
			if (Files.notExists(root.resolve(pointer), NOFOLLOW_LINKS)) { continue; }
			final String name = read(root.resolve(pointer), 128).strip();
			if (!name.matches("[0-9a-f]{64}\\.academy")) { throw new IOException("ACADEMY_PREVIOUS_POINTER"); }
			final Path frozen = copyVerifiedPrevious(run, scope, stock, name);
			if (frozen != null) { return frozen; }
			System.out.printf("ACADEMY_PREVIOUS_INCOMPATIBLE pointer=%s archive=%s%n", pointer, name);
		}
		return null;
	}

	Path restorePrevious(Path run, Path expected, String scope, String stock) throws IOException
	{
		final String name = expected.getFileName().toString();
		if (!name.matches("[0-9a-f]{64}\\.academy") || !expected.equals(run.resolve("accepted").resolve(name))
			|| !expected.equals(copyVerifiedPrevious(run, scope, stock, name))) { throw new IOException("ACADEMY_PREVIOUS_RECOVERY"); }
		return expected;
	}

	private Path copyVerifiedPrevious(Path run, String scope, String stock, String name) throws IOException
	{
		final Path generations = AcademyCampaign.plain(root.resolve("generations"));
		final Path archive = AcademyCampaign.plain(generations.resolve(name));
		final String body = read(archive, AcademyKnowledge.CURRICULUM_MAX_BYTES);
		if (!name.equals(digest(body) + ".academy")) { throw new IOException("ACADEMY_PREVIOUS_DIGEST"); }
		final String[] header = body.lines().findFirst().orElse("").split("\t");
		if (header.length != 5 || !header[0].equals(AcademyKnowledge.PRODUCT_SCHEMA)) { throw new IOException("ACADEMY_PREVIOUS_SCHEMA"); }
		if (!scope.equals(header[2]) || !stock.equals(header[4])) { return null; }
		final String provenance = read(generations.resolve(name + ".members"), INDEX_LIMIT);
		if (!digest(provenance).equals(header[3])) { throw new IOException("ACADEMY_PREVIOUS_PROVENANCE"); }
		final var index = index();
		final var selected = new TreeMap<String, String>();
		for (String line : provenance.lines().toList())
		{
			final String[] member = line.split("\t", -1);
			if (member.length != 2 || !member[1].equals(index.get(member[0])) || selected.putIfAbsent(member[0], member[1]) != null)
			{ throw new IOException("ACADEMY_PREVIOUS_MEMBERSHIP"); }
		}
		final var replay = snapshot(scope, selected);
		if (replay.rows().isEmpty() || !replay.proof().equals(header[3])
			|| !AcademyCampaignLearning.render(scope, replay.proof(), stock, replay.rows(), AcademyKnowledge.PRODUCT_SCHEMA).equals(body))
		{ throw new IOException("ACADEMY_PREVIOUS_ROW_PROOF"); }
		AcademyKnowledge.load(archive, stock);
		final Path accepted = run.resolve("accepted");
		if (Files.notExists(accepted, NOFOLLOW_LINKS)) { Files.createDirectory(accepted); }
		final Path frozen = AcademyCampaign.plain(accepted).resolve(name);
		AcademyCourseStorage.seal(frozen, body, AcademyKnowledge.CURRICULUM_MAX_BYTES);
		return frozen;
	}

	void stage(Path generation, Snapshot verified) throws IOException
	{
		final String basename = generation.getFileName().toString();
		final String name = basename + "\n";
		if (verified.rows().isEmpty() || verified.members().isEmpty()) { throw new IOException("ACADEMY_NO_VERIFIED_PRODUCTS"); }
		AcademyCourseStorage.seal(generation.resolveSibling(basename + ".published"), AcademyKnowledge.publicationReceipt(basename, verified.proof()), 256);
		final Path staged = root.resolve("staged.tsv");
		if (Files.exists(staged, NOFOLLOW_LINKS))
		{
			final String previous = read(staged, 128);
			if (previous.equals(name)) { return; }
			if (!previous.matches("[0-9a-f]{64}\\.academy\n")) { throw new IOException("ACADEMY_PREVIOUS_POINTER"); }
			final Path retained = AcademyCampaign.plain(root.resolve("generations").resolve(previous.strip()));
			if (!previous.equals(PhantomSimCompatibility052.fileFingerprint(retained) + ".academy\n")) { throw new IOException("ACADEMY_PREVIOUS_DIGEST"); }
			AcademyCourseStorage.atomicWrite(root.resolve("last-good.tsv"), previous, 128, true);
		}
		AcademyCourseStorage.atomicWrite(staged, name, 128, true);
	}

	@Override public void close() throws IOException
	{
		try { lock.release(); }
		finally { channel.close(); }
	}
}
