package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;

/** Checks the dispatch order of the parent rank, independently of its value and random laws. */
final class AcademyInitialComposition072
{
	static final String VERSION = "ORDERED_NATIVE_CALLBACK_WITNESSES/1";
	static final String STOCK_PROGRAM = "ACADEMY_STOCK_EFFECT_PROGRAM/2";
	static final String DECLARED_ORDER = "ACADEMY_STOCK_DECLARED_ORDER/1";
	static final String LIFECYCLE_ORDER = "ACADEMY_STOCK_LIFECYCLE_ORDER/2";
	static final String MATCHED = "NATIVE_CALLBACK_ORDER_MATCHED";
	private static final Set<String> VENUES = Set.of("PVP", "PVE", "red", "blue", "RAID_WITH_GUARDS", "RAID_UNGUARDED");
	private static final Set<EffectScope> SCOPES = Set.of(EffectScope.GENERAL, EffectScope.PVE, EffectScope.PVP, EffectScope.SELF);
	private static final Set<String> LIFECYCLE_EVENTS = Set.of("EffectPoint", "Toggle", "SkillFly", "ChannelSkill", "ChannelUpkeep", "AbnormalState");

	private record Step(int ordinal, EffectScope scope, String handler, boolean instant) { }

	/** Primary, unreflected visits conditional on native selection and activation. */
	record StockProgram(TargetType targetType, List<Step> declaration)
	{
		String contract()
		{
			return STOCK_PROGRAM + "/" + encode(declaration);
		}

		List<String> phases()
		{
			return List.of(EffectScope.GENERAL, EffectScope.PVE, EffectScope.PVP, EffectScope.SELF).stream()
				.map(scope -> encode(expected(declaration, scope))).toList();
		}

		private static String encode(List<Step> steps)
		{
			return steps.stream().map(step -> step.ordinal() + ":" + step.scope() + ":" + step.handler()
				+ ":" + (step.instant() ? "INSTANT" : "ATTACH")).collect(Collectors.joining(">"));
		}
	}

