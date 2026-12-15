package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.status.CreatureStatus;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.CommonSkill;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.qol.PersonalCharacterQoLService;

/** Read-only stock functions. These results are deliberately outside the Academy evidence codec. */
final class AcademyMechanisticModel
{
	static final String DIRECT_COMPOSITION_SCHEMA = "ACADEMY_STOCK_DIRECT_COMPOSITION/1";
	static final String SINGLE_OPERATOR_SCHEMA = "ACADEMY_STOCK_SINGLE_OPERATOR/1";
	static final String ACQUIRED_EXPERTISE = "ACADEMY_STOCK_ACQUIRED_EXPERTISE/1/AFTER_NATIVE_CLASS_BOOK";

	static OptionalInt preparedExpertise(PlayerClass profession, int level, Skill acquired)
	{
		if (profession == null || acquired == null || acquired.getId() != CommonSkill.EXPERTISE.getId() || !acquired.isPassive()
			|| rank(acquired.getId(), acquired.getLevel()) != acquired) { return OptionalInt.empty(); }
		final int grade = PhantomCombatStockLoadout.expertiseAt(profession, level);
		return grade == acquired.getLevel() ? OptionalInt.of(grade) : OptionalInt.empty();
	}

	enum Rule
	{
		RANK_DEFINITION("SkillData.getExactSkill", "skillId,rank,stock", "baseCost,baseTime,target,effectBindings", "acquisition and outcomes separate"),
		CAST_COST_TIME("Creature.calculateSkillCastTime+CreatureStat.getMpConsume+CreatureStat.getMpInitialConsume",
			"rank,actorStats,shots,buffs", "castMs,initialMp,finishMp", "current state only; no interruption, recharge or upkeep"),
		CAST_SCHEDULE("Creature.calculateSkillCastTime+Creature.scheduledCastImpactMillis+AcademyEffectTrace.completedCastSchedule",
			"rank,actorSpeed,shotState,ordinaryCast",
			"advertisedMs,requestedImpactMs",
			"only requested delays for the ordinary completed path; scheduler and work callbacks remain measured"),
		REUSE("PhantomDirectCombat057.skillReuse+PhantomDirectCombat057.randomSkillReuse",
			"rank,actorStats,classBalance,mastery", "nominalReuseMs,masteryBranch", "player magic or physical skill; no timer armed"),
		STATUS_NEED("PhantomSupportEffectAuthority.status", "incomingRank,activeRank,activeAbnormalSlot,remainingTime",
			"missing,nearExpiry,healthy", "support forecast; does not apply a status"),
		DIRECT_HEAL("Heal+Formulas.calcInstantHeal+Formulas.healCriticalChance+PhantomSupportEffectAuthority.instantHealRecovery",
			"rank,sourceStats,targetStats,recoverableHp,shots", "noncriticalRecovery,criticalRecovery,criticalChance,expectedRecovery",
			"one admitted ordinary Heal handler at current HP and charge; cast completion and recipient ordering are separate"),
		INSTANT_NUMERIC_STATE("AcademyConditionalEffects072+Skill.getEffects+AbstractEffect.onStart",
			"exactRank,scope,recipientCalculator,recipientBook,currentResources",
			"resource,before,after",
			"one admitted deterministic callback on a private player; roster admission and timers stay native"),
		EFFECT_POINT_LOCAL_WRITE(AcademyStockThreat072.SCHEMA,
			"exactRank,nativePhase,actualSource,actualReceiver,activeTrap,entryBefore",
			"entryAfter",
			"conditional direct or visible observer hate write; selection, pursuit and later AI changes stay native"),
		PARTY_HEAL("PhantomSupportEffectAuthority.partyHealUtility",
			"rank,roster,resources,position,shots", "stockUtility", "AI estimate; does not certify target execution"),
		PHYSICAL_HIT("PhysicalDamage+Formulas.calcTrainingPhysicalDamage",
			"rank,attack,defence,position,attributes,gear,shots,context", "neutralSpreadHit",
			"conditional noncritical landed hit against a Monster; no shield, procs or HP transition"),
		PHYSICAL_DAMAGE_LAW("PhysicalDamage+Formulas.captureTrainingPhysicalSkillBranch+AcademyPhysicalDamageLaw",
			"exactRank,stats,charges,shield,heading,positions,weaponSpread,physicalSkillPower,evasion,configuration",
			"integerDamageMass,expectedOfferedDamage,evasion,minimum,maximum",
			"first ordinary PhysicalDamage effect at admitted impact; subsequent debuff, reflection and pool writes stay native"),
		MAGICAL_HIT("MagicalDamage+Formulas.calcTrainingMagicDamage",
			"rank,attack,defence,attributes,gear,shots,context", "neutralSpreadHit",
			"conditional successful noncritical hit against a Monster; no procs or HP transition"),
		MAGICAL_DAMAGE_LAW("MagicalDamage+Formulas.captureTrainingMagicBranch+AcademyMagicDamageLaw",
			"exactRank,stats,charges,weaponSpread,shield,heading,position,level,magicResistance,configuration",
			"integerDamageMass,expectedOfferedDamage,minimum,maximum",
			"ordinary MagicalDamage at an admitted impact; reflection, resources, movement, timing and pool writes stay native"),
		DAMAGE_POOLS("CreatureStatus.afterDamage+PlayerStatus.reduceHpNative",
			"settledDamage,observedHp,observedCp,cpEligible", "remainingHp,remainingCp",
			"conditional after native admission and redirect/mitigation; no duel floor, death, triggers or interleaving writes"),
		BASIC_FIRST_IMPACT("AcademyBasicAttackModel.launch+AcademyMechanisticModel.damagePools",
			"stockLaunch,observedHp,observedCp,cpEligible",
			"expectedRemainingHpRange,expectedRemainingCpRange,poolDepletionProbabilityRange",
			"conditional first part only; fixed pools, no redirection, interleaving or launch-to-impact changes"),
		BASIC_FIXED_SWING("Creature.doAttackHitByDual+AcademyImpact.finishPart+AcademyBasicAttackModel.fixedSwing",
			"stockLaunch,observedHp,observedCp,cpEligible",
			"expectedRemainingHpRange,expectedRemainingCpRange,hpLossProbabilityRange,cpLossProbabilityRange,"
				+ "hpDepletionProbabilityRange,contactProbabilityRange,missProbability",
			"conditional complete swing; direct admission and ordinary depletion; no extra mitigation, reflections, triggers, redirects or interleaving"),
		BASIC_REFLECTION("Creature.basicAttackReflectionAllowedByLevel+Creature.basicAttackReflectedDamage",
			"landedRawDamage,weapon,attackerPlayerLevel,defenderLevel,raid,invulnerable,reflectPercent,defenderMaximumHp",
			"reflectionRoute,submittedReflectionDamage",
			"one landed ordinary strike; excludes the admission roll, reflect installation and damage pools after submission"),
		PASSIVE_STATS("CreatureStat.readAcademyStatsWithout+Calculator.removeOwner+AcademyScenario066.optionStats",
			"exactAcquiredRank,orderedStatFunctions,preparedOwnerState,paperdoll,gameDayOrNight",
			"stockStatsWithoutRank,stockStatsWithRank",
			"detached stock actor; numeric functions with paperdoll and explicit day/night apply conditions, no reactions"),
		PASSIVE_TRAIT_STATE("AcademyConditionalEffects072+Skill.getEffects+AbstractEffect.onStart/onExit",
			"exactRank,effectSlot,traitMultipliers,traitCounts,immunityCounts,admittedPhase",
			"updatedTraitMultipliers,updatedTraitCounts,updatedImmunityCounts",
			"trait transition after entry into an admitted passive callback; acquisition and other effects retain their own proofs"),
		STOCK_RECIPIENTS("Skill.getTargetList+AcademyTargetModel",
			"rank,source,currentTarget,party,summons,positions,radius,alive", "orderedRecipientIds",
			"stock handler on a fixed private scene; permission, cast completion, and effects remain separate"),
		AREA_RECIPIENT_DISTRIBUTION("ILimitedTargetTypeHandler.getUncappedTargetList+Skill.getAffectLimit+AcademyTargetModel",
			"exactRank,selectedTarget,orderedWorld,positions,visibility,instance,zone,party,capBase,capDrawBound",
			"orderedRecipientPrefixes,integerWeights,denominator",
			"ordinary AREA/AURA at fixed dispatch state; no cast admission, damage or tactical credit"),
		SOUL_DEPLETION("Skill.getMaxSoulConsumeCount+Player.decreaseSouls",
			"ordinaryRank,availableSoulsAtDebit", "deterministicPaidSouls",
			"one admitted owner cast; full depletion when the available pool is positive and at most the rank limit"),
		CONTINUOUS_ROLL("Skill.applyEffects+Formulas.trainingEffectRate+AcademyTactics.stockEffectChance",
			"exactRank,level,baseStats,magicAttack,magicDefence,traits,attributes,buffs,blessedShot",
			"conditionalLandProbability",
			"one admitted ordinary recipient; excludes self scope, slot competition, duration and effect execution"),
		OWNER_ITEM_DEBIT("Skill.getItemConsumeId+Skill.getItemConsumeCount+Creature.beginCast",
			"rank,stackableItem,availableCount", "itemId,paidCount",
			"one admitted ordinary owner cast; validates inventory at payment, cast and effects have separate obligations"),
		OWNER_CAST_MP("CreatureStat.getMpInitialConsume+CreatureStat.getMpConsume+Creature.beginCast+Creature.onMagicHitTimer",
			"exactRank,ownerStatsAtStart,ownerStatsAtImpact,mpBeforeEachDebit",
			"startMp,impactMp",
			"ordinary owner cast with native impact and matching writes at both debits; no partial cast, dance, channel, item or linked source"),
		OWNER_FIXED_REUSE("Skill.isStatic+Skill.getReuseDelay+Creature.beginCast+Formulas.calcSkillMastery",
			"rank,defaultClassReuse", "armedDelayMs",
			"one admitted ordinary static owner cast with all class coefficients equal to one; no mastery branch"),
		ABNORMAL_SLOT("Skill.applyEffects+EffectList.inspectAbnormalSlot+EffectList.addNative",
			"exactRank,recipient,activeSlotOwner,abnormalLevel,blockedSlots,beneficialBlock",
			"free,refreshSameSkill,replaceOtherSkill,blocked",
			"conditional on reaching EffectList.add; no probability, capacity eviction, duration or stat application"),
		BUFF_STAT_PAYLOAD("AbstractEffect.getStatFuncs+CreatureStat.readAcademyStatsWith+AcademyEffectTrace.numericBuff",
			"exactAcquiredRank,recipientCalculator,ordinaryBuffHandler,admittedAttachment",
			"stockStatAfterAttachment",
			"numerical payload of one admitted Buff; legality, effect lifetime and slot eviction remain separate"),
		ADMITTED_CALCULATOR_PAYLOAD("BuffInfo.initializeEffects+AbstractEffect.getStatFuncs+CreatureStat.readAcademyStatsWith",
			"exactRank,scope,slot,source,recipient,calculatorAndConditionsAtAttachment",
			"stockStatQueryAfterAdmittedAttachment",
			"one admitted declarative callback; normal calculator query on private actors; no admission or elapsed-time inference"),
		NPC_TEMPLATE_ATTRIBUTE_FACTOR("NpcTemplate+Creature.getAttackElement+Formulas.calcAttributeBonus",
			"exactNpcBookAnnotation,npcTemplate,observerPaperdoll,actualAttackDirection,attackAndDefenceAttributes",
			"conditionalBasicAttackAttributeMultiplier",
			"NPC template annotation in a private same-instance scene; does not select a target or predict a hit"),
		STATUS_DURATION("BuffInfo+Formulas.trainingEffectDuration",
			"exactRank,casterMastery,recipientStats,traits,attributes,debuffDurationResistConfig",
			"ordinarySeconds,masteredSeconds,masteryProbability",
			"one ordinary applied effect, without explicit duration or personalization; not the actual expiry"),
		OWNER_PROJECTILE_DEBIT("Creature.consumeProjectile+Player.reduceArrowCount",
			"admittedBowOrCrossbow,loadedProjectileStack,owner",
			"projectileId,paidCount",
			"one stack item per admitted launch including a miss; validates the actual owner debit, outcomes remain independent");

