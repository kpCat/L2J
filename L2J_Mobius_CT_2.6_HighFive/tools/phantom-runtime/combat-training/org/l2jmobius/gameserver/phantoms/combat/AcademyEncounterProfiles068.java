package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.ToDoubleFunction;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Selects a stable, bounded cover of the encounter features present in admitted stock templates. */
final class AcademyEncounterProfiles068
{
	private record Candidate(NpcTemplate template, Set<String> features) { }

	private static final List<ToDoubleFunction<NpcTemplate>> STATS = List.of(NpcTemplate::getBaseHpMax,
		NpcTemplate::getBasePAtk, NpcTemplate::getBaseMAtk, NpcTemplate::getBasePDef, NpcTemplate::getBaseMDef);
	private static final List<String> STAT_NAMES = List.of("HP", "PATK", "MATK", "PDEF", "MDEF");

	private AcademyEncounterProfiles068() { }

	static List<NpcTemplate> select(StringBuilder out, String axis, List<NpcTemplate> templates, boolean raid)
	{
		return select(out, axis, templates, raid, Set.of(), false);
	}

	static List<NpcTemplate> select(StringBuilder out, String axis, List<NpcTemplate> templates, boolean raid, Set<NpcTemplate> retained,
		boolean includeRace)
	{
		final var groups = new TreeMap<Integer, List<NpcTemplate>>();
		for (var template : templates) { groups.computeIfAbsent(stage(template.getLevel()), _ -> new ArrayList<>()).add(template); }
		final var candidates = new ArrayList<Candidate>();
		final var required = new TreeSet<String>();
		final var mechanics = new HashMap<Skill, Set<String>>();
		for (var group : groups.entrySet())
		{
			final int stage = group.getKey();
			final var peers = group.getValue();
			final double[] medians = STATS.stream().mapToDouble(stat ->
			{
				final var values = peers.stream().mapToDouble(stat).sorted().toArray();
				return Math.max(1, values[values.length / 2]);
			}).toArray();
			for (var template : peers)
			{
				final var features = new TreeSet<String>();
				final String reach = template.getBaseAttackRange() >= 120 ? "RANGED" : "MELEE";
				final String aggro = template.isAggressive() && template.getAggroRange() > 0 ? "AGGRO" : "PASSIVE";
				final String company = raid ? (AcademyCoverage068.bossRoster(template).size() > 1 ? "GUARDED" : "UNGUARDED")
					: social(template) ? "SOCIAL" : "ISOLATED";
				features.add("LEVEL:" + stage);
				features.add("LEVEL_AI:" + stage + ":" + template.getAIType());
				features.add("LEVEL_REACH:" + stage + ":" + reach);
				features.add("LEVEL_COMPANY:" + stage + ":" + company);
				features.add("BEHAVIOR:" + template.getAIType() + ":" + aggro + ":" + company);
				if (includeRace) { features.add("RACE:" + template.getRace()); }
				for (int i = 0; i < STATS.size(); i++)
				{
					final double relative = STATS.get(i).applyAsDouble(template) / medians[i];
					features.add("LEVEL_STAT:" + stage + ":" + STAT_NAMES.get(i) + ":" + (relative < .67 ? "LOW" : relative > 1.5 ? "HIGH" : "MID"));
				}
				collectMechanics(template, features, mechanics, "BODY");
				if (raid)
				{
					for (var member : template.getParameters().getMinionList("Privates"))
					{
						final var guard = org.l2jmobius.gameserver.data.xml.NpcData.getInstance().getTemplate(member.getId());
						features.add("GUARD_AI:" + guard.getAIType());
						collectMechanics(guard, features, mechanics, "GUARD");
					}
				}
				required.addAll(features);
				candidates.add(new Candidate(template, features));
			}
		}
		candidates.sort(Comparator.comparingInt(candidate -> candidate.template().getId()));
		final var selection = new ArrayList<NpcTemplate>();
		for (var candidate : candidates)
		{
			if (retained.contains(candidate.template())) { cover(out, axis, candidate, required, selection); }
		}
		while (!required.isEmpty())
		{
			Candidate best = null;
			int score = 0;
			for (var candidate : candidates)
			{
				final int gain = (int) candidate.features().stream().filter(required::contains).count();
				if (gain > score) { best = candidate; score = gain; }
			}
			if (best == null) { throw new IllegalStateException("ACADEMY_068_ENCOUNTER_FEATURE_UNCOVERED"); }
			cover(out, axis, best, required, selection);
		}
		return List.copyOf(selection);
	}

