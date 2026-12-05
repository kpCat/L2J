package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.l2jmobius.gameserver.phantoms.combat.PhantomSimTactics.MatchedSnapshot;

/** Checkpoint-owned reader of the sealed 049 terminal document and the corresponding immutable export. */
final class PhantomSimPublicationFollow
{
	static final String PROPERTY = "phantom.combat.sim049.follow";
	private static final int STATUS_BYTES = 64 * 1024, DESCRIPTOR_BYTES = 1024;
	private static final int MAX_ATTEMPTS = 3;
	private static final long POLL = TimeUnit.MINUTES.toNanos(1), RETRY = TimeUnit.MINUTES.toNanos(5);
	private static final Pattern HASH = Pattern.compile("[a-f0-9]{64}");

	private enum State
	{
		WAITING_STATUS, STATUS_INVALID, NOT_TERMINAL, FOREIGN_COURSE, NO_QUALIFIED,
		EXPORT_UNAVAILABLE, EXPORT_INVALID, PUBLICATION_MISMATCH, LAST_GOOD_INVALID, PERSIST_FAILED,
		FUTURE_START, AGE_EXPIRED, COMPATIBILITY_REFUSED, ROLLBACK, VERIFIED, RECOVERED
	}

	record Policy(String plan, String input, String artifact, Instant started, String stock)
	{
		static Policy parse(String value, String stock)
		{
			final String[] parts = value.split(",", -1);
			if (parts.length != 5 || !parts[0].equals("FOLLOW") || !pin(parts[1]) || !pin(parts[2]) || !pin(parts[3]) || !pin(stock))
			{ throw new IllegalArgumentException("Invalid SIM FOLLOW pins"); }
			return new Policy(parts[1], parts[2], parts[3], Instant.parse(parts[4]), stock);
		}
	}

	private record Declaration(String sha, String cutoff, String checkpoint, long blocks, long bands) { }
	record Verified(String sha, MatchedSnapshot snapshot) { }

	private final Policy _policy;
	private final Path _status;
	private final Path _export;
	private final Path _descriptor;
	private final PhantomSimCompatibility052 _compatibility;
	private State _state = State.WAITING_STATUS;
	private boolean _checkedDescriptor;
	private boolean _recovered;
	private boolean _restoreBlocked;
	private int _restoreAttempts;
	private long _restoreAttempted;
	private long _polled;
	private long _attempted;
	private long _opens;
	private String _previousStatus;
	private Declaration _declared;
	private State _statusFailure;
	private Declaration _attemptedDeclaration;
	private State _candidateState;
	private int _attempts;
	private boolean _retry;
	private MatchedSnapshot _pending;
	private Declaration _accepted;
	private Verified _verified;

	PhantomSimPublicationFollow(Policy policy, Path status, Path export, Path descriptor)
	{
		this(policy, status, export, descriptor, null);
	}

	PhantomSimPublicationFollow(Policy policy, Path status, Path export, Path descriptor, PhantomSimCompatibility052 compatibility)
	{
		_policy = policy;
		_status = status;
		_export = export;
		_descriptor = descriptor;
		_compatibility = compatibility;
	}

	String state() { return _state.name(); }
	String compatibilityState() { return _compatibility == null ? "UNATTESTED" : _compatibility.state(); }
	boolean compatibilityRefused() { return _state == State.COMPATIBILITY_REFUSED; }
	long opens() { return _opens; }
	boolean recovered() { return _recovered; }

	Verified refresh(long now, Instant wallClock)
	{
		if (_polled != 0 && now - _polled < POLL) { return usable(wallClock); }
		_polled = now;
		if (!_checkedDescriptor && !restore(now)) { return null; }
		final String body;
		try { body = read(_status, STATUS_BYTES); }
		catch (IOException failure)
		{
			_state = failure instanceof NoSuchFileException ? (_recovered ? State.RECOVERED : State.WAITING_STATUS) : State.STATUS_INVALID;
			return usable(wallClock);
		}
		if (!body.equals(_previousStatus))
		{
			_previousStatus = body;
			_declared = null;
			try { _declared = parseStatus(body); }
			catch (Refused refused) { _statusFailure = refused.state; }
			catch (IllegalArgumentException | ArithmeticException | java.time.DateTimeException invalid) { _statusFailure = State.STATUS_INVALID; }
		}
		if (_declared == null) { _state = _statusFailure; }
		else if (_accepted != null) { _state = _accepted.equals(_declared) ? State.VERIFIED : State.ROLLBACK; }
		else { _state = checkCandidate(_declared, now, wallClock); }
		return usable(wallClock);
	}

