package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.enums.npc.AISkillScope;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Proposes a frozen amount for another ordinary NPC. Target FIT, QUAL and BLIND remain independent. */
final class AcademyFamilyTransfer071
{
	private static final String VERSION = "ACADEMY_071_ORDINARY_NPC_AMOUNT/1";
	record Profile(int level, String race, String ai, double hp, int pdef, int mdef, int reach, boolean aggressive, int aggro,
		List<Number> stats, List<String> passives) { }
	record Proposal(AcademyKnowledge.ComponentEstimate donor, String rule) { }
	private record Family(String actor, String target, String atom, Profile profile) { }
	private record Member(int npc, Family family) { }

	private final IntFunction<Profile> profiles;
	private final Map<Family, AcademyKnowledge.ComponentEstimate> donors = new HashMap<>();
	private final Set<Family> conflicts = new HashSet<>();
	private final AcademyKnowledge baseline;

	AcademyFamilyTransfer071(AcademyKnowledge baseline, IntFunction<Profile> profiles)
	{
		this.baseline = baseline;
		this.profiles = profiles;
		if (baseline != null && baseline.products()) { baseline.forEachComponent(this::index); }
	}

	static Profile stock(int npc)
	{
		final var template = NpcData.getInstance().getTemplate(npc);
		if (template == null || !template.isType("Monster") || !template.isTargetable() || template.isFlying()
			|| template.isUndying() || template.isQuestMonster() || !AcademyActors.combatNpcAvailable(npc)
			|| AcademyEncounterProfiles068.social(template)
			|| !template.getParameters().getMinionList("Privates").isEmpty()) { return null; }
		for (var scope : AISkillScope.values()) { if (!template.getAISkills(scope).isEmpty()) { return null; } }
		// Stock NPC class modifiers. Preserve their exact ranks because several change HP, defense or evasion.
		final var passives = template.getSkills().values();
		if (passives.stream().anyMatch(skill -> !skill.isPassive() || skill.getId() < 4408 || skill.getId() > 4416)) { return null; }
		final List<Number> stats = List.of(template.getBaseSTR(), template.getBaseCON(), template.getBaseDEX(), template.getBaseINT(),
			template.getBaseWIT(), template.getBaseMEN(), template.getBaseMpMax(), template.getBaseHpReg(), template.getBaseMpReg(),
			template.getBasePAtk(), template.getBaseMAtk(), template.getBasePAtkSpd(), template.getBaseMAtkSpd(),
			template.getBaseFireRes(), template.getBaseWaterRes(), template.getBaseWindRes(), template.getBaseEarthRes(),
			template.getBaseHolyRes(), template.getBaseDarkRes(), template.getFCollisionRadius(), template.getFCollisionHeight());
		return new Profile(template.getLevel(), template.getRace().name(), template.getAIType().name(), template.getBaseHpMax(),
			template.getBasePDef(), template.getBaseMDef(), template.getBaseAttackRange(), template.isAggressive(), template.getAggroRange(),
			stats, passives.stream().map(skill -> skill.getId() + ":" + skill.getLevel()).sorted().toList());
	}

	private void index(AcademyKnowledge.ComponentEstimate entry)
	{
		if (entry.fittedBlocks() < 24 || entry.qualifiedBlocks() < 24) { return; }
		final var member = member(entry.feature());
		if (member == null || conflicts.contains(member.family())) { return; }
		final var family = member.family();
		final var prior = donors.putIfAbsent(family, entry);
		if (prior == null) { return; }
		if (Double.compare(prior.change(), entry.change()) != 0)
		{
			donors.remove(family);
			conflicts.add(family);
		}
		else if (entry.feature().compareTo(prior.feature()) < 0) { donors.put(family, entry); }
	}

	Proposal candidate(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe fit, String target, List<Double> observed)
	{
		if (observed.size() != 24 || observed.stream().anyMatch(value -> !Double.isFinite(value))) { return null; }
		final var candidate = beforeFit(objective, fit, target);
		if (candidate == null) { return null; }
		final var ordered = observed.stream().sorted().toList();
		return candidate.donor().change() < ordered.get(6) || candidate.donor().change() > ordered.get(17) ? null : candidate;
	}

	Proposal beforeFit(AcademyObjectivePlan.Objective objective, AcademyCampaign.Recipe fit, String target)
	{
		if (donors.isEmpty() || !objective.component() || !objective.single() || objective.domain() != 'o'
			|| objective.leftSize() != 1 || objective.rightSize() != 1 || objective.itemId() != 0
			|| !objective.linkedSource().isEmpty() || !objective.blindFixturePin().isEmpty() || fit.holdout()) { return null; }
		final var setup = fit.setup();
		if (setup == null || !objective.matchesFixture(fit) || !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs())))
		{ return null; }
		final var recipient = member(target);
		if (recipient == null) { return null; }
		if (!objective.selector().equals(AcademyObjectivePlan.componentSelector(recipient.family().atom()))) { return null; }
		final var npc = setup.npcs().getFirst();
		if (npc.id() != recipient.npc() || !npc.equals(new AcademyScenarioSpec.Npc(npc.id(), recipient.family().profile().level()))) { return null; }
		final String context = target.substring(0, target.indexOf('!'));
		final var donor = donors.get(recipient.family());
		if (donor == null || donor.feature().equals(target) || baseline.components(context).stream().anyMatch(row -> row.feature().equals(target)))
		{ return null; }
		return new Proposal(donor, PhantomCombatScenarioGenerator.digest(VERSION + "\n" + recipient.family()));
	}

	private Member member(String feature)
	{
		if (!AcademyKnowledge.validComponent(feature) || AcademyKnowledge.probabilityFeature(feature) || feature.startsWith("K@0:0@")) { return null; }
		final int end = feature.indexOf('!');
		final String atom = feature.substring(end + 1);
		if (!atom.matches("[0-9]+:GENERAL:[A-Za-z0-9_]+:(INSTANT:HP|ATTACH:DURATION_SECONDS):TARGET")) { return null; }
		final String[] context = feature.substring(0, end).split("@", -1);
		if (context.length != 5 || !context[4].startsWith("NPC:")) { return null; }
		final String[] target = context[4].split(":", 4);
		if (target.length != 4 || !target[1].matches("[1-9][0-9]{0,8}") || !target[2].matches("[1-9][0-9]{0,2}")) { return null; }
		final int npc = Integer.parseInt(target[1]);
		final var profile = profiles.apply(npc);
		if (profile == null || profile.level() != Integer.parseInt(target[2])) { return null; }
		return new Member(npc, new Family(String.join("@", context[0], context[1], context[2], context[3]),
			target[2] + ":" + target[3], atom, profile));
	}
}