		final String source;
		final String inputs;
		final String outputs;
		final String domain;

		Rule(String source, String inputs, String outputs, String domain)
		{
			this.source = source;
			this.inputs = inputs;
			this.outputs = outputs;
			this.domain = domain;
		}
	}

	record Reuse(int nominalMillis, boolean masteryBranch) { }
	record Cast(int millis, int initialMp, int finishMp, int range, int baseReuse, int hpCost, int reagent, int reagentCount,
		Optional<Reuse> reuse) { }
	record Hit(Rule rule, double conditionalDamage) { }
	record DamagePools(double remainingHp, double remainingCp) { }
	enum ReflectionRoute { MELEE, RANGED, RAID_LEVEL, RANGED_AND_RAID_LEVEL, INVULNERABLE }
	record BasicReflection(ReflectionRoute route, int submittedDamage) { }
	private static final boolean BASIC_REFLECTION_AVAILABLE = basicReflectionAvailable();
	enum DurationScope { NO_RESIST_STATIC, NO_RESIST_MASTERY, DEBUFF_RESISTS_STATIC, DEBUFF_RESISTS_MASTERY, UNSUPPORTED }

	static Skill rank(int id, int level)
	{
		if (id <= 0 || level <= 0) { return null; }
		final Skill skill = SkillData.getInstance().getExactSkill(id, level);
		return skill != null && skill.getId() == id && skill.getLevel() == level ? skill : null;
	}

