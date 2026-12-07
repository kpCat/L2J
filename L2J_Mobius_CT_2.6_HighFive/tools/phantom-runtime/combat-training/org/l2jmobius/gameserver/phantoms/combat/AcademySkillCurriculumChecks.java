package org.l2jmobius.gameserver.phantoms.combat;

import java.nio.file.Path;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Focused stock catalogue controls in a dedicated JVM with an owned game data copy. */
public final class AcademySkillCurriculumChecks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length != 1 || !Boolean.getBoolean("phantom.academy.standalone"))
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
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("CURRICULUM_CHECKS PASS");
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void require(boolean condition, String reason)
	{
		if (!condition) { throw new IllegalStateException(reason); }
	}
}
