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
import org.l2jmobius.gameserver.model.actor.Creature;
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
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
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
	static final String OPPONENT_VERSION = "ACADEMY_STOCK_STATUS_CHAIN/2";
	static final String EXTENDED_OPPONENT_VERSION = "ACADEMY_STOCK_STATUS_CHAIN/3";
	private static final Set<String> HANDLERS = Set.of("handlers.skill.effects.Buff", "handlers.skill.effects.DefenceTrait",
		"handlers.skill.effects.ImmobileBuff");
	private static final int UNCHARGED_START_ALLOWANCE_MS = 500;
	private static final Set<Stat> OPPONENT_STATS = Set.of(Stat.POWER_DEFENCE, Stat.MAGIC_DEFENCE, Stat.POWER_ATTACK, Stat.MAGIC_ATTACK,
		Stat.POWER_ATTACK_SPEED, Stat.MAGIC_ATTACK_SPEED, Stat.EVASION_RATE, Stat.P_SKILL_EVASION, Stat.M_SKILL_EVASION,
		Stat.SHIELD_RATE, Stat.SHIELD_DEFENCE, Stat.DEFENCE_CRITICAL_RATE, Stat.DEFENCE_CRITICAL_RATE_ADD,
		Stat.DEFENCE_CRITICAL_DAMAGE, Stat.DEFENCE_CRITICAL_DAMAGE_ADD, Stat.PVP_PHYSICAL_DEF, Stat.PVP_MAGICAL_DEF, Stat.PVP_PHYS_SKILL_DEF);
	private static final Set<Stat> ADDITIONAL_OPPONENT_STATS = Set.of(
		Stat.ACCURACY_COMBAT, Stat.CRITICAL_RATE, Stat.CRITICAL_DAMAGE, Stat.MCRITICAL_RATE, Stat.MOVE_SPEED,
		Stat.FIRE_RES, Stat.WATER_RES, Stat.WIND_RES, Stat.EARTH_RES, Stat.HOLY_RES, Stat.DARK_RES,
		Stat.FIRE_POWER, Stat.WATER_POWER, Stat.WIND_POWER, Stat.EARTH_POWER, Stat.HOLY_POWER, Stat.DARK_POWER,
		Stat.HEAL_EFFECT, Stat.P_REUSE, Stat.MAGIC_REUSE_RATE, Stat.REGENERATE_MP_RATE,
		Stat.PHYSICAL_MP_CONSUME_RATE, Stat.MAGICAL_MP_CONSUME_RATE, Stat.DANCE_MP_CONSUME_RATE);

	record Step(int source, int recipient, Skill skill, String rankLaw) { }
	record Program(List<Step> steps, String family) { }
	record Projection<T>(T value, List<Set<Integer>> footprints) { }
	private record Attachment(Creature recipient, BuffInfo state, Queue<BuffInfo> slots, EffectScope contextualScope, long expiresAtMillis,
		List<AbstractEffect> started, List<AbstractFunction> functions)
	{
		Attachment(Player caster, Creature recipient, Skill skill, EffectScope contextualScope, int duration, long expiresAtMillis)
		{
			this(recipient, new BuffInfo(caster, recipient, skill),
				skill.isDebuff() ? recipient.getEffectList().getDebuffs()
					: skill.isDance() ? recipient.getEffectList().getDances() : recipient.getEffectList().getBuffs(),
				contextualScope, expiresAtMillis, new ArrayList<>(), new ArrayList<>());
			state.setAbnormalTime(duration);
		}

		boolean install()
		{
			final var skill = state.getSkill();
			final var caster = state.getEffector();
			skill.applyEffectScope(EffectScope.GENERAL, state, false, true);
			if (contextualScope != null) { skill.applyEffectScope(contextualScope, state, false, true); }
			if (state.getEffects().size() != effectCount(skill, EffectScope.GENERAL) + effectCount(skill, contextualScope)) { return false; }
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

	private static int effectCount(Skill skill, EffectScope scope)
	{
		return scope == null || !skill.hasEffects(scope) ? 0 : skill.getEffects(scope).size();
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

	static Program compileOpponent(Objective objective, Recipe recipe, RankOrder ranks, boolean extended) throws IOException
	{
		final var setup = recipe.setup();
		if (recipe.holdout() || setup == null || setup.statuses().size() != 1 || !objective.blindFixturePin().isEmpty()
			|| !setup.encounter().equals("ordinary")
			|| !setup.equals(new AcademyScenarioSpec(setup.left(), setup.right(), setup.npcs(), setup.encounter(), setup.statuses())))
		{ return null; }
		final var status = setup.statuses().getFirst();
		if (status.source() != 0 || status.recipient() != setup.left().size() || !status.retain() || status.sourceLink() != null
			|| status.recipientLink() != null || status.itemId() != 0 || status.agathionId() != 0) { return null; }
		final var skill = AcademyMechanisticModel.rank(status.id(), status.rank());
		final var scope = recipe.npcCount() == 1 ? EffectScope.PVE : EffectScope.PVP;
		if (!opponentEffects(skill, scope, extended)) { return null; }
		String law = "";
		if (status.acquire())
		{
			if (ranks == null || !ranks.fixture().equals(Job.fixturePin(recipe)) || ranks.laws().size() != 1
				|| !AcademyEnchantWork072.initialRanks(objective, recipe, ranks.inputs()).equals(List.of(new AcademyScenario066.InitialRank(0, skill))))
			{ return null; }
			law = ranks.laws().getFirst();
		}
		return new Program(List.of(new Step(0, status.recipient(), skill, law)), status.acquire() ? "PREPARED" : "OWNED");
	}

	private static boolean opponentEffects(Skill skill, EffectScope scope, boolean extended)
	{
		if (!AcademyCastTiming072.stockDefinition(skill) || !AcademyScenario066.nativeStatus(skill) || !skill.isDebuff()
			|| skill.getTargetType() != TargetType.ONE || skill.isTransformation() || skill.isSelfContinuous()
			|| skill.isAbnormalInstant() || skill.isTriggeredSkill() || skill.getAbnormalType().isNone()
			|| skill.getFlyRadius() != 0 || skill.getFlyType() != null || skill.getHpConsume() != 0
			|| skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0
			|| skill.getItemConsumeId() != 0 || skill.getItemConsumeCount() != 0) { return false; }
		if (effectCount(skill, EffectScope.GENERAL) + effectCount(skill, scope) == 0) { return false; }
		boolean includesAdditionalStat = false;
		for (var effectScope : EffectScope.values())
		{
			if (!skill.hasEffects(effectScope)) { continue; }
			if (effectScope == EffectScope.PVP || effectScope == EffectScope.PVE)
			{
				if (effectScope != scope) { continue; }
			}
			else if (effectScope != EffectScope.GENERAL) { return false; }
			if (skill.getEffects(effectScope).stream().anyMatch(effect -> effect.isInstant() || effect.getTicks() != 0
				|| effect.hasAttachCondition() || effect.getEffectFlags() != EffectFlag.NONE.getMask()
				|| !effect.getClass().getName().equals("handlers.skill.effects.Debuff")
				|| effect.getFuncTemplates() == null || effect.getFuncTemplates().isEmpty()
				|| effect.getFuncTemplates().stream().anyMatch(f -> !OPPONENT_STATS.contains(f.getStat())
					&& !(extended && ADDITIONAL_OPPONENT_STATS.contains(f.getStat()))))) { return false; }
			includesAdditionalStat |= skill.getEffects(effectScope).stream().flatMap(effect -> effect.getFuncTemplates().stream())
				.anyMatch(f -> ADDITIONAL_OPPONENT_STATS.contains(f.getStat()));
		}
		return includesAdditionalStat == extended;
	}

	/**
	 * Calculates the next launch conditional on successful attachment. A resisted cast never reaches
	 * this state in the native recipe. Engagement, the attachment roll and subsequent reactions stay native.
	 */
	static <T> Projection<T> evaluateOpponent(Program program, List<Player> left, Creature recipient, boolean night,
		int horizon, Supplier<T> compute) throws Exception
	{
		final var caster = left.getFirst();
		final var step = program.steps().getFirst();
		final var skill = step.skill();
		if (!AcademyEffectTrace.privateOwner(caster) || caster.isSpawned() || recipient.isSpawned()
			|| recipient.isPlayer() && !AcademyEffectTrace.privateOwner(recipient.asPlayer())
			|| caster.hasSummon() || !books(program, left, false)) { return null; }
		return ConditionGameTime.withStockCaptureNight(night, () ->
		{
			if (!castAllowed(caster, recipient, skill) || recipient.isAlikeDead() || recipient.isInvul()
				|| recipient.isInvulAgainst(skill.getId(), skill.getLevel())
				|| recipient.getEffectList().inspectAbnormalSlot(skill) != AbnormalSlot.FREE
				|| recipient.getEffectList().getBuffInfoBySkillId(skill.getId()) != null
				|| !skill.getTargetList(caster, false, recipient).equals(List.of(recipient))
				|| !(Formulas.trainingEffectRate(caster, recipient, skill, false) > 0)
				|| !(Formulas.trainingEffectRate(caster, recipient, skill, true) > 0)) { return null; }
			final int seconds = Formulas.trainingEffectDuration(caster, recipient, skill).ordinarySeconds();
			if (seconds <= horizon) { return null; }
			final var scope = recipient.isAttackable() ? EffectScope.PVE : EffectScope.PVP;
			final var attachment = new Attachment(caster, recipient, skill, scope, seconds, TimeUnit.SECONDS.toMillis(seconds));
			final var projected = new ArrayList<Projection<T>>(1);
			PlayerNativeWork.run(caster, List.of(recipient), "ACADEMY_STOCK_OPPONENT_STATUS", () ->
			{
				try
				{
					if (!attachment.install()) { return; }
					final T value = compute.get();
					if (value != null) { projected.add(new Projection<>(value, List.of(Set.of(step.recipient())))); }
				}
				finally { attachment.remove(); }
			});
			return projected.isEmpty() ? null : projected.getFirst();
		});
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
					final var attachment = new Attachment(caster, recipient, skill, null, duration, cursor + TimeUnit.SECONDS.toMillis(duration));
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
		if (!castAllowed(caster, target, skill)) { return List.of(); }
		final var selected = skill.getTargetList(caster, false, target);
		return selected.contains(target) && selected.stream().allMatch(team::contains) && new HashSet<>(selected).size() == selected.size()
			? selected.stream().map(Player.class::cast).toList() : List.of();
	}

	private static boolean castAllowed(Player caster, Creature target, Skill skill)
	{
		return !EventDispatcher.getInstance().hasListener(EventType.ON_CREATURE_SKILL_USE, caster)
			&& caster.getTriggerSkills().values().stream().noneMatch(option -> option.getSkillType() == OptionSkillType.MAGIC)
			&& (skill.matchesScalarWeaponConditions(caster.getActiveWeaponItem()) || skill.matchesScalarLevelRange(caster.getLevel()))
			&& caster.checkDoCastConditions(skill) && !skill.blockedByStockEquipment(caster)
			&& skill.checkCondition(caster, target, false, false) && skill.checkCondition(caster, target, true, false)
			&& (caster == target || GeoEngine.getInstance().canSeeTarget(caster, target)
				&& (skill.getCastRange() <= 0 || caster.calculateDistance3D(target) <= skill.getCastRange()));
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

	static boolean active(Creature recipient, Player caster, Skill skill)
	{
		return AcademyScenario066.statusActive(recipient.getEffectList().getBuffInfoBySkillId(skill.getId()), caster,
			skill.getId(), skill.getLevel());
	}

	private AcademyStatusChain072() { }
}