	static boolean ordinaryScene(AcademyScenarioSpec setup)
	{
		return VENUES.contains(AcademyNativeEpisode.stockPolicyContext(setup))
			&& setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses()));
	}

	static boolean ordinarySource(Objective objective)
	{
		return objective.component() && objective.first() > 0 && objective.selector().isEmpty() && objective.itemId() == 0
			&& objective.linkedSource().isEmpty() && !objective.transfersMp();
	}

	static boolean supports(Skill skill, List<AcademyMechanics.Binding> bindings)
	{
		return skill != null && skill.isActive() && !skill.isChanneling() && !skill.isToggle() && !skill.isGMSkill()
			&& !skill.isTriggeredSkill() && !skill.isTransformation() && !skill.isSimultaneousCast() && !skill.isSuicideAttack()
			&& bindings.stream().anyMatch(b -> b.scope() != null && b.scope() != EffectScope.SELF)
			&& bindings.stream().allMatch(b -> b.execution() == AcademyMechanics.Execution.CAST
				&& (b.scope() == null ? b.handler().equals("EffectPoint") : SCOPES.contains(b.scope())))
			&& SCOPES.stream().map(skill::getEffects).filter(java.util.Objects::nonNull).flatMap(List::stream)
				.allMatch(effect -> effect.getReferencedSkills().isEmpty());
	}

	static Optional<StockProgram> stockProgram(Skill skill, List<AcademyMechanics.Binding> bindings)
	{
		if (!supports(skill, bindings)) { return Optional.empty(); }
		// Native selection and admission provide the recipient. Skill.applyEffects
		// selects scopes by the actual actors, independently of the target resolver.
		final var declared = declaration(skill);
		if (declared.stream().map(Step::ordinal).distinct().count() != declared.size()
			|| declared.stream().anyMatch(step -> step.ordinal() < 0)) { return Optional.empty(); }
		return Optional.of(new StockProgram(skill.getTargetType(), declared));
	}

	/** Parent visitation order after admission. State changes and child callbacks keep their own laws. */
	static String declaredOrder(Skill skill, List<AcademyMechanics.Binding> bindings)
	{
		if (bindings.isEmpty() || skill.isGMSkill()) { return ""; }
		if (skill.isPassive())
		{
			if (bindings.stream().anyMatch(binding -> binding.scope() != EffectScope.PASSIVE
				|| binding.execution() != AcademyMechanics.Execution.ACQUIRED_PASSIVE)) { return ""; }
			final var steps = declaration(skill, Set.of(EffectScope.PASSIVE));
			// Skill.applyEffects visits PASSIVE once and BuffInfo retains the admitted attachment order.
			if (steps.size() != bindings.size() || steps.stream().anyMatch(step -> step.instant() || step.ordinal() < 0)) { return ""; }
			return DECLARED_ORDER + "/ACQUIRED_PASSIVE/" + StockProgram.encode(steps);
		}
		if (bindings.size() != 1 || !skill.isActive() || skill.isChanneling() || skill.isToggle() || skill.isTriggeredSkill()
			|| skill.isTransformation() || skill.isSimultaneousCast() || skill.isSuicideAttack()) { return ""; }
		final var binding = bindings.getFirst();
		if (binding.scope() == null || !SCOPES.contains(binding.scope()) || !binding.researchable()
			|| binding.mechanism() == AcademyMechanics.Mechanism.TRIGGER_CAST) { return ""; }
		final var effects = skill.getEffects(binding.scope());
		if (effects == null || effects.size() != 1 || !effects.getFirst().getReferencedSkills().isEmpty()) { return ""; }
		// Repeated targets and a refused activation do not introduce a second parent operator.
		final var steps = declaration(skill, Set.of(binding.scope()));
		return steps.size() == 1 && steps.getFirst().ordinal() == binding.ordinal() && binding.ordinal() >= 0
			? DECLARED_ORDER + "/SINGLE_PARENT_VISIT/" + StockProgram.encode(steps) : "";
	}

	/**
	 * Order of the parent callbacks after the native phase has been entered. A
	 * visit can be refused, and a visited effect can change state or invoke a
	 * child. None of those outcomes is implied by this program.
	 */
	static String lifecycleOrder(Skill skill, List<AcademyMechanics.Binding> bindings)
	{
		if (skill == null || skill.isGMSkill() || bindings.isEmpty()
			|| bindings.stream().anyMatch(binding -> binding.scope() == null && !binding.researchable())) { return ""; }
		if (bindings.size() == 1 && bindings.getFirst().scope() == null)
		{
			// An intrinsic with no sibling has no inter-operator order to learn.
			return LIFECYCLE_ORDER + "/SINGLE_INTRINSIC/" + AcademyInitialCurriculum072.bindingKey(bindings.getFirst());
		}
		final var intrinsic = bindings.stream().filter(binding -> binding.scope() == null).toList();
		// These are event boundaries outside the effect list. Their invocation,
		// attribution and state changes remain separate native obligations.
		if (intrinsic.stream().anyMatch(binding -> !LIFECYCLE_EVENTS.contains(binding.handler()))) { return ""; }
		final var declared = declaration(skill, java.util.EnumSet.allOf(EffectScope.class));
		if (declared.size() + intrinsic.size() != bindings.size()) { return ""; }
		for (int i = 0; i < declared.size(); i++)
		{
			final var step = declared.get(i);
			final var binding = bindings.get(i);
			if (step.ordinal() != i || binding.ordinal() != i || binding.scope() != step.scope() || !binding.handler().equals(step.handler()))
			{ return ""; }
		}
		if (skill.isPassive())
		{
			if (!intrinsic.isEmpty() || declared.isEmpty() || declared.stream().anyMatch(step -> step.scope() != EffectScope.PASSIVE)) { return ""; }
			// Skill.applyEffects enters PASSIVE with instant callbacks disabled.
			final var attachments = declared.stream().filter(step -> !step.instant()).toList();
			return LIFECYCLE_ORDER + "/PASSIVE_ATTACH_CANDIDATES=" + StockProgram.encode(attachments);
		}
		if ((!skill.isActive() && !skill.isToggle()) || declared.stream().anyMatch(step -> step.scope() == EffectScope.PASSIVE)) { return ""; }
		// A private operator still occupies its loaded position in the parent.
		// Its execution, child order and native state writes are separate obligations.
		final var launchScopes = skill.channelingEffectsOnlyOnTick() ? List.<EffectScope>of() : List.of(EffectScope.CHANNELING);
		return String.join("/", LIFECYCLE_ORDER,
			"CAST_START=" + visits(declared, false, List.of(EffectScope.START)),
			"APPLY_GENERAL=" + visits(declared, true, List.of(EffectScope.GENERAL), launchScopes),
			"APPLY_PVE=" + visits(declared, true, List.of(EffectScope.GENERAL, EffectScope.PVE), launchScopes),
			"APPLY_PVP=" + visits(declared, true, List.of(EffectScope.GENERAL, EffectScope.PVP), launchScopes),
			"APPLY_SELF=" + visits(declared, true, List.of(EffectScope.SELF)),
			"CHANNEL_TICK=" + (skill.isChanneling() ? visits(declared, false, List.of(EffectScope.CHANNELING)) : ""),
			"BUFF_END_CANDIDATES=" + visits(declared, false, List.of(EffectScope.END)),
			"NATIVE_EVENTS=" + intrinsic.stream().map(AcademyMechanics.Binding::handler).collect(Collectors.joining(",")));
	}

	private static String visits(List<Step> declared, boolean attach, List<EffectScope> scopes)
	{
		return visits(declared, attach, scopes, List.of());
	}

	private static String visits(List<Step> declared, boolean attach, List<EffectScope> scopes, List<EffectScope> appended)
	{
		final var visitOrder = java.util.stream.Stream.concat(scopes.stream(), appended.stream())
			.flatMap(scope -> declared.stream().filter(step -> step.scope() == scope)).toList();
		final var instants = visitOrder.stream().filter(Step::instant);
		// Skill.applyEffects completes the admitted BuffInfo after its scope visits.
		return StockProgram.encode((attach ? java.util.stream.Stream.concat(instants,
			visitOrder.stream().filter(step -> !step.instant())) : instants).toList());
	}

	private static List<Step> declaration(Skill skill)
	{
		return declaration(skill, SCOPES);
	}

	private static List<Step> declaration(Skill skill, Set<EffectScope> scopes)
	{
		final var steps = new ArrayList<Step>();
		for (EffectScope scope : EffectScope.values())
		{
			if (!scopes.contains(scope) || !skill.hasEffects(scope)) { continue; }
			for (var effect : skill.getEffects(scope))
			{
				steps.add(new Step(AcademyMechanics.ordinalOf(skill, scope, effect), scope, effect.getClass().getSimpleName(), effect.isInstant()));
			}
		}
		return List.copyOf(steps);
	}

	static String assess(Objective objective, Recipe recipe, String contract, Result result)
	{
		final var skill = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (skill == null || !ordinarySource(objective) || !ordinaryScene(recipe.setup())) { return "OUTSIDE_CALLBACK_MODEL"; }
		final var bindings = AcademyMechanics.bindings(skill);
		if (!supports(skill, bindings) || !AcademyInitialCurriculum072.compositionContract(skill, bindings).equals(contract))
		{ return "OUTSIDE_CALLBACK_MODEL"; }
		final var opening = result.opening();
		if (!result.outcome().equals("MEASURED")) { return result.outcome(); }
		if (opening == null || opening.compared() || opening.skillId() != skill.getId() || !AcademyKnowledge.validComponentContext(opening.relation()))
		{ return "CALLBACK_OPENING_UNATTRIBUTED"; }
		final var stats = result.metrics();
		final double owner = stats.getOrDefault("primitiveOwnerId", -1d);
		final double selected = stats.getOrDefault("primitiveTargetId", -1d);
		final double epoch = stats.getOrDefault("primitiveOwnerEpoch", -1d);
		final double instance = stats.getOrDefault("primitiveInstanceId", -1d);
		if (owner <= 0 || selected <= 0 || epoch <= 0 || instance <= 0 || owner != stats.getOrDefault("primitiveSourceId", -1d))
		{ return "CALLBACK_OPENING_UNATTRIBUTED"; }
		final var steps = new HashMap<Integer, Step>();
		for (var step : declaration(skill))
		{
			if (step.ordinal() < 0 || steps.putIfAbsent(step.ordinal(), step) != null) { return "OUTSIDE_CALLBACK_MODEL"; }
		}
		final var recipients = new HashMap<Integer, List<Step>>();
		final var self = new ArrayList<Step>();
		for (var atom : result.atoms())
		{
			if (atom.skillId() != skill.getId() || atom.rank() != skill.getLevel() || atom.ordinal() < 0) { continue; }
			final boolean instant = atom.phase().equals("TRIAL") && atom.operation().equals("INSTANT_RESIST");
			final boolean attached = atom.phase().equals("ATTACH") && atom.operation().equals("STATUS");
			if (!instant && !attached) { continue; }
			final var step = steps.get(atom.ordinal());
			if (step == null || step.instant() != instant || !step.scope().name().equals(atom.scope()) || !step.handler().equals(atom.handler())
				|| atom.ownerId() != owner || atom.ownerEpoch() != epoch || atom.instanceId() != instance || atom.sourceId() != owner
				|| atom.before() != 0 || atom.after() != (instant ? 0 : 1))
			{ return "CALLBACK_REFUSED_OR_UNATTRIBUTED"; }
			if (step.scope() == EffectScope.SELF)
			{
				if (atom.targetId() != owner) { return "CALLBACK_RECIPIENT_MISMATCH"; }
				self.add(step);
			}
			else
			{
				if (!self.isEmpty()) { return "CALLBACK_ORDER_MISMATCH"; }
				recipients.computeIfAbsent(atom.targetId(), unused -> new ArrayList<>()).add(step);
			}
		}
		if (recipients.isEmpty() || !self.equals(expected(steps.values(), EffectScope.SELF))) { return "CALLBACK_CHAIN_INCOMPLETE"; }
		if (!AcademyTargetModel.singletonHandler(skill).isEmpty()
			&& (recipients.size() != 1 || !recipients.containsKey((int) selected)))
		{ return "CALLBACK_RECIPIENT_MISMATCH"; }
		for (var witness : recipients.entrySet())
		{
			final var domain = recipientScope(witness.getKey(), (int) owner, (int) selected, opening.relation(), result, objective);
			if (domain == null || !witness.getValue().equals(expected(steps.values(), domain))) { return "CALLBACK_ORDER_OR_RECIPIENT_MISMATCH"; }
		}
		return MATCHED;
	}

	private static List<Step> expected(Collection<Step> steps, EffectScope domain)
	{
		return steps.stream().filter(step -> step.scope() == domain || domain != EffectScope.SELF && step.scope() == EffectScope.GENERAL)
			.sorted(java.util.Comparator.comparing(Step::instant).reversed().thenComparingInt(Step::ordinal)).toList();
	}

	private static EffectScope recipientScope(int recipient, int owner, int selected, String relation, Result result, Objective objective)
	{
		if (recipient == owner) { return EffectScope.PVP; }
		if (recipient == selected)
		{
			final var domain = relation.substring(relation.lastIndexOf('@') + 1).split(":", 2)[0];
			return switch (domain)
			{
				case "PVP", "ALLY" -> EffectScope.PVP;
				case "NPC", "RAID", "RED", "BLUE" -> EffectScope.PVE;
				default -> null;
			};
		}
		final var kind = result.recipients().get(recipient);
		if (kind == AcademyCampaign.Recipient.SECONDARY_ALLY) { return EffectScope.PVP; }
		return kind == AcademyCampaign.Recipient.SECONDARY_ENEMY ? objective.domain() == 'p' ? EffectScope.PVP : EffectScope.PVE : null;
	}

	private AcademyInitialComposition072() { }
}
