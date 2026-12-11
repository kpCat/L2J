package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Exercise the same on-disk projection that adopt and record use. */
public final class AcademyBaseline070Checks
{
	private static final String STOCK = "a".repeat(64), SCOPE = "b".repeat(64);
	private static final String PREFIX = "BASIC\tPVE/READY/W:";
	private static final String SUFFIX = ":NONE:NONE:FRONT:NPC:T0";

	public static void main(String[] args) throws Exception
	{
		final Path scratch = AcademyCampaign.plain(Path.of(args[0]));
		final Path bank = java.nio.file.Files.createTempDirectory(scratch, "baseline-check-");
		try
		{
			final String source = row("SWORD", 1.02), first = row("DAGGER", 1.04), second = row("BLUNT", 1.06);
			final var seed = AcademyBaseline070.append(bank, "-", SCOPE, STOCK, member("069-course069a", source, 10, 1.02));
			final var one = AcademyBaseline070.append(bank, seed, SCOPE, STOCK, member("070-seg000001", first, 100, 1.04));
			final var two = AcademyBaseline070.append(bank, one, SCOPE, STOCK, member("070-seg000002", second, 200, 1.06));
			require(AcademyBaseline070.rows(bank, two, SCOPE, STOCK).containsAll(List.of(source, first, second)));
			require(AcademyBaseline070.rows(bank, two, SCOPE, STOCK).size() == 3);
			final var knowledge = AcademyKnowledge.load(bank.resolve(two), STOCK);
			require(knowledge.factor("BASIC", "PVE/READY/W:DAGGER" + SUFFIX) == 1.04);
			require(knowledge.factor("BASIC", "PVE/READY/W:BLUNT" + SUFFIX) == 1.06);
			final var conflicting = AcademyBaseline070.append(bank, two, SCOPE, STOCK,
				member("070-seg000003", row("DAGGER", .95), 300, .95));
			require(Set.copyOf(AcademyBaseline070.rows(bank, conflicting, SCOPE, STOCK)).equals(Set.of(source, second)));
			final var replay = AcademyBaseline070.append(bank, conflicting, SCOPE, STOCK, member("070-seg000004", first, 100, 1.04));
			require(!AcademyBaseline070.rows(bank, replay, SCOPE, STOCK).contains(first));
			final var resolved = AcademyBaseline070.append(bank, replay, SCOPE, STOCK, member("070-seg000005", first, 500, 1.04));
			require(Set.copyOf(AcademyBaseline070.rows(bank, resolved, SCOPE, STOCK)).equals(Set.of(source, first, second)));
			require(AcademyBaseline070.rows(bank, one, SCOPE, STOCK).contains(first));
			require(!AcademyBaseline070.rows(bank, one, SCOPE, STOCK).contains(second));
			final var limits = new AcademyCampaignPlan.Limits(4, 1, 600, 120, 64, 1536, 1, 70,
				List.of("coliseum", "giran"), List.of("ordinary", "budget"), List.of(), true, true, true);
			for (var phase : List.of("FIT", "QUALIFICATION", "BLIND_EFFECT"))
			{
				final var state = new AcademyContinuation.State("-", AcademyContinuation.binding(limits, one), phase + "\t\t", one);
				require(AcademyContinuation.baseline(Map.of("test-objective", state), limits).equals(one));
				require(AcademyKnowledge.load(bank.resolve(one), STOCK).factor("BASIC", "PVE/READY/W:DAGGER" + SUFFIX) == 1.04);
			}
			System.out.println("ACADEMY_070_CUMULATIVE_OK source069=1 nonoverlappingSegments=2 conflicts=1 replayIgnored=1 frozenPhases=3");
		}
		finally
		{
			try (var files = java.nio.file.Files.list(bank))
			{
				for (Path file : files.toList()) { java.nio.file.Files.delete(AcademyCampaign.plain(file)); }
			}
			java.nio.file.Files.delete(bank);
		}
	}

	private static String row(String weapon, double value) { return PREFIX + weapon + SUFFIX + "\t" + value + "\t24\t24"; }

	private static AcademyRepository.Contribution member(String course, String row, long seed, double value)
	{
		final var blind = new TreeMap<Long, Double>();
		for (long i = seed; i < seed + 24; i++) { blind.put(i, value); }
		final var witness = new AcademyRepository.Witness(course, row, blind);
		final var pin = PhantomCombatScenarioGenerator.digest(course);
		return new AcademyRepository.Contribution(course, SCOPE, pin, pin, pin, Set.of(course), List.of(row), Map.of(), pin, List.of(witness));
	}

	private static void require(boolean value) { if (!value) { throw new AssertionError("ACADEMY_070_CUMULATIVE"); } }
}
