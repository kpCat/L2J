package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.TreeMap;

import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Read-only projection of the sealed catalogue. A mapping row carries no learned evidence. */
public final class AcademySemantic071
{
	private static final String VERSION = "ACADEMY_071_OBLIGATIONS/1";

	record Obligation(String driver, String requirement, String recipe, String holdout)
	{
		String row() { return "driver\t" + driver + "\t" + requirement + "\t" + recipe + "\n"; }
		String holdoutRow() { return "holdout\t" + driver + "\tINDEPENDENT_BLIND\t" + holdout + "\n"; }
	}

	static Obligation obligation(String id) { return obligation(AcademyObjectivePlan.decode(id)); }

	private static Obligation obligation(Objective objective)
	{
		if (objective.fixturePin().isEmpty() || !objective.selector().isEmpty() || objective.component() && objective.ordinal() != -1)
		{ throw new IllegalArgumentException("ACADEMY_071_ORIGINAL_DRIVER_REQUIRED"); }
		final String requirement = objective.component() ? "DISCOVER_AND_VERIFY_COMPONENTS" : objective.product().name();
		return new Obligation(objective.id(), requirement, objective.fixturePin(), objective.blindFixturePin());
	}

	/** The fixture pin retains gear, buffs, NPC profile, positions and roster. Only observation selectors are removed. */
	static String componentScene(Objective objective)
	{
		final String id = objective.id();
		final int selector = id.indexOf('~');
		return id.substring(id.indexOf('_'), selector < 0 ? id.length() : selector);
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length < 1 || args.length > 2 || args.length == 2 && !args[1].equals("--rows"))
		{ throw new IllegalArgumentException("Usage: AcademySemantic071 <programme directory> [--rows]"); }
		final boolean rows = args.length == 2;
		final var digest = MessageDigest.getInstance("SHA-256");
		final var unique = new HashSet<String>();
		final var professions = new HashSet<Integer>();
		final var pairs = new HashSet<Integer>();
		final var requirements = new TreeMap<String, Integer>();
		final var domains = new TreeMap<Character, Integer>();
		final var holdouts = new TreeMap<String, String>();
		emit(digest, VERSION + "\n", rows);
		AcademyProgram070.visitDrivers(Path.of(args[0]), id ->
		{
			final var objective = AcademyObjectivePlan.decode(id);
			final var obligation = obligation(objective);
			if (!unique.add(id)) { throw new IOException("ACADEMY_071_DUPLICATE_DRIVER"); }
			for (int profession : objective.professions())
			{
				professions.add(profession);
				for (int level = objective.level(); level <= objective.lastLevel(); level++) { pairs.add(profession * 100 + level); }
			}
			requirements.merge(obligation.requirement(), 1, Integer::sum);
			domains.merge(objective.domain(), 1, Integer::sum);
			emit(digest, obligation.row(), rows);
			if (!obligation.holdout().isEmpty()) { holdouts.put(id, obligation.holdoutRow()); }
		});
		if (unique.size() != AcademyProgram070.DRIVER_COUNT || holdouts.size() != AcademyProgram070.HOLDOUT_COUNT)
		{ throw new IOException("ACADEMY_071_DENOMINATOR"); }
		holdouts.values().forEach(row -> emit(digest, row, rows));
		System.out.printf("ACADEMY_071_OBLIGATIONS drivers=%d holdouts=%d professions=%d classLevelPairs=%d sha256=%s requirements=%s domains=%s%n",
			unique.size(), holdouts.size(), professions.size(), pairs.size(), java.util.HexFormat.of().formatHex(digest.digest()), requirements, domains);
	}

	private static void emit(MessageDigest digest, String row, boolean display)
	{
		digest.update(row.getBytes(StandardCharsets.UTF_8));
		if (display) { System.out.print(row); }
	}

	private AcademySemantic071() { }
}