	private static void cover(StringBuilder out, String axis, Candidate candidate, Set<String> required, List<NpcTemplate> selection)
	{
		final var covered = new TreeSet<>(candidate.features());
		covered.retainAll(required);
		required.removeAll(covered);
		selection.add(candidate.template());
		out.append("ENCOUNTER_REPRESENTATIVE\t").append(axis).append('\t').append(candidate.template().getId()).append('\t')
			.append(candidate.template().getLevel()).append('\t').append(String.join(",", covered)).append('\n');
	}

	static boolean social(NpcTemplate template)
	{
		return template.getClans() != null && !template.getClans().isEmpty() && template.getClanHelpRange() > 0;
	}

	static boolean farmTransfer(List<AcademyScenarioSpec.Npc> fit, List<AcademyScenarioSpec.Npc> blind)
	{
		if (fit.size() != blind.size() || fit.stream().anyMatch(a -> blind.stream().anyMatch(b -> a.id() == b.id())))
		{ return false; }
		final var templates = NpcData.getInstance();
		final var a = templates.getTemplate(fit.getFirst().id());
		final var b = templates.getTemplate(blind.getFirst().id());
		if (a == null || b == null || a.getBasePDef() == b.getBasePDef()
			|| (a.isAggressive() && a.getAggroRange() > 0) != (b.isAggressive() && b.getAggroRange() > 0)
			|| (a.getBaseAttackRange() >= 120) != (b.getBaseAttackRange() >= 120))
		{ return false; }
		return farmRoster(fit, a) && farmRoster(blind, b);
	}

	private static boolean farmRoster(List<AcademyScenarioSpec.Npc> roster, NpcTemplate leader)
	{
		return roster.stream().allMatch(member ->
		{
			final var template = NpcData.getInstance().getTemplate(member.id());
			return template != null && template.isType("Monster") && template.isTargetable() && !template.isFlying()
				&& !template.isUndying() && !template.isQuestMonster()
				&& template.getLevel() == member.level() && AcademyActors.combatNpcAvailable(member.id())
				&& (roster.size() == 1 || social(leader) && social(template) && leader.isClan(template.getClans())
					&& (!template.hasIgnoreClanNpcIds() || !template.getIgnoreClanNpcIds().contains(leader.getId())));
		});
	}

	private static void collectMechanics(NpcTemplate template, Set<String> features, HashMap<Skill, Set<String>> cache, String role)
	{
		for (var skill : template.getSkills().values())
		{
			for (var mechanic : cache.computeIfAbsent(skill, AcademyEncounterProfiles068::mechanics))
			{ features.add(role + ":" + mechanic); }
		}
	}