	private boolean restore(long now)
	{
		if (_restoreBlocked || _restoreAttempts > 0 && now - _restoreAttempted < RETRY) { return false; }
		_restoreAttempts++;
		_restoreAttempted = now;
		try
		{
			final Declaration saved = readDescriptor();
			accept(saved, verify(saved));
			_recovered = true;
			_checkedDescriptor = true;
		}
		catch (IOException | IllegalArgumentException | Refused invalid)
		{
			if (invalid instanceof NoSuchFileException && Files.notExists(_descriptor, LinkOption.NOFOLLOW_LINKS))
			{
				_checkedDescriptor = true;
				return true;
			}
			_restoreBlocked = !(invalid instanceof FileSystemException) || _restoreAttempts >= MAX_ATTEMPTS;
			_state = invalid instanceof Refused refused && refused.state == State.COMPATIBILITY_REFUSED ? refused.state : State.LAST_GOOD_INVALID;
		}
		return _checkedDescriptor;
	}

	private State checkCandidate(Declaration candidate, long now, Instant clock)
	{
		if (!candidate.equals(_attemptedDeclaration))
		{
			_attemptedDeclaration = candidate;
			_candidateState = null;
			_attempts = 0;
			_pending = null;
		}
		if (_candidateState != null && (!_retry || _attempts >= MAX_ATTEMPTS || now - _attempted < RETRY)) { return _candidateState; }
		_attempted = now;
		_retry = false;
		try
		{
			if (_pending == null)
			{
				_attempts++;
				_pending = verify(candidate);
			}
			if (clock.isBefore(_pending.started())) { return State.FUTURE_START; }
			if (!_pending.fresh(clock)) { return _candidateState = State.AGE_EXPIRED; }
			try { persist(candidate); }
			catch (IOException failure)
			{
				_attempts++;
				return transientFailure(State.PERSIST_FAILED);
			}
			accept(candidate, _pending);
			_pending = null;
			return State.VERIFIED;
		}
		catch (Refused refused) { return _candidateState = refused.state; }
		catch (FileSystemException unavailable) { return transientFailure(State.EXPORT_UNAVAILABLE); }
		catch (IOException invalid) { return _candidateState = State.EXPORT_INVALID; }
	}

	private State transientFailure(State state)
	{
		_retry = true;
		return _candidateState = state;
	}

	private Verified usable(Instant clock)
	{
		if (_verified == null || _verified.snapshot().fresh(clock)) { return _verified; }
		if (_verified.snapshot().compatibilityRevoked())
		{
			_state = State.COMPATIBILITY_REFUSED;
			return null;
		}
		_state = clock.isBefore(_verified.snapshot().started()) ? State.FUTURE_START : State.AGE_EXPIRED;
		return null;
	}

	private void accept(Declaration accepted, MatchedSnapshot snapshot)
	{
		_accepted = accepted;
		_verified = new Verified(accepted.sha(), snapshot);
	}

	private Declaration parseStatus(String body) throws Refused
	{
		final Map<?, ?> root = new StatusJson(body).document();
		require(integer(root, "schema") == 1 && "SIMULATED".equals(root.get("source")), State.STATUS_INVALID);
		require("COMPLETE".equals(root.get("state")) && "COURSE_COMPLETE".equals(root.get("reason"))
			&& Boolean.FALSE.equals(root.get("pending")), State.NOT_TERMINAL);
		final Map<?, ?> course = object(root.get("fullCourse"));
		final Map<?, ?> publication = object(root.get("adaptiveExport"));
		require("combat-trainer/full-course/049/1".equals(course.get("version")), State.STATUS_INVALID);
		final long fixtures = integer(course, "fixtureCount");
		require("COURSE_COMPLETE".equals(course.get("terminal")) && fixtures > 0 && integer(course, "fixtureCursor") == fixtures
			&& integer(course, "notProjectedFixtures") == 0, State.NOT_TERMINAL);
		require(_policy.input().equals(root.get("inputFingerprint")) && _policy.artifact().equals(root.get("artifactFingerprint"))
			&& _policy.plan().equals(course.get("plan")) && _policy.plan().equals(publication.get("plan"))
			&& _policy.stock().equals(publication.get("stock")) && _policy.started().equals(Instant.parse(string(course, "startedUtc"))), State.FOREIGN_COURSE);
		require(!publication.containsKey("state") && integer(publication, "version") == 3
			&& "SIMULATED".equals(publication.get("source")), State.STATUS_INVALID);
		final long graded = Math.addExact(integer(course, "gradedPairedBlocks"), integer(course, "inheritedPairedBlocks"));
		require(Math.addExact(integer(course, "gradedPairedBlocks"), integer(course, "linkedPairedBlocks"))
			== integer(course, "pairedBlocks"), State.PUBLICATION_MISMATCH);
		final long bands = integer(publication, "qualifiedExactBands");
		require(bands > 0, State.NO_QUALIFIED);
		require(graded > 0 && graded == integer(publication, "pairedBlocks"), State.PUBLICATION_MISMATCH);
		return new Declaration(digest(publication, "sha256"), digest(course, "cutoff"), digest(publication, "checkpoint"), graded, bands);
	}