	static List<Rule> candidates(Skill skill, List<AcademyMechanics.Binding> bindings)
	{
		final var result = new java.util.ArrayList<Rule>();
		result.add(Rule.RANK_DEFINITION);
		if (ordinaryCast(skill))
		{
			result.add(Rule.CAST_COST_TIME);
			if (skill.isMagic() || skill.isPhysical()) { result.add(Rule.REUSE); }
			if (skill.getMaxSoulConsumeCount() > 0) { result.add(Rule.SOUL_DEPLETION); }
		}
		if (AcademyCastTiming072.stockDefinition(skill)) { result.add(Rule.CAST_SCHEDULE); }
		if (supportStatus(skill)) { result.add(Rule.STATUS_NEED); }
		if (!AcademyTargetModel.handler(skill).isEmpty()) { result.add(Rule.STOCK_RECIPIENTS); }
		if (AcademyTargetModel.areaCap(skill).isPresent()) { result.add(Rule.AREA_RECIPIENT_DISTRIBUTION); }
		if (AcademyMagicDamageLaw.supports(skill)) { result.add(Rule.MAGICAL_DAMAGE_LAW); }
		if (AcademyPhysicalDamageLaw.supports(skill)) { result.add(Rule.PHYSICAL_DAMAGE_LAW); }
		if (plainHeal(skill)) { result.add(Rule.DIRECT_HEAL); }
		if (AcademyConditionalEffects072.supports(skill)) { result.add(Rule.INSTANT_NUMERIC_STATE); }
		if (bindings.stream().anyMatch(binding -> binding.handler().equals("EffectPoint"))) { result.add(Rule.EFFECT_POINT_LOCAL_WRITE); }
		if (skill.getTargetType() == TargetType.PARTY && bindings.stream().anyMatch(binding -> binding.mechanism() == AcademyMechanics.Mechanism.HEAL))
		{ result.add(Rule.PARTY_HEAL); }
		final Rule damage = damageRule(skill);
		if (damage != null)
		{
			result.add(damage);
			result.add(Rule.DAMAGE_POOLS);
		}
		if (ordinaryContinuous(skill)) { result.add(Rule.CONTINUOUS_ROLL); }
		if (namedAbnormalSlot(skill)) { result.add(Rule.ABNORMAL_SLOT); }
		if (AcademyActiveStat072.available() && org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.numericBuff(skill))
		{ result.add(Rule.BUFF_STAT_PAYLOAD); }
		if (java.util.Arrays.stream(EffectScope.values()).filter(skill::hasEffects).anyMatch(scope ->
			java.util.stream.IntStream.range(0, skill.getEffects(scope).size())
				.anyMatch(index -> AcademyConditionalEffects072.calculatorCallback(skill, scope, index).isPresent())))
		{ result.add(Rule.ADMITTED_CALCULATOR_PAYLOAD); }
		if (durationScope(skill) != DurationScope.UNSUPPORTED) { result.add(Rule.STATUS_DURATION); }
		if (AcademyPassiveStats.stockDefinition(skill)) { result.add(Rule.PASSIVE_STATS); }
		if (AcademyNpcElement068.annotation(skill)) { result.add(Rule.NPC_TEMPLATE_ATTRIBUTE_FACTOR); }
		if (skill.isPassive() && skill.hasEffects(EffectScope.PASSIVE)
			&& java.util.stream.IntStream.range(0, skill.getEffects(EffectScope.PASSIVE).size())
				.anyMatch(index -> AcademyConditionalEffects072.passiveTraitCallback(skill, EffectScope.PASSIVE, index).isPresent()))
		{ result.add(Rule.PASSIVE_TRAIT_STATE); }
		if (AcademyStockDebit071.itemCost(skill) != null) { result.add(Rule.OWNER_ITEM_DEBIT); }
		if (AcademyOwnerMp072.stockDefinition(skill)) { result.add(Rule.OWNER_CAST_MP); }
		if (AcademyStockDebit071.fixedReuse(skill) > 10) { result.add(Rule.OWNER_FIXED_REUSE); }
		return List.copyOf(result);
	}