	private static Set<String> mechanics(Skill skill)
	{
		if (skill.getId() == AcademyNpcScenario068.NPC_ALIENATION) { return Set.of("ACTIVE:DEBUFF:NONE"); }
		// These restored mechanics have their own scenes. Retain the feature weights of the existing representative pool.
		if (skill.getId() == 5622 || skill.getId() == 6648 || skill.getId() == org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy.CLEAR_CORPSE
			|| AcademyNpcScenario068.BLEED_OPENERS.contains(skill.getId()) || skill.getId() == AcademyNpcScenario068.NPC_PETRIFY
			|| skill.getId() == AcademyNpcScenario068.PESTILENCE_PASSIVE
			|| AcademyNpcScenario068.MONASTERY_RANKS.contains(skill.getId()) || AcademyNpcScenario068.DRAGON_VALLEY_RAID_RANKS.contains(skill.getId()))
		{ return Set.of(); }
		if (AcademyNpcScenario068.COMBAT_WINDOW_RANKS.contains(skill.getId()))
		{
			return switch (skill.getId())
			{
				case 5719, 5772, 5773 -> Set.of("ACTIVE:BUFF:NONE");
				case 5937 -> Set.of("ACTIVE:DEBUFF:NONE");
				default -> Set.of();
			};
		}
		if (skill.getId() == AcademyNpcScenario068.GOLEM_BOOM) { return Set.of("ACTIVE:THREAT:AURA"); }
		if (skill.getId() == AcademyNpcScenario068.SOULLESS) { return Set.of(); }
		if (skill.getId() == AcademyNpcScenario068.SPIKE_OF_ANCHOR) { return Set.of("ACTIVE:DEBUFF:ONE", "ACTIVE:THREAT:ONE"); }
		if (skill.getId() == AcademyNpcScenario068.BLAST_OF_ANCHOR) { return Set.of("ACTIVE:DEBUFF:ONE", "ACTIVE:THREAT:ONE"); }
		if (skill.getId() == AcademyNpcScenario068.BURST_OF_PAIN) { return Set.of("ACTIVE:PHYSICAL_DAMAGE:FRONT_AREA", "ACTIVE:THREAT:FRONT_AREA"); }
		if (skill.getId() == AcademyNpcScenario068.BURST_OF_MISPLACE) { return Set.of("ACTIVE:CONTROL:FRONT_AREA", "ACTIVE:THREAT:FRONT_AREA"); }
		if (skill.getId() == AcademyNpcScenario068.RITUAL_OF_ENTOMBMENT) { return Set.of("ACTIVE:STAT:NONE", "ACTIVE:THREAT:NONE"); }
		if (skill.getId() == AcademyNpcScenario068.MIST_OF_OBLIVION) { return Set.of("ACTIVE:PROC:NONE", "ACTIVE:THREAT:NONE"); }
		if (org.l2jmobius.gameserver.model.actor.instance.NaiaSelfDestruct.rank(skill)) { return Set.of("ACTIVE:THREAT:NONE"); }
		if (skill.getId() == AcademyNpcScenario068.FORFEITURE_OF_WILL) { return Set.of("ACTIVE:DEBUFF:NONE"); }
		if (skill.getId() == AcademyNpcScenario068.EARTHWORM_AURA) { return Set.of("ACTIVE:BUFF:NONE"); }
		if (AcademyNpcScenario068.undyingAura(skill) || AcademyNpcScenario068.restoredSustainAura(skill))
		{ return Set.of("ACTIVE:BUFF:NONE"); }
		if (AcademyNpcScenario068.undyingDebuff(skill) || AcademyNpcScenario068.undyingPressure(skill)
			|| AcademyNpcScenario068.restoredNpcControl(skill) || AcademyNpcScenario068.restoredNpcStrike(skill)
			|| AcademyNpcScenario068.restoredControlChain(skill))
		{ return Set.of("ACTIVE:THREAT:NONE"); }
		if (AcademyNpcScenario068.restoredRaidStatus(skill))
		{
			return skill.getId() == AcademyNpcScenario068.TORUMBA_ROAR
				? Set.of("ACTIVE:DEBUFF:ONE", "ACTIVE:THREAT:ONE") : Set.of("ACTIVE:THREAT:NONE");
		}
		final var result = new HashSet<String>();
		for (var binding : AcademyMechanics.bindings(skill))
		{
			if (binding.observation() != AcademyMechanics.Observation.NONE
				&& (skill.getId() != AcademyNpcScenario068.BLOOD_SPURT || binding.mechanism() == AcademyMechanics.Mechanism.THREAT))
			{
				result.add((skill.isPassive() ? "PASSIVE" : "ACTIVE") + ":" + binding.mechanism() + ":" + skill.getTargetType());
			}
		}
		return result;
	}

	private static int stage(int level)
	{
		if (level < 20) { return 1; }
		if (level < 40) { return 20; }
		if (level < 52) { return 40; }
		if (level < 61) { return 52; }
		if (level < 76) { return 61; }
		if (level < 80) { return 76; }
		if (level < 84) { return 80; }
		return 84;
	}
}
