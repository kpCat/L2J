package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Focused stock catalogue controls in a dedicated JVM with an owned game data copy. */
public final class AcademySkillCurriculumChecks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length < 1 || args.length > 2 || !Boolean.getBoolean("phantom.academy.standalone"))
		{ throw new IllegalArgumentException("DEDICATED_CURRICULUM_CHECK_REQUIRED"); }
		try
		{
			StockCombatTrainingCapture.start(Path.of(args[0]).toRealPath());
			final var catalogue = AcademySkillCurriculum.load();
			require(catalogue.professions().size() == 103 && catalogue.professions().stream()
				.mapToInt(value -> value.lastLevel() - value.firstLevel() + 1).sum() == 4271, "LEGAL_PROFESSIONS_AND_LEVELS");
			require(catalogue.ordinaryBook(0, 4).stream().noneMatch(skill -> skill.getId() == 3)
				&& catalogue.ordinaryBook(0, 5).stream().anyMatch(skill -> skill.getId() == 3 && skill.getLevel() == 3), "SAME_LEVEL_RANKS");
			require(catalogue.candidates(9, 40).stream().anyMatch(candidate -> candidate.skill().getId() == 19
				&& candidate.kind() == AcademySkillCurriculum.Kind.DIRECT && candidate.weaponFamilies().equals(java.util.List.of(WeaponType.BOW))), "DOUBLE_SHOT_BOW");
			require(catalogue.candidates(10, 14).stream().anyMatch(candidate -> candidate.skill().getId() == 1011
				&& candidate.kind() == AcademySkillCurriculum.Kind.HEAL), "NATIVE_HEAL");
			checkOpeningProjection(catalogue);
			if (args.length == 2) { checkAffectLimitExport(Path.of(args[1])); }
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("CURRICULUM_CHECKS PASS");
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void checkOpeningProjection(AcademySkillCurriculum catalogue)
	{
		require(catalogue.ordinaryBook(124, 14).stream().anyMatch(skill -> skill.getId() == 1431 && skill.getLevel() == 4),
			"FALLEN_ARROW_REMAINS_IN_STOCK_BOOK");
		final var limits = new AcademyCampaignPlan.Limits(204, 4, 16, 2120, 256, 1024, 6, 650065,
			List.of("coliseum", "giran"), List.of("good"), List.of(), true);
		final var plan = AcademyCurriculumObjectives.select(catalogue, limits);
		require(plan.eligible().stream().noneMatch(id -> id.startsWith("m_") && id.split("_")[4].equals("1431")),
			"FALLEN_ARROW_HAS_NO_TACTICAL_PROJECTION");
		require(plan.selected().size() == 6 && plan.selected().getFirst().startsWith("m_")
			&& plan.eligible().stream().anyMatch(id -> id.startsWith("p_9_40_42_19_3_")), "SUPPORTED_OPENINGS_REMAIN_PLANNED");
		System.out.println("CURRICULUM_OPENING_PROJECTION eligible=" + plan.eligible().size() + " selected=" + plan.selected());
	}

	private static void checkAffectLimitExport(Path gzip) throws Exception
	{
		final var expected = Map.of("7:1", "5-12", "7:101", "5-12", "3:3", "0-0");
		final var observed = new HashMap<String, String>();
		int column = -1;
		try (var reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(gzip)), StandardCharsets.UTF_8)))
		{
			String line;
			while ((line = reader.readLine()) != null && observed.size() < expected.size())
			{
				if (line.startsWith("FIELDS_D\t"))
				{
					column = Arrays.asList(line.split("\t")).indexOf("affectLimitParameters");
					require(column >= 0, "AFFECT_LIMIT_PARAMETER_COLUMN");
				}
				if (!line.startsWith("D\t")) { continue; }
				final String[] fields = line.split("\t", -1);
				final String key = fields[1] + ":" + fields[2];
				if (expected.containsKey(key)) { observed.put(key, fields[column]); }
			}
		}
		require(expected.equals(observed), "STOCK_AFFECT_LIMIT_PARAMETERS:" + observed);
	}

	private static void require(boolean condition, String reason)
	{
		if (!condition) { throw new IllegalStateException(reason); }
	}
}
