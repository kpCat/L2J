package org.l2jmobius.gameserver.phantoms.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.conditions.ConditionGameTime;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.options.OptionSkillType;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyNativeWorkWave072.RankOrder;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072;

/** Composes deterministic status attachments on unpublished stock actors before evaluating a combat law. */
final class AcademyStatusChain072
{
	static final String VERSION = "ACADEMY_STOCK_STATUS_CHAIN/1";
	private static final Set<String> HANDLERS = Set.of("handlers.skill.effects.Buff", "handlers.skill.effects.DefenceTrait",
		"handlers.skill.effects.ImmobileBuff");
	private static final int UNCHARGED_START_ALLOWANCE_MS = 500;

	record Step(int source, int recipient, Skill skill, String rankLaw) { }
	record Program(List<Step> steps, String family) { }
	record Projection<T>(T value, List<Set<Integer>> footprints) { }
	private record Attachment(Player recipient, BuffInfo state, Queue<BuffInfo> slots, long expiresAtMillis,
		List<AbstractEffect> started, List<AbstractFunction> functions)
	{
		Attachment(Player caster, Player recipient, Skill skill, int duration, long expiresAtMillis)
		{
			this(recipient, new BuffInfo(caster, recipient, skill),
				skill.isDance() ? recipient.getEffectList().getDances() : recipient.getEffectList().getBuffs(),
				expiresAtMillis, new ArrayList<>(), new ArrayList<>());
			state.setAbnormalTime(duration);
		}

		boolean install()
		{
			final var skill = state.getSkill();
			final var caster = state.getEffector();
			skill.applyEffectScope(EffectScope.GENERAL, state, false, true);
			if (state.getEffects().size() != skill.getEffects(EffectScope.GENERAL).size()) { return false; }
			state.setInUse(true);
			slots.add(state);
			// The stock MP and presence checks read these unpublished slots during the next step.
			// Computation has no effect tick, end task, or icon publication.
			for (var effect : state.getEffects())
			{
				started.add(effect);
				effect.onStart(caster, recipient, skill);
				for (var function : effect.getStatFuncs(caster, recipient, skill))
				{
					functions.add(function);
					recipient.addStatFunc(function);
				}
			}
			return true;
		}

		void remove()
		{
			slots.remove(state);
			state.setInUse(false);
			for (var effect : started.reversed()) { effect.onExit(state.getEffector(), recipient, state.getSkill()); }
			functions.reversed().forEach(recipient::removeStatFunc);
		}
	}
	private record Original(Player actor, double mp, boolean immobilized, float[] defence, int[] defenceCount, int[] immune)
	{
		Original(Player actor)
		{
			this(actor, actor.getCurrentMp(), actor.isImmobilized(), actor.getStat().getDefenceTraits().clone(),
				actor.getStat().getDefenceTraitsCount().clone(), actor.getStat().getTraitsInvul().clone());
		}

		void restore()
		{
			actor.getStatus().setCurrentMp(mp, false);
			actor.getStatus().stopHpMpRegeneration();
			actor.setImmobilized(immobilized);
			System.arraycopy(defence, 0, actor.getStat().getDefenceTraits(), 0, defence.length);
			System.arraycopy(defenceCount, 0, actor.getStat().getDefenceTraitsCount(), 0, defenceCount.length);
			System.arraycopy(immune, 0, actor.getStat().getTraitsInvul(), 0, immune.length);
		}
	}