	record DirectComposition(String schema, Skill skill, String targetHandler, String effectHandler)
	{
		String contract()
		{
			return String.join("/", schema, targetHandler, EffectScope.GENERAL.name(), effectHandler);
		}
	}

	/** One declared operator after native admission. Its result, rolls and lifetime remain separate obligations. */
	static Optional<DirectComposition> directComposition(Skill skill, List<AcademyMechanics.Binding> bindings, List<Rule> rules)
	{
		if (skill == null) { return Optional.empty(); }
		final String target = AcademyTargetModel.singletonHandler(skill);
		if (target.isEmpty() || skill.isGMSkill() || skill.isTriggeredSkill() || skill.isTransformation()
			|| skill.isSimultaneousCast() || skill.isSuicideAttack()) { return Optional.empty(); }
		final var effects = bindings.stream().filter(binding -> binding.scope() != null).toList();
		if (effects.size() != 1 || effects.getFirst().scope() != EffectScope.GENERAL
			|| bindings.stream().anyMatch(binding -> binding.scope() == null && !binding.handler().equals("EffectPoint")))
		{ return Optional.empty(); }
		final var effect = effects.getFirst();
		final boolean local = (effect.handler().equals("Buff") && effect.type() == EffectType.BUFF) || rules.stream().anyMatch(rule -> switch (rule)
		{
			case DIRECT_HEAL, PHYSICAL_DAMAGE_LAW, MAGICAL_DAMAGE_LAW -> true;
			default -> false;
		});
		if (local && (skill.getTargetType() == TargetType.ONE || skill.getTargetType() == TargetType.SELF))
		{ return Optional.of(new DirectComposition(DIRECT_COMPOSITION_SCHEMA, skill, target, effect.handler())); }
		if (effect.execution() != AcademyMechanics.Execution.CAST || !skill.getEffects(EffectScope.GENERAL).getFirst().getReferencedSkills().isEmpty())
		{ return Optional.empty(); }
		return Optional.of(new DirectComposition(SINGLE_OPERATOR_SCHEMA, skill, target, effect.handler()));
	}

