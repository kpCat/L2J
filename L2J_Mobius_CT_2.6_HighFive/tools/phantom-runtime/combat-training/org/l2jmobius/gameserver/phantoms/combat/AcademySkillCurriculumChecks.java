package org.l2jmobius.gameserver.phantoms.combat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.phantoms.player.StockCombatTrainingCapture;

/** Focused stock catalogue controls in a dedicated JVM with an owned game data copy. */
public final class AcademySkillCurriculumChecks
{
	public static void main(String[] args) throws Exception
	{
		if (args.length < 1 || args.length > 3 || !Boolean.getBoolean("phantom.academy.standalone"))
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
			checkNativeGraph();
			if (args.length >= 2) { checkAffectLimitExport(Path.of(args[1])); }
			if (args.length == 3) { checkCapabilities(Path.of(args[2])); }
			StockCombatTrainingCapture.requireDatabaseFree();
			System.out.println("CURRICULUM_CHECKS PASS");
		}
		finally { ThreadPool.shutdown(); }
	}

	private static void checkNativeGraph()
	{
		final var data = SkillData.getInstance();
		final var stun = data.getSkill(48, 1);
		final var nodes = AcademyMechanics.bindings(stun);
		require(nodes.stream().anyMatch(b -> b.mechanism() == AcademyMechanics.Mechanism.CONTROL)
			&& nodes.stream().anyMatch(b -> b.mechanism() == AcademyMechanics.Mechanism.PHYSICAL_DAMAGE), "THUNDER_STORM_COMPOUND");
		for (var scope : EffectScope.values())
		{
			final var effects = stun.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				final int ordinal = AcademyMechanics.ordinalOf(stun, scope, effect);
				require(ordinal >= 0 && nodes.get(ordinal).handler().equals(effect.getClass().getSimpleName())
					&& nodes.get(ordinal).scope() == scope, "EFFECT_OBJECT_ORDINAL");
			}
		}
		require(AcademyMechanics.bindings(data.getSkill(1102, 1)).stream().anyMatch(b ->
			b.handler().equals("MagicalDamageMp") && b.mechanism() == AcademyMechanics.Mechanism.MP_DAMAGE), "MP_BURN_NOT_HP_DAMAGE");
		require(AcademyMechanics.bindings(data.getSkill(239, 1)).stream().allMatch(b ->
			b.execution() == AcademyMechanics.Execution.ACQUIRED_PASSIVE), "EXPERTISE_IS_ACQUIRED_PASSIVE");
	}

	private static void checkCapabilities(Path gzip) throws Exception
	{
		final var loaded = SkillData.getInstance().getLoadedDefinitions();
		final var ranks = new HashSet<String>();
		final var missing = new HashMap<String, String>();
		final var tables = new HashSet<String>();
		String current = "";
		int components = 0, currentComponents = 0;
		try (var reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(gzip)), StandardCharsets.UTF_8)))
		{
			require(("SCHEMA\t" + AcademyMechanics.VERSION).equals(reader.readLine()), "CAPABILITY_SCHEMA");
			String line;
			while ((line = reader.readLine()) != null)
			{
				final String[] fields = line.split("\t", -1);
				tables.add(fields[0]);
				if (fields[0].equals("DISPOSITION")) { missing.put(fields[1] + ":" + fields[2], fields[3] + ":" + fields[4]); }
				if (fields[0].equals("RANK"))
				{
					require(current.isEmpty() || currentComponents > 0, "RANK_MISSING_COMPONENT:" + current);
					current = fields[1] + ":" + fields[2];
					require(ranks.add(current), "DUPLICATE_RANK:" + current);
					currentComponents = 0;
				}
				if (fields[0].equals("COMPONENT"))
				{
					require(current.equals(fields[1] + ":" + fields[2]) && fields.length == 19, "COMPONENT_RANK_OR_SCHEMA");
					if (!fields[4].equals("INTRINSIC"))
					{
						require(Integer.parseInt(fields[3]) == currentComponents && fields[18].matches("[0-9a-f]{64}"), "COMPONENT_ORDINAL_OR_PIN");
					}
					components++;
					currentComponents++;
				}
			}
		}
		require(currentComponents > 0 && ranks.size() == loaded.size() && loaded.stream().allMatch(s -> ranks.contains(s.getId() + ":" + s.getLevel())), "ALL_LOADED_RANKS");
		require(tables.containsAll(List.of("ATTACK", "ITEM_ACTION", "REQUIREMENT", "REFERENCE", "CONDITIONAL_OBJECTIVE",
			"P", "X", "L", "O", "E", "F", "S", "PET", "SET")), "ACQUISITION_COVERAGE");
		for (String key : List.of("2423:2", "2424:3", "2425:4", "2426:5", "2427:6", "9086:2", "21005:3", "21052:4",
			"21053:4", "21056:3", "21061:3", "21071:3", "21079:3", "21153:4", "21154:4", "21170:4", "23068:4"))
		{ require("1:NATIVE_MAX_LEVEL_ALIAS".equals(missing.get(key)), "ITEM_REFERENCE_ALIAS:" + key); }
		for (String id : List.of("10000:1", "10001:1"))
		{ require(ranks.contains(id) || "0:CUSTOM_SKILLS_LOAD_DISABLED".equals(missing.get(id)), "CUSTOM_LOAD_DISPOSITION:" + id); }
		System.out.println("CAPABILITIES ranks=" + ranks.size() + " components=" + components + " dispositions=" + missing.size());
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
