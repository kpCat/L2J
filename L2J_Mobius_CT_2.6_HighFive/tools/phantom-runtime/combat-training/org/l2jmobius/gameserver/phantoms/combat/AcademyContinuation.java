package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

/** Sealed companion to a closed course. Membership and the existing repository writer bind every revision. */
final class AcademyContinuation
{
	private static final String VERSION = "ACADEMY_CONTINUATION/067/1";
	static final String EMPTY = "-";
	private static final String UNKNOWN = "?";

	record State(String parent, String binding, String data, String baseline)
	{
		State(String parent, String binding, String data) { this(parent, binding, data, UNKNOWN); }
		State
		{
			if (!parent.matches("-|[a-f0-9]{64}") || !binding.matches("[a-f0-9]{64}") || data.isEmpty()
				|| !baseline.matches("\\?|-|[a-f0-9]{64}\\.academy"))
			{ throw new IllegalArgumentException("ACADEMY_CONTINUATION_STATE"); }
		}
		String pin() { return digest(parent + "\n" + binding + "\n" + data + (baseline.equals(UNKNOWN) ? "" : baseline + "\n")); }
		boolean terminal() { return !data.split("\t", 3)[1].isEmpty(); }
		boolean hasBaseline() { return !baseline.equals(UNKNOWN); }
		AcademyObjectivePlan.Phase phase() { return AcademyObjectivePlan.Phase.valueOf(data.split("\t", 2)[0]); }
	}

	static String binding(AcademyCampaignPlan.Limits limits, String baseline)
	{
		return digest((limits.coverage() ? "ACADEMY_PROTOCOL/069/1\n" : "ACADEMY_PROTOCOL/067/1\n") + baseline + "\n" + limits.seconds()
			+ "\n" + String.join(",", limits.arenas()) + "\n" + String.join(",", limits.loadouts()));
	}

	/** Reserve a course for the most advanced compatible unfinished baseline, including an original stock-only course. */
	static String baseline(Map<String, State> states, AcademyCampaignPlan.Limits limits)
	{
		return states.entrySet().stream().filter(e -> !e.getValue().terminal() && e.getValue().hasBaseline()
			&& e.getValue().binding().equals(binding(limits, e.getValue().baseline())))
			.sorted(java.util.Comparator.<Map.Entry<String, State>>comparingInt(e -> e.getValue().phase().ordinal()).reversed()
				.thenComparing(Map.Entry::getKey))
			.map(e -> e.getValue().baseline()).findFirst().orElse(null);
	}

	record Archive(AcademyFitHistory fit, Map<String, State> states)
	{
		Archive { states = Map.copyOf(states); }

		String encode()
		{
			final var text = new StringBuilder(VERSION).append('\n').append(field(fit.encode())).append('\n');
			new TreeMap<>(states).forEach((id, state) -> text.append(id).append('\t').append(state.parent()).append('\t')
				.append(state.binding()).append('\t').append(field(state.data()))
				.append(state.baseline().equals(UNKNOWN) ? "" : "\t" + state.baseline()).append('\n'));
			return CombatTrainingCourseLedger.seal(text.toString());
		}

		static Archive parse(String text) throws IOException
		{
			if (!text.startsWith(VERSION + "\n")) { return new Archive(AcademyFitHistory.parse(text), Map.of()); }
			try
			{
				final var lines = CombatTrainingCourseLedger.checked(text).lines().iterator();
				lines.next();
				final var fit = AcademyFitHistory.parse(unfield(lines.next()));
				final var states = new TreeMap<String, State>();
				while (lines.hasNext())
				{
					final String[] row = lines.next().split("\t", -1);
					if ((row.length != 4 && row.length != 5) || !AcademyObjectivePlan.supported(row[0], true)
						|| states.putIfAbsent(row[0], new State(row[1], row[2], unfield(row[3]), row.length == 5 ? row[4] : UNKNOWN)) != null)
					{ throw new IOException("ACADEMY_CONTINUATION_ENTRY"); }
				}
				final var archive = new Archive(fit, states);
				if (!archive.encode().equals(text)) { throw new IOException("ACADEMY_CONTINUATION_CANONICAL"); }
				return archive;
			}
			catch (IllegalArgumentException | java.util.NoSuchElementException failure)
			{ throw new IOException("ACADEMY_CONTINUATION_SCHEMA", failure); }
		}
	}

	static String field(String text) { return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8)); }
	static String unfield(String text) { return new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8); }

	static Map<String, State> latest(Map<String, Map<String, State>> revisions) throws IOException
	{
		final var result = new TreeMap<String, State>();
		for (var objective : revisions.entrySet())
		{
			final var branches = new HashMap<String, State>();
			for (State state : objective.getValue().values())
			{
				if (branches.putIfAbsent(state.parent(), state) != null) { throw new IOException("ACADEMY_CONTINUATION_FORK"); }
			}
			State head = branches.remove(EMPTY);
			if (head == null) { throw new IOException("ACADEMY_CONTINUATION_PARENT"); }
			for (State next; (next = branches.remove(head.pin())) != null;) { head = next; }
			if (!branches.isEmpty()) { throw new IOException("ACADEMY_CONTINUATION_PARENT"); }
			result.put(objective.getKey(), head);
		}
		return Map.copyOf(result);
	}

	private AcademyContinuation() { }
}