	/** Resolve the conditional structure on the current private input using the registered native handler. */
	static Optional<WorldObject> directCompositionRecipient(DirectComposition program, Player caster, Creature selected)
	{
		if (!AcademyActors.current(caster) || AcademyTactics.trainingSkill(caster, program.skill().getId()) != program.skill()
			|| !program.targetHandler().equals(AcademyTargetModel.singletonHandler(program.skill())))
		{ return Optional.empty(); }
		return AcademyTargetModel.recipients(caster, selected, program.skill()).filter(targets -> targets.size() == 1).map(List::getFirst);
	}

	private static boolean ordinaryCast(Skill skill)
	{
		return skill.isActive() && !skill.isChanneling() && !skill.isToggle();
	}

	private static boolean supportStatus(Skill skill)
	{
		return ordinaryCast(skill) && !skill.getAbnormalType().isNone() && !skill.isDebuff() && !skill.hasNegativeEffect();
	}

	static boolean ordinaryContinuous(Skill skill)
	{
		return ordinaryCast(skill) && !skill.isGMSkill() && skill.isContinuous() && !skill.isSelfContinuous()
			&& !skill.getAbnormalType().isNone() && skill.getAbnormalTime() > 0;
	}

	private static boolean namedAbnormalSlot(Skill skill)
	{
		return ordinaryContinuous(skill) && !skill.isAbnormalInstant() && !skill.isSimultaneousCast();
	}

	static DurationScope durationScope(Skill skill)
	{
		if (!namedAbnormalSlot(skill) || skill.isTriggeredSkill() || skill.isTransformation() || skill.isHeroSkill())
		{ return DurationScope.UNSUPPORTED; }
		if (skill.isDebuff())
		{ return skill.isStatic() ? DurationScope.DEBUFF_RESISTS_STATIC : DurationScope.DEBUFF_RESISTS_MASTERY; }
		return skill.isStatic() ? DurationScope.NO_RESIST_STATIC : DurationScope.NO_RESIST_MASTERY;
	}

	static boolean plainHeal(Skill skill)
	{
		return ordinaryCast(skill) && AcademyTactics.directHandler(skill).equals("Heal")
			&& switch (skill.getTargetType())
			{
				case ONE, SELF, PARTY_MEMBER, PARTY_OTHER, PARTY -> true;
				default -> false;
			};
	}

	private static Rule damageRule(Skill skill)
	{
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (skill.getTargetType() != TargetType.ONE || effects == null || effects.size() != 1 || effects.getFirst().hasAttachCondition()) { return null; }
		return switch (effects.getFirst().getClass().getName())
		{
			case "handlers.skill.effects.PhysicalDamage" -> skill.isPhysical() ? Rule.PHYSICAL_HIT : null;
			// MagicalDamage.onStart special-cases the cubic action 4049.
			case "handlers.skill.effects.MagicalDamage" -> skill.isMagic() && skill.getId() != 4049 ? Rule.MAGICAL_HIT : null;
			default -> null;
		};
	}

	private static boolean sameScene(Player actor, Creature target)
	{
		return AcademyActors.current(actor) && AcademyActors.current(target)
			&& actor.getInstanceId() == target.getInstanceId() && !actor.isAlikeDead() && !target.isAlikeDead();
	}

	static Optional<AcademyBasicAttackModel.Forecast> basic(Player actor, Creature target, boolean night)
	{
		if (!sameScene(actor, target) || !AcademyActors.opponents(actor, target) || actor.isAttackDisabled() || target.isInvul())
		{ return Optional.empty(); }
		return AcademyBasicAttackModel.launch(actor, target, actor.isChargedShot(ShotType.SOULSHOTS), night);
	}

