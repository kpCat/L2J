package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.atomicWrite;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A hash-chained, contiguous sequence of immutable completed fixtures and one replaceable frontier. */
final class CombatTrainingCourseLedger
{
	private static final String VERSION = "combat-trainer/course-ledger/049/1";
	static final int MAX_FRAME_BYTES = 32 * 1024;
	private final Path _segments, _activeFile, _terminalFile;
	private final String _plan;
	private final int _limit;
	private final boolean _durableAcademy;
	private final List<String> _closed = new ArrayList<>();
	private String _active, _activeHash, _head, _terminal;
	private long _bytes;
	private int _activeBytes;

	CombatTrainingCourseLedger(Path directory, String plan, int limit, boolean create) throws IOException
	{
		this(directory, plan, limit, create, false);
	}

	CombatTrainingCourseLedger(Path directory, String plan, int limit, boolean create, boolean durableAcademy) throws IOException
	{
		if (!plan.matches("[a-f0-9]{64}") || limit < 0 || !directory.isAbsolute() || !directory.equals(directory.toRealPath()))
		{ throw new IOException("COURSE_LEDGER_ROOT"); }
		_plan = plan;
		_limit = limit;
		_durableAcademy = durableAcademy;
		_head = plan;
		_segments = directory.resolve("segments");
		_activeFile = directory.resolve("frontier.tsv");
		_terminalFile = directory.resolve("terminal.tsv");
		if (create && Files.notExists(_segments, LinkOption.NOFOLLOW_LINKS)) { Files.createDirectory(_segments); }
		if (!Files.isDirectory(_segments, LinkOption.NOFOLLOW_LINKS) || !_segments.equals(_segments.toRealPath()))
		{ throw new IOException("COURSE_LEDGER_SEGMENTS"); }
		try (var files = Files.list(_segments))
		{
			final var paths = files.limit((long) limit + 1).sorted().toList();
			if (paths.size() > limit) { throw new IOException("COURSE_LEDGER_LIMIT"); }
			for (Path path : paths)
			{
				if (!path.equals(segment(cursor()))) { throw new IOException("COURSE_LEDGER_GAP"); }
				loadActive(read(path, MAX_FRAME_BYTES));
				accept();
			}
		}
		if (Files.exists(_activeFile, LinkOption.NOFOLLOW_LINKS)) { loadActive(read(_activeFile, MAX_FRAME_BYTES)); }
		if (Files.exists(_terminalFile, LinkOption.NOFOLLOW_LINKS))
		{
			final String text = read(_terminalFile, 1024);
			final String[] fields = checked(text).split("\n", -1)[0].split("\t", -1);
			if (fields.length != 6 || !fields[5].matches("COURSE_[A-Z_]{3,48}") || !terminalText(fields[5]).equals(text))
			{ throw new IOException("COURSE_LEDGER_TERMINAL"); }
			_terminal = fields[5];
			_bytes += text.length();
		}
	}

	int cursor() { return _closed.size(); }
	String active() { return _active; }
	String terminal() { return _terminal; }
	List<String> closed() { return Collections.unmodifiableList(_closed); }
	long bytes() { return _bytes + _activeBytes; }
	String proof() { return _terminal == null ? _head : digest(terminalText(_terminal)); }

	void save(String payload) throws IOException
	{
		current();
		if (payload.isEmpty() || !payload.endsWith("\n")) { throw new IOException("COURSE_LEDGER_PAYLOAD"); }
		final String text = seal(header() + "\n" + payload);
		write(_activeFile, text, MAX_FRAME_BYTES, true);
		loadActive(text);
	}

	void commit() throws IOException
	{
		current();
		if (_active == null || Files.exists(segment(cursor()), LinkOption.NOFOLLOW_LINKS))
		{ throw new IOException("COURSE_LEDGER_COMMIT"); }
		Files.move(_activeFile, segment(cursor()), StandardCopyOption.ATOMIC_MOVE);
		accept();
	}

	void finish(String reason) throws IOException
	{
		if (_terminal != null || !reason.matches("COURSE_[A-Z_]{3,48}")) { throw new IOException("COURSE_LEDGER_CLOSED"); }
		final String text = terminalText(reason);
		write(_terminalFile, text, 1024, false);
		_terminal = reason;
		_bytes += text.length();
	}

	private void write(Path file, String text, int limit, boolean replace) throws IOException
	{
		if (_durableAcademy) { AcademyCourseStorage.atomicWrite(file, text, limit, replace); }
		else { atomicWrite(file, text, limit, replace); }
	}

	private void current() throws IOException
	{
		if (_terminal != null || cursor() >= _limit) { throw new IOException("COURSE_LEDGER_CLOSED"); }
	}

	private Path segment(int index)
	{
		return _segments.resolve(String.format(Locale.ROOT, "%05d.tsv", index));
	}

	private String header() { return VERSION + "\t" + _plan + "\t" + cursor() + "\t" + _head; }

	private String terminalText(String reason)
	{
		return seal(header() + "\t" + (_activeHash == null ? "-" : _activeHash) + "\t" + reason + "\n");
	}

	private void loadActive(String text) throws IOException
	{
		current();
		final String body = checked(text);
		final String header = header() + "\n";
		if (!body.startsWith(header) || body.length() == header.length()) { throw new IOException("COURSE_LEDGER_CHAIN"); }
		_active = body.substring(header.length());
		_activeHash = digest(text);
		_activeBytes = text.getBytes(StandardCharsets.UTF_8).length;
	}

	private void accept()
	{
		_closed.add(_active);
		_head = _activeHash;
		_bytes += _activeBytes;
		_active = null;
		_activeHash = null;
		_activeBytes = 0;
	}

	static String seal(String body) { return body + "sha256\t" + digest(body) + "\n"; }

	static String checked(String text) throws IOException
	{
		final int end = text.lastIndexOf("\nsha256\t");
		if (end < 0) { throw new IOException("COURSE_CHECKSUM_FRAME"); }
		final String body = text.substring(0, end + 1);
		if (!seal(body).equals(text)) { throw new IOException("COURSE_CHECKSUM"); }
		return body;
	}
}