	private MatchedSnapshot verify(Declaration candidate) throws IOException, Refused
	{
		_opens++;
		final var snapshot = MatchedSnapshot.open(_export.resolve(candidate.sha() + ".matched-sim"), candidate.sha(), _policy.stock());
		require(snapshot.version() == 3 && snapshot.input().equals(_policy.input()) && snapshot.artifact().equals(_policy.artifact())
			&& snapshot.plan().equals(_policy.plan()) && snapshot.legacyCutoff().equals(candidate.cutoff())
			&& snapshot.checkpoint().equals(candidate.checkpoint()) && snapshot.started().equals(_policy.started())
			&& snapshot.committedBlocks() == candidate.blocks() && snapshot.rows().size() == candidate.bands(), State.PUBLICATION_MISMATCH);
		if (_compatibility == null) { return snapshot; }
		try
		{
			return _compatibility.attest(candidate.sha(), snapshot);
		}
		catch (IOException invalid) { throw new Refused(State.COMPATIBILITY_REFUSED); }
	}

	private Declaration readDescriptor() throws IOException, Refused
	{
		final String[] fields = read(_descriptor, DESCRIPTOR_BYTES).split("[\\t\\n]", -1);
		require(fields.length == 12 && fields[0].equals("1") && fields[11].isEmpty() && _policy.plan().equals(fields[1])
			&& _policy.input().equals(fields[2]) && _policy.artifact().equals(fields[3]) && _policy.stock().equals(fields[4])
			&& _policy.started().toString().equals(fields[5]) && pin(fields[6]) && pin(fields[7]) && pin(fields[8]), State.LAST_GOOD_INVALID);
		final long blocks = Long.parseLong(fields[9]), bands = Long.parseLong(fields[10]);
		require(blocks > 0 && bands > 0, State.LAST_GOOD_INVALID);
		return new Declaration(fields[6], fields[7], fields[8], blocks, bands);
	}