	static Optional<Cast> cast(Player actor, Skill skill)
	{
		if (!AcademyActors.current(actor) || skill == null || AcademyTactics.trainingSkill(actor, skill.getId()) != skill
			|| !ordinaryCast(skill)) { return Optional.empty(); }
		final var reuse = skill.isMagic() || skill.isPhysical() ? Optional.of(new Reuse(PhantomDirectCombat057.skillReuse(actor, skill),
			PhantomDirectCombat057.randomSkillReuse(actor, skill))) : Optional.<Reuse>empty();
		return Optional.of(new Cast(actor.calculateSkillCastTime(skill), actor.getStat().getMpInitialConsume(skill),
			actor.getStat().getMpConsume(skill), actor.getMagicalAttackRange(skill), skill.getReuseDelay(), skill.getHpConsume(),
			skill.getItemConsumeId(), skill.getItemConsumeCount(), reuse));
	}

	static Optional<AcademyCastTiming072.Forecast> castTiming(Player actor, Skill skill)
	{
		return AcademyActors.current(actor) ? AcademyCastTiming072.forecast(actor, skill) : Optional.empty();
	}

	static Optional<PhantomSupportEffectAuthority.Status> status(Player actor, Player target, Skill skill, int rebuffSeconds)
	{
		if (!sameScene(actor, target) || actor != target && !AcademyActors.allies(actor, target) || skill == null
			|| !supportStatus(skill) || cast(actor, skill).isEmpty() || rebuffSeconds < 0) { return Optional.empty(); }
		return Optional.of(PhantomSupportEffectAuthority.status(target, skill, rebuffSeconds));
	}