	static Program compile(Objective objective, Recipe recipe, RankOrder ranks) throws IOException
	{
		final var setup = recipe.setup();
		if (recipe.holdout() || setup == null || setup.statuses().isEmpty() || !objective.blindFixturePin().isEmpty()
			|| !setup.encounter().equals("ordinary")
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses())))
		{ return null; }
		final boolean conditioned = setup.statuses().stream().anyMatch(AcademyScenarioSpec.Status::acquire);
		final int size = setup.left().size();
		if (conditioned && (ranks == null || !ranks.fixture().equals(Job.fixturePin(recipe)))) { return null; }
		final var acquired = conditioned ? AcademyEnchantWork072.initialRanks(objective, recipe, ranks.inputs())
			: List.<AcademyScenario066.InitialRank>of();
		if (conditioned && acquired.size() != ranks.laws().size()) { return null; }
		final var steps = new ArrayList<Step>();
		final var reuse = new HashSet<String>();
		boolean trait = false, immobile = false;
		for (var status : setup.statuses())
		{
			if (status.source() >= size || status.recipient() >= size || status.sourceLink() != null || status.recipientLink() != null
				|| !status.retain() || status.itemId() != 0 || status.agathionId() != 0) { return null; }
			final var skill = AcademyMechanisticModel.rank(status.id(), status.rank());
			if (!supports(skill) || !reuse.add(status.source() + ":" + skill.getReuseHashCode())) { return null; }
			String law = "";
			if (status.acquire())
			{
				final int index = acquired.indexOf(new AcademyScenario066.InitialRank(status.source(), skill));
				if (index < 0) { return null; }
				law = ranks.laws().get(index);
			}
			steps.add(new Step(status.source(), status.recipient(), skill, law));
			for (var effect : skill.getEffects(EffectScope.GENERAL))
			{
				trait |= effect.getName().equals("DefenceTrait");
				immobile |= effect.getName().equals("ImmobileBuff");
			}
		}
		return new Program(List.copyOf(steps), (conditioned ? "PREPARED" : "OWNED") + ":" + (steps.size() == 1 ? "SINGLE" : "CHAIN")
			+ ":" + (trait ? "TRAIT" : "NO_TRAIT") + ":" + (immobile ? "IMMOBILE" : "MOBILE"));
	}

	private static boolean supports(Skill skill)
	{
		if (!AcademyCastTiming072.stockDefinition(skill) || skill.isTransformation() || !skill.isContinuous() || skill.isSelfContinuous()
			|| skill.isDebuff() || skill.hasNegativeEffect() || skill.isAbnormalInstant() || skill.is7Signs() || skill.isHealingPotionSkill()
			|| skill.getAbnormalType().isNone() || skill.getAbnormalTime() <= 0 || skill.getFlyRadius() != 0 || skill.getFlyType() != null
			|| skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0 || skill.getHpConsume() != 0
			|| skill.getItemConsumeId() != 0 || skill.getItemConsumeCount() != 0
			|| !AcademyScenario066.nativeStatus(skill) || !skill.hasEffects(EffectScope.GENERAL)) { return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.GENERAL && skill.hasEffects(scope)) { return false; }
		}
		return skill.getEffects(EffectScope.GENERAL).stream().allMatch(effect -> HANDLERS.contains(effect.getClass().getName())
			&& !effect.hasAttachCondition() && !effect.isInstant() && effect.getTicks() == 0 && effect.getEffectFlags() == EffectFlag.NONE.getMask())
			&& switch (skill.getTargetType())
			{
				case SELF, ONE, PARTY_MEMBER, TARGET_PARTY, PARTY_NOTME, PARTY_OTHER, PARTY, AURA_FRIENDLY, AREA_FRIENDLY -> true;
				default -> false;
			};
	}

	static boolean books(Program program, List<Player> team, boolean materialize)
	{
		for (var step : program.steps())
		{
			final var player = team.get(step.source());
			if (step.rankLaw().isEmpty())
			{
				if (AcademyTactics.trainingSkill(player, step.skill().getId()) != step.skill()) { return false; }
			}
			else if (!step.rankLaw().equals(AcademyEnchantWork072.availableLawPin(AcademyPreparedEnchant072.forecast(player, step.skill()))))
			{ return false; }
		}
		if (!materialize) { return true; }
		for (var step : program.steps())
		{
			if (!step.rankLaw().isEmpty() && !step.rankLaw().equals(AcademyEnchantWork072.availableLawPin(
				AcademyPreparedEnchant072.condition(team.get(step.source()), step.skill())))) { return false; }
		}
		return true;
	}

	static <T> Projection<T> evaluate(Program program, List<Player> team, boolean night, int horizon, Supplier<T> compute) throws Exception
	{
		if (team.stream().anyMatch(actor -> !AcademyEffectTrace.privateOwner(actor) || actor.isSpawned() || actor.hasSummon())
			|| !books(program, team, false)) { return null; }
		return ConditionGameTime.withStockCaptureNight(night, () ->
		{
			final var result = new ArrayList<Projection<T>>(1);
			PlayerNativeWork.run(team.getFirst(), team, "ACADEMY_STOCK_STATUS_CHAIN", () ->
				result.add(evaluateInScope(program, team, horizon, compute)));
			return result.isEmpty() ? null : result.getFirst();
		});
	}

	private static <T> Projection<T> evaluateInScope(Program program, List<Player> team, int horizon, Supplier<T> compute)
	{
		final var attachments = new ArrayList<Attachment>();
		final var footprints = new ArrayList<Set<Integer>>();
		final var original = team.stream().map(Original::new).toList();
		long cursor = 0;
		try
		{
			for (var step : program.steps())
			{
				final var caster = team.get(step.source());
				final var target = team.get(step.recipient());
				final var skill = step.skill();
				final var selected = targets(caster, target, skill, team);
				if (selected.isEmpty()) { return null; }
				final int delay = caster.calculateSkillCastTime(skill);
				if (delay < 0) { return null; }
				cursor += delay + UNCHARGED_START_ALLOWANCE_MS;
				if (!liveThrough(attachments, cursor)) { return null; }
				final int mp = caster.getStat().getMpConsume(skill) + caster.getStat().getMpInitialConsume(skill);
				if (mp < 0 || caster.getCurrentMp() < mp) { return null; }
				caster.getStatus().setCurrentMp(caster.getCurrentMp() - mp, false);
				caster.getStatus().stopHpMpRegeneration();
				for (var recipient : selected)
				{
					if (recipient.isAlikeDead() || recipient.isInvulAgainst(skill.getId(), skill.getLevel())
						|| recipient.getEffectList().getBuffInfoBySkillId(skill.getId()) != null
						|| recipient.getEffectList().inspectAbnormalSlot(skill) != AbnormalSlot.FREE
						|| attachments.stream().anyMatch(entry -> entry.recipient() == recipient
							&& entry.state().getSkill().getAbnormalType() == skill.getAbnormalType())
						|| !(Formulas.trainingEffectRate(caster, recipient, skill, false) >= 100)
						|| !(Formulas.trainingEffectRate(caster, recipient, skill, true) >= 100)
						|| (skill.isDance() ? recipient.getEffectList().getDanceCount() >= PlayerConfig.DANCES_MAX_AMOUNT
							: recipient.getEffectList().getBuffCount() >= recipient.getStat().getMaxBuffCount())) { return null; }
					final var window = Formulas.trainingEffectDuration(caster, recipient, skill);
					final int duration = window.ordinarySeconds();
					if (duration <= horizon || window.masteredSeconds() < duration) { return null; }
					final var attachment = new Attachment(caster, recipient, skill, duration, cursor + TimeUnit.SECONDS.toMillis(duration));
					attachments.add(attachment);
					if (!attachment.install()) { return null; }
				}
				footprints.add(selected.stream().map(team::indexOf).collect(java.util.stream.Collectors.toUnmodifiableSet()));
			}
			if (!liveThrough(attachments, cursor + TimeUnit.SECONDS.toMillis(horizon))) { return null; }
			final var value = compute.get();
			return value == null ? null : new Projection<>(value, List.copyOf(footprints));
		}
		finally
		{
			attachments.reversed().forEach(Attachment::remove);
			original.forEach(Original::restore);
			if (attachments.stream().anyMatch(entry -> entry.slots().contains(entry.state())))
			{ throw new IllegalStateException("Projected status chain retained an attachment"); }
		}
	}

	private static boolean liveThrough(List<Attachment> attachments, long millis)
	{
		return attachments.stream().allMatch(entry -> entry.expiresAtMillis() > millis);
	}

	private static List<Player> targets(Player caster, Player target, Skill skill, List<Player> team)
	{
		if (EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_SKILL_USE, caster)
			|| caster.getTriggerSkills().values().stream().anyMatch(option -> option.getSkillType() == OptionSkillType.MAGIC)
			|| !skill.matchesScalarWeaponConditions(caster.getActiveWeaponItem()) && !skill.matchesScalarLevelRange(caster.getLevel())
			|| !caster.checkDoCastConditions(skill) || skill.blockedByStockEquipment(caster)
			|| !skill.checkCondition(caster, target, false, false) || !skill.checkCondition(caster, target, true, false)
			|| caster != target && (!GeoEngine.getInstance().canSeeTarget(caster, target)
				|| skill.getCastRange() > 0 && caster.calculateDistance3D(target) > skill.getCastRange())) { return List.of(); }
		final var selected = skill.getTargetList(caster, false, target);
		return selected.contains(target) && selected.stream().allMatch(team::contains) && new HashSet<>(selected).size() == selected.size()
			? selected.stream().map(Player.class::cast).toList() : List.of();
	}

	static boolean matches(Program program, List<Player> team, List<Set<Integer>> footprints)
	{
		for (int i = 0; i < program.steps().size(); i++)
		{
			final var step = program.steps().get(i);
			for (int seat = 0; seat < team.size(); seat++)
			{
				if (active(team.get(seat), team.get(step.source()), step.skill()) != footprints.get(i).contains(seat)) { return false; }
			}
		}
		return true;
	}

	private static boolean active(Player recipient, Player caster, Skill skill)
	{
		return AcademyScenario066.statusActive(recipient.getEffectList().getBuffInfoBySkillId(skill.getId()), caster,
			skill.getId(), skill.getLevel());
	}

	private AcademyStatusChain072() { }
}