	private void persist(Declaration accepted) throws IOException
	{
		final Path parent = _descriptor.getParent();
		if (!parent.equals(parent.toRealPath()) || !Files.notExists(_descriptor, LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("SIM last-good path is not available"); }
		final String body = String.join("\t", "1", _policy.plan(), _policy.input(), _policy.artifact(), _policy.stock(),
			_policy.started().toString(), accepted.sha(), accepted.cutoff(), accepted.checkpoint(),
			Long.toString(accepted.blocks()), Long.toString(accepted.bands())) + "\n";
		// The native V2 scanner must never see a transient FOLLOW filename, even after a crash.
		final Path stage = parent.resolveSibling(parent.getFileName() + "-sim-follow");
		try { Files.createDirectory(stage); }
		catch (FileAlreadyExistsException exists) { /* Reuse only the exact plain sibling. */ }
		if (!Files.isDirectory(stage, LinkOption.NOFOLLOW_LINKS) || !stage.equals(stage.toRealPath()))
		{ throw new IOException("Invalid SIM staging directory"); }
		final Path pending = Files.createTempFile(stage, "last-good-", ".writing");
		try
		{
			try (var channel = FileChannel.open(pending, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
			{
				final var bytes = StandardCharsets.UTF_8.encode(body);
				while (bytes.hasRemaining()) { channel.write(bytes); }
				channel.force(true);
			}
			Files.move(pending, _descriptor, StandardCopyOption.ATOMIC_MOVE);
		}
		finally { Files.deleteIfExists(pending); }
	}

	private static String read(Path path, int limit) throws IOException
	{
		final var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		if (!attributes.isRegularFile() || !path.equals(path.toRealPath()) || attributes.size() > limit)
		{ throw new IOException("Invalid SIM handoff path or size"); }
		final byte[] bytes;
		try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { bytes = input.readNBytes(limit + 1); }
		if (bytes.length > limit) { throw new IOException("SIM handoff size exceeded"); }
		return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
	}

	private static boolean pin(String value) { return value != null && HASH.matcher(value).matches(); }

	private static String digest(Map<?, ?> map, String key)
	{
		final String value = string(map, key);
		if (!pin(value)) { throw new IllegalArgumentException("Invalid SIM digest"); }
		return value;
	}

	private static String string(Map<?, ?> map, String key)
	{
		if (map.get(key) instanceof String value) { return value; }
		throw new IllegalArgumentException("Missing SIM string");
	}

	private static long integer(Map<?, ?> map, String key)
	{
		if (map.get(key) instanceof Long value && value >= 0) { return value; }
		throw new IllegalArgumentException("Invalid SIM integer");
	}

	private static Map<?, ?> object(Object value)
	{
		if (value instanceof Map<?, ?> map) { return map; }
		throw new IllegalArgumentException("Invalid SIM object");
	}

	private static void require(boolean valid, State state) throws Refused
	{
		if (!valid) { throw new Refused(state); }
	}

	private static final class Refused extends Exception
	{
		private static final long serialVersionUID = 1L;
		private final State state;
		Refused(State state) { this.state = state; }
	}

	/** Bounded JSON grammar for the producer schema. Object keys and attestation strings are canonical, unescaped tokens. */
	private static final class StatusJson
	{
		private static final Pattern TOKEN = Pattern.compile("[ \\t\\r\\n]*+([{}\\[\\],:]|true|false|null|-?(?:0|[1-9][0-9]*+)(?:\\.[0-9]++)?(?:[eE][+-]?[0-9]++)?|\"(?:[^\"\\\\\\x00-\\x1f]++|\\\\(?:[\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))*+\")");
		private static final Pattern INTEGER = Pattern.compile("-?(?:0|[1-9][0-9]*)");
		private static final Object UNUSED = new Object();
		private final String _text;
		private final java.util.regex.Matcher _matcher;
		private int _offset;
		private int _tokens;
		private String _next;

		StatusJson(String text) { _text = text; _matcher = TOKEN.matcher(text); }

		Map<?, ?> document()
		{
			advance();
			final Map<?, ?> root = object(value(0));
			if (_next != null) { throw invalid(); }
			return root;
		}

		private void advance()
		{
			while (_offset < _text.length() && " \t\r\n".indexOf(_text.charAt(_offset)) >= 0) { _offset++; }
			if (_offset == _text.length()) { _next = null; return; }
			if (++_tokens > 16384 || !_matcher.region(_offset, _text.length()).lookingAt()) { throw invalid(); }
			_offset = _matcher.end();
			_next = _matcher.group(1);
		}

		private Object value(int depth)
		{
			if (_next == null || depth > 24) { throw invalid(); }
			final String token = _next;
			advance();
			return switch (token)
			{
				case "{" -> members(depth);
				case "[" -> {
					if (!take("]")) { do { value(depth + 1); } while (take(",")); expect("]"); }
					yield UNUSED;
				}
				case "true" -> Boolean.TRUE;
				case "false" -> Boolean.FALSE;
				case "null" -> UNUSED;
				case "}", "]", ":", "," -> throw invalid();
				default -> token.startsWith("\"") && token.indexOf('\\') < 0 ? token.substring(1, token.length() - 1)
					: INTEGER.matcher(token).matches() ? Long.valueOf(token) : UNUSED;
			};
		}

		private Map<String, Object> members(int depth)
		{
			final Map<String, Object> map = new HashMap<>();
			if (take("}")) { return map; }
			do
			{
				if (_next == null || !_next.startsWith("\"") || _next.indexOf('\\') >= 0) { throw invalid(); }
				final String key = _next.substring(1, _next.length() - 1);
				advance();
				expect(":");
				if (map.putIfAbsent(key, value(depth + 1)) != null) { throw invalid(); }
			} while (take(","));
			expect("}");
			return map;
		}

		private boolean take(String token)
		{
			if (!token.equals(_next)) { return false; }
			advance();
			return true;
		}

		private void expect(String token) { if (!take(token)) { throw invalid(); } }
		private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid trainer status JSON"); }
	}
}