	static OptionalDouble continuousLand(Player actor, Creature target, Skill skill)
	{
		if (!sameScene(actor, target) || skill == null || !ordinaryContinuous(skill) || cast(actor, skill).isEmpty()
			|| target.isInvulAgainst(skill.getId(), skill.getLevel())
			|| (skill.hasNegativeEffect() || skill.isDebuff() ? !AcademyActors.opponents(actor, target) || target.isInvul()
				: !(target instanceof Player ally) || !AcademyActors.allies(actor, ally)))
		{ return OptionalDouble.empty(); }
		final double chance = AcademyTactics.stockEffectChance(actor, target, skill, actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS));
		return Double.isFinite(chance) ? OptionalDouble.of(chance) : OptionalDouble.empty();
	}

	static Optional<AbnormalSlot> abnormalSlot(Player actor, Creature target, Skill skill)
	{
		if (!sameScene(actor, target) || skill == null || !namedAbnormalSlot(skill)
			|| AcademyTactics.trainingSkill(actor, skill.getId()) != skill
			|| target.isInvulAgainst(skill.getId(), skill.getLevel())
			|| (skill.hasNegativeEffect() || skill.isDebuff() ? !AcademyActors.opponents(actor, target) || target.isInvul()
				: !(target instanceof Player ally) || actor != ally && !AcademyActors.allies(actor, ally)))
		{
			return Optional.empty();
		}
		final var transition = target.getEffectList().inspectAbnormalSlot(skill);
		return transition == AbnormalSlot.UNMODELED ? Optional.empty() : Optional.of(transition);
	}

	static java.util.Map<org.l2jmobius.gameserver.model.stats.Stat, Double> buffStatPayload(Player actor, Player target, Skill skill)
	{
		return AcademyActiveStat072.available() && sameScene(actor, target) && (actor == target || AcademyActors.allies(actor, target))
			? org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.projectNumericBuff(actor, target, skill) : java.util.Map.of();
	}

	/** Caller supplies the recipient in the ordinary cast route, before any attachment writes. */
	static Optional<Formulas.TrainingEffectDuration> duration(Player actor, Creature recipient, Skill skill)
	{
		if (skill == null || durationScope(skill) == DurationScope.UNSUPPORTED || !sameScene(actor, recipient)
			|| !(recipient instanceof Player || recipient instanceof Monster) || actor.isGM()
			|| AcademyTactics.trainingSkill(actor, skill.getId()) != skill
			|| recipient.isInvulAgainst(skill.getId(), skill.getLevel())
			|| (skill.hasNegativeEffect() || skill.isDebuff() ? !AcademyActors.opponents(actor, recipient) || recipient.isInvul()
				: !(recipient instanceof Player ally) || actor != ally && !AcademyActors.allies(actor, ally)))
		{ return Optional.empty(); }
		final var personalization = PersonalCharacterQoLService.getInstance();
		if (personalization.isPersonalUser(actor) || recipient instanceof Player player && personalization.isPersonalUser(player))
		{ return Optional.empty(); }
		final var prediction = Formulas.trainingEffectDuration(actor, recipient, skill);
		return prediction.ordinarySeconds() > 0 && prediction.masteredSeconds() >= prediction.ordinarySeconds()
			? Optional.of(prediction) : Optional.empty();
	}

	static OptionalInt partyHeal(Player actor, Player primary, Skill skill)
	{
		if (!sameScene(actor, primary) || actor != primary && !AcademyActors.allies(actor, primary) || skill == null
			|| skill.getTargetType() != TargetType.PARTY || cast(actor, skill).isEmpty()) { return OptionalInt.empty(); }
		if (!PhantomSupportEffectAuthority.partyHealInReach(actor, primary, skill)) { return OptionalInt.empty(); }
		final var targets = AcademyTargetModel.recipients(actor, primary, skill);
		if (targets.isEmpty()) { return OptionalInt.empty(); }
		final var estimate = PhantomSupportEffectAuthority.estimatePartyHeal(actor, primary, skill, targets.get());
		return estimate == null ? OptionalInt.empty() : OptionalInt.of(estimate.score());
	}

	static Optional<List<WorldObject>> recipients(Player actor, Creature selected, Skill skill)
	{
		return cast(actor, skill).isPresent() ? AcademyTargetModel.recipients(actor, selected, skill) : Optional.empty();
	}

	static Optional<AcademyTargetModel.AreaRecipients> areaRecipients(Player actor, Creature selected, Skill skill)
	{
		return skill != null && AcademyActors.current(actor) && AcademyTactics.trainingSkill(actor, skill.getId()) == skill
			? AcademyTargetModel.areaRecipients(actor, selected, skill) : Optional.empty();
	}

	static OptionalInt souls(Skill skill, int available)
	{
		if (skill == null || !ordinaryCast(skill)) { return OptionalInt.empty(); }
		final int paid = AcademyStockDebit071.fullSoulCost(skill.getMaxSoulConsumeCount(), available);
		return paid > 0 ? OptionalInt.of(paid) : OptionalInt.empty();
	}

	static Optional<AcademyStockDebit071.Debit> reagent(Player actor, Skill skill)
	{
		final var cost = AcademyStockDebit071.itemCost(skill);
		return cost != null && cast(actor, skill).isPresent() && actor.getInventory().getInventoryItemCount(cost.item(), -1) >= cost.count()
			? Optional.of(cost) : Optional.empty();
	}

	static OptionalInt fixedReuse(Player actor, Skill skill)
	{
		final int delay = AcademyStockDebit071.fixedReuse(skill);
		return delay > 10 && cast(actor, skill).isPresent() && AcademyStockDebit071.defaultClassReuse() ? OptionalInt.of(delay) : OptionalInt.empty();
	}

	static Optional<PhantomSupportEffectAuthority.InstantHeal> heal(Player actor, Player target, Skill skill)
	{
		if (!sameScene(actor, target) || skill == null || !plainHeal(skill) || cast(actor, skill).isEmpty()
			|| actor != target && !AcademyActors.allies(actor, target) || !AcademyTactics.healRecipient(actor, target, skill) || target.isInvul()
			|| target.isInvulAgainst(skill.getId(), skill.getLevel()) || actor.isSkillDisabled(skill)
			|| !skill.checkCondition(actor, target, false, false) || !skill.checkCondition(actor, target, true, false))
		{ return Optional.empty(); }
		final double deficit = Math.max(0, target.getMaxRecoverableHp() - target.getCurrentHp());
		final double base = skill.getEffects(EffectScope.GENERAL).getFirst().getBaseInstantHeal(target.getMaxHp());
		final double offered = Formulas.calcInstantHeal(actor, target, skill, base);
		final double chance = Formulas.healCriticalChance(actor, target, skill);
		if (!Double.isFinite(offered) || !Double.isFinite(chance) || !Double.isFinite(deficit)) { return Optional.empty(); }
		return Optional.of(PhantomSupportEffectAuthority.instantHealRecovery(offered, deficit, chance));
	}

	static <T> Optional<T> admittedCalculator(Creature source, Creature recipient, Skill rank, AcademyConditionalEffects072.CalculatorCallback slot,
		java.util.function.Supplier<T> statQuery)
	{
		return AcademyConditionalEffects072.admittedCalculator(source, recipient, rank, slot, statQuery);
	}

	static OptionalDouble npcTemplateAttributeFactor(Monster npc, Player observer, Skill skill)
	{
		if (skill == null || !sameScene(observer, npc) || !AcademyNpcElement068.annotation(skill)
			|| npc.getTemplate().getSkills().get(skill.getId()) != skill || AcademyNpcElement068.strength(npc.getTemplate(), skill) <= 0)
		{ return OptionalDouble.empty(); }
		final byte element = AcademyNpcElement068.element(skill);
		final boolean weakness = AcademyNpcElement068.holyWeakness(skill);
		if (weakness ? observer.getAttackElement() != element || npc.getDefenseElementValue(element) >= 0
			: npc.getAttackElement() != element || npc.getAttackElementValue(element) <= 0) { return OptionalDouble.empty(); }
		return OptionalDouble.of(weakness ? Formulas.calcAttributeBonus(observer, npc, null)
			: Formulas.calcAttributeBonus(npc, observer, null));
	}

	static Optional<AcademyConditionalEffects072.Projection> instantNumericState(Player source, Player recipient, Skill rank,
		AcademyConditionalEffects072.Callback callback)
	{
		return AcademyConditionalEffects072.evaluate(rank, callback, source, recipient);
	}

	static Optional<Hit> hit(Player actor, Monster target, Skill skill)
	{
		if (!sameScene(actor, target) || !AcademyActors.opponents(actor, target) || skill == null
			|| cast(actor, skill).isEmpty() || !PhantomDirectCombat057.skillReady(actor, target, skill)) { return Optional.empty(); }
		final var rule = damageRule(skill);
		if (rule == null) { return Optional.empty(); }
		final double damage = rule == Rule.PHYSICAL_HIT
			? Formulas.calcTrainingPhysicalDamage(actor, target, skill, false, actor.isChargedShot(ShotType.SOULSHOTS))
			: Formulas.calcTrainingMagicDamage(actor, target, skill, skill.useSpiritShot() && actor.isChargedShot(ShotType.SPIRITSHOTS),
				skill.useSpiritShot() && actor.isChargedShot(ShotType.BLESSED_SPIRITSHOTS), false, 0);
		return Double.isFinite(damage) && damage >= 0 ? Optional.of(new Hit(rule, damage)) : Optional.empty();
	}

	static Optional<PhantomCombatScalarTraining.Trial> compare(PhantomCombatScalarTraining.Fixture fixture, int opening, long modelSeed)
	{
		if (fixture == null || opening <= 0 || fixture.skills().stream().noneMatch(skill -> skill.id() == opening)) { return Optional.empty(); }
		return Optional.of(PhantomCombatScalarTraining.compare(fixture, opening, modelSeed));
	}

	/** Uses the admitted amount after native redirects and pool values at the write boundary. */
	static Optional<DamagePools> damagePools(double hp, double cp, double damage, boolean cpEligible)
	{
		if (!Double.isFinite(hp) || !Double.isFinite(cp) || !Double.isFinite(damage) || hp <= 0 || cp < 0 || damage < 0)
		{ return Optional.empty(); }
		final double hpDamage = cpEligible ? CreatureStatus.afterDamage(damage, cp) : damage;
		final double remainingCp = cpEligible ? CreatureStatus.afterDamage(cp, damage) : cp;
		return Optional.of(new DamagePools(CreatureStatus.afterDamage(hp, hpDamage), remainingCp));
	}

	static boolean supportsBasicReflection() { return BASIC_REFLECTION_AVAILABLE; }

	private static boolean basicReflectionAvailable()
	{
		try { return Creature.basicAttackReflectionAllowedByLevel(false, 0, 1) && Creature.basicAttackReflectedDamage(4, 50, 9) == 2; }
		catch (NoSuchMethodError historicalEngine) { return false; }
	}

	static Optional<BasicReflection> basicReflection(WeaponType weapon, int damage, int attackerPlayerLevel, int targetLevel,
		boolean targetRaid, boolean targetInvulnerable, double reflectPercent, int targetMaximumHp)
	{
		if (!supportsBasicReflection() || weapon == null || damage <= 0 || attackerPlayerLevel < 0 || targetLevel <= 0
			|| !Double.isFinite(reflectPercent) || reflectPercent < 0 || targetMaximumHp <= 0) { return Optional.empty(); }
		final boolean level = Creature.basicAttackReflectionAllowedByLevel(targetRaid, attackerPlayerLevel, targetLevel);
		if (weapon.isRanged()) { return Optional.of(new BasicReflection(level ? ReflectionRoute.RANGED : ReflectionRoute.RANGED_AND_RAID_LEVEL, 0)); }
		if (targetInvulnerable) { return Optional.of(new BasicReflection(ReflectionRoute.INVULNERABLE, 0)); }
		if (!level) { return Optional.of(new BasicReflection(ReflectionRoute.RAID_LEVEL, 0)); }
		return Optional.of(new BasicReflection(ReflectionRoute.MELEE, Creature.basicAttackReflectedDamage(damage, reflectPercent, targetMaximumHp)));
	}

	static String schema() { return "ACADEMY_MECHANISTIC_MODEL/24"; }

	private AcademyMechanisticModel() { }
}
