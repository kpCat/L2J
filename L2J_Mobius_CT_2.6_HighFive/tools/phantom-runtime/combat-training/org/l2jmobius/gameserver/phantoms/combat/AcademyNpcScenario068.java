package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.SeedInfinityWorms;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.TraitType;
import org.l2jmobius.gameserver.model.actor.HotSpringsDisease;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.util.LocationUtil;

/** A stock opponent issues one measured command within the already admitted private scene. */
final class AcademyNpcScenario068
{
	static final int OPENING_DISTANCE = 22;

	private AcademyNpcScenario068() { }

	static final int BLOOD_SPURT = 6379;
	static final int SONIC_STRIKE = 6376;
	static final int EARTH_SHIFT = 6378;
	static final int TORUMBA_ROAR = 6405;
	static final int PAILAKA_POISON = 5706;
	static final int POISON_PARALYSIS = 5707;
	static final int AURA_SHOCK = 6167;
	static final int HOLD = 6677;
	static final int HOLD_CANCEL = 6678;
	static final List<Integer> RESTORED_NPC_STRIKES = List.of(5375, 5977, 6143, 6144, 6494, 6502, 6515, 6559, 6566, 6597, 6598, 6610);
	static final List<Integer> ARMOR_PIERCING_STRIKES = List.of(6693, 6694, 6695);
	static final List<Integer> AREA_CHANNEL_RANKS = List.of(5513, 5514, 5515, 5516);
	static final int HOLY_INSPIRATION = 5021;
	static final int ATTACK_SPEED_SLOW = 5024;
	static final List<Integer> ATTACK_STATUS_RANKS = List.of(HOLY_INSPIRATION, ATTACK_SPEED_SLOW);
	static final int DECAYING_AURA = 5985;
	static final int VAMPIRIC_AURA = 5986;
	static final int EMP_SHOCK = 6263;
	static final int GOLEM_BOOM = 6264;
	static final int SOULLESS = 5896;
	static final int SPIKE_OF_ANCHOR = 5897;
	static final int EARTHWORM_AURA = 6145;
	static final int FORFEITURE_OF_WILL = 6146;
	static final List<Integer> NPC_STAT_PRESSURE_RANKS = List.of(SOULLESS, SPIKE_OF_ANCHOR, EARTHWORM_AURA, FORFEITURE_OF_WILL);
	static final int BLAST_OF_ANCHOR = 5898;
	static final int BURST_OF_PAIN = 5899;
	static final int MIST_OF_OBLIVION = 5901;
	static final int BURST_OF_MISPLACE = 5903;
	static final int RITUAL_OF_ENTOMBMENT = 5908;
	static final List<Integer> UNDYING_AREA_RANKS = List.of(BLAST_OF_ANCHOR, BURST_OF_PAIN, BURST_OF_MISPLACE);
	static final int MONASTERY_MULTI_SHOT = 6709;
	static final int MONASTERY_HASTE = 6710;
	static final int MONASTERY_POWER_UP = 6711;
	static final List<Integer> MONASTERY_RANKS = List.of(MONASTERY_MULTI_SHOT, MONASTERY_HASTE, MONASTERY_POWER_UP);
	static final int DRAGON_VALLEY_VAMPIRIC_ATTACK = 6829;
	static final List<Integer> DRAGON_VALLEY_RAID_RANKS = List.of(6824, 6826, DRAGON_VALLEY_VAMPIRIC_ATTACK,
		6831, 6833, 6836, 6837, 6839, 6840);
	static final int DEADLY_BLEED = 6816;
	static final int DRAINING_BLEED = 6830;
	static final List<Integer> BLEED_OPENERS = List.of(6825, DRAINING_BLEED, 6890);
	static final int NPC_RANGE_DRAIN = 4999;
	static final int NPC_FIELD_ROOT = 6738;
	static final List<Integer> COMBAT_WINDOW_RANKS = List.of(4998, NPC_RANGE_DRAIN, 5719, 5772, 5773, 5937, NPC_FIELD_ROOT);
	static final int NPC_ALIENATION = 6650;
	static final int NPC_PETRIFY = 6827;
	static final List<Integer> ACTION_SEAL_RANKS = List.of(NPC_ALIENATION, NPC_PETRIFY);
	static final int PESTILENCE_PASSIVE = 5911;
	static final int PUTREFACTION_PASSIVE = 5913;

	static boolean restoredSustainAura(Skill skill)
	{
		return skill.getId() == DECAYING_AURA || skill.getId() == VAMPIRIC_AURA;
	}

	static boolean restoredNpcStrike(Skill skill)
	{
		return RESTORED_NPC_STRIKES.contains(skill.getId()) || ARMOR_PIERCING_STRIKES.contains(skill.getId())
			|| AREA_CHANNEL_RANKS.contains(skill.getId()) || skill.getId() == 4998 || skill.getId() == NPC_RANGE_DRAIN;
	}

	private static boolean areaChannel(Skill skill)
	{
		return AREA_CHANNEL_RANKS.contains(skill.getId()) && skill.channelingEffectsOnlyOnTick()
			&& skill.getTargetType() == TargetType.AURA && AcademyScenario066.nativeChannel(skill);
	}

	static boolean restoredControlChain(Skill skill)
	{
		return switch (skill.getId())
		{
			case PAILAKA_POISON, POISON_PARALYSIS, AURA_SHOCK, HOLD, HOLD_CANCEL -> true;
			default -> false;
		};
	}

	static int castDurationSeconds(Skill skill)
	{
		if (BLEED_OPENERS.contains(skill.getId())) { return AcademyScenario066.endObservationSeconds(skill) + 14; }
		if (skill.isHostileCorpseArea()) { return Math.max(12, (skill.getHitTime() + 999) / 1000 + 7); }
		if (skill.getId() == MIST_OF_OBLIVION) { return (skill.getHitTime() + 999) / 1000 + 12; }
		if (areaChannel(skill)) { return 20; }
		if ((skill.getId() == SOULLESS || UNDYING_AREA_RANKS.contains(skill.getId())) && skill.getHitTime() > 12000)
		{ return 30; }
		if (ATTACK_STATUS_RANKS.contains(skill.getId())) { return 16; }
		if (ARMOR_PIERCING_STRIKES.contains(skill.getId())) { return 18; }
		return skill.getId() == PAILAKA_POISON ? AcademyScenario066.endObservationSeconds(skill) : 12;
	}

	static Skill poisonChild(Skill poison)
	{
		if (poison.getId() != PAILAKA_POISON || poison.getLevel() != 1 || castDurationSeconds(poison) == 0) { return null; }
		final var end = poison.getEffects(EffectScope.END);
		final var periodic = poison.getEffects(EffectScope.GENERAL);
		if (end.size() != 1 || !end.getFirst().getName().equals("CallSkill") || periodic.size() != 1
			|| !periodic.getFirst().getName().equals("DamOverTime") || AcademyMechanics.bindings(poison).stream()
				.anyMatch(binding -> binding.execution() != AcademyMechanics.Execution.CAST
					&& !(binding.scope() == EffectScope.END && binding.handler().equals("CallSkill")))) { return null; }
		final var child = SkillData.getInstance().getExactSkill(POISON_PARALYSIS, 1);
		return child != null && child.getTargetType() == TargetType.ONE && child.isDebuff()
			&& child.getEffects(EffectScope.GENERAL).size() == 1 && child.getEffects(EffectScope.GENERAL).getFirst().getName().equals("Paralyze")
			&& AcademyMechanics.safeForPrivateDispatch(child) && end.getFirst().getReferencedSkills().size() == 1
			&& end.getFirst().getReferencedSkills().getFirst().getSkill() == child ? child : null;
	}

	static Skill bleedSuccessor(Skill skill)
	{
		if (skill == null || !skill.isContinuous() || !skill.isDebuff() || skill.getAbnormalType() != AbnormalType.BLEEDING
			|| !skill.hasEffects(EffectScope.END)) { return null; }
		final int level = skill.getLevel();
		final int expected = skill.getId() == DEADLY_BLEED ? (level < 15 ? level + 1 : level) : 1;
		final var end = skill.getEffects(EffectScope.END);
		if (end.size() != 1 || !end.getFirst().getName().equals("CallSkill") || !end.getFirst().requiresNaturalEnd()
			|| end.getFirst().getReferencedSkills().size() != 1) { return null; }
		final var reference = end.getFirst().getReferencedSkills().getFirst();
		if (reference.getSkillId() != DEADLY_BLEED || reference.getSkillLevel() != expected) { return null; }
		final var child = SkillData.getInstance().getExactSkill(DEADLY_BLEED, expected);
		return child != null && child.isDebuff() && child.isContinuous() && child.getTargetType() == TargetType.SELF
			&& child.getAbnormalType() == AbnormalType.BLEEDING && child.getAbnormalLevel() == 10 && child.getAbnormalTime() == 10
			&& child.hasEffects(EffectScope.GENERAL) && child.getEffects(EffectScope.GENERAL).size() == 1
			&& child.getEffects(EffectScope.GENERAL).getFirst().getName().equals("DamOverTime") ? child : null;
	}

	static boolean restoredRaidStatus(Skill rank)
	{
		return switch (rank.getId())
		{
			case SONIC_STRIKE, EARTH_SHIFT, TORUMBA_ROAR -> true;
			default -> false;
		};
	}

	static boolean undyingAura(Skill rank)
	{
		return rank.getId() >= 5915 && rank.getId() <= 5917;
	}

	static boolean undyingDebuff(Skill rank)
	{
		return switch (rank.getId()) { case 5880, 5881, 5887 -> true; default -> false; };
	}

	static boolean undyingPressure(Skill rank)
	{
		return rank.getId() >= 5889 && rank.getId() <= 5891;
	}

	static boolean restoredNpcControl(Skill rank)
	{
		return rank.getId() == 5905 || rank.getId() == 6168 || ATTACK_STATUS_RANKS.contains(rank.getId());
	}

	static boolean supported(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isGMSkill() || skill.isToggle() || skill.isPvPOnly()
			|| skill.isTransformation() || skill.isSuicideAttack() || skill.getId() == POISON_PARALYSIS
			|| (skill.getId() == PAILAKA_POISON ? poisonChild(skill) == null
				: BLEED_OPENERS.contains(skill.getId()) ? bleedSuccessor(skill) == null
					|| AcademyMechanics.bindings(skill).stream().anyMatch(binding -> binding.scope() != EffectScope.END
						&& (!binding.researchable() || binding.execution() != AcademyMechanics.Execution.CAST))
					: !areaChannel(skill) && !mistProcChain(skill) && !AcademyMechanics.safeForPrivateDispatch(skill))) { return false; }
		return switch (skill.getTargetType())
		{
			case SELF -> true;
			case ONE, AREA -> skill.getCastRange() >= OPENING_DISTANCE;
			case PC_BODY -> skill.isHostileCorpseArea() && skill.getCastRange() >= OPENING_DISTANCE;
			case AURA, FRONT_AURA, BEHIND_AURA -> offensive(skill) && skill.getAffectRange() >= OPENING_DISTANCE;
			case FRONT_AREA -> offensive(skill) && skill.getCastRange() >= OPENING_DISTANCE && skill.getAffectRange() >= OPENING_DISTANCE;
			default -> false;
		};
	}

	private static boolean mistProcChain(Skill skill)
	{
		if (skill.getId() != MIST_OF_OBLIVION || skill.getTargetType() != TargetType.AURA) { return false; }
		final var child = SkillData.getInstance().getExactSkill(5902, 1);
		if (child == null || child.getTargetType() != TargetType.SELF || child.getEffects(EffectScope.GENERAL).size() != 1
			|| !child.getEffects(EffectScope.GENERAL).getFirst().getName().equals("TargetCancel")) { return false; }
		final var handlers = Set.of("TriggerSkillByDamageReceived", "TriggerSkillByDamageDealt");
		final var reactive = AcademyMechanics.bindings(skill).stream()
			.filter(binding -> binding.execution() != AcademyMechanics.Execution.CAST).toList();
		return reactive.size() == handlers.size() && reactive.stream().allMatch(binding -> binding.scope() == EffectScope.GENERAL
			&& handlers.contains(binding.handler())) && skill.getEffects(EffectScope.GENERAL).stream()
			.filter(effect -> effect.getReferencedSkills().size() == 1 && effect.getReferencedSkills().getFirst().getSkill() == child)
			.map(effect -> effect.getClass().getSimpleName()).collect(java.util.stream.Collectors.toSet()).equals(handlers);
	}

	static boolean aura(Skill skill)
	{
		return switch (skill.getTargetType())
		{
			case AURA, FRONT_AURA, BEHIND_AURA -> true;
			default -> false;
		};
	}

	static boolean supportsRaidRecovery(Skill skill)
	{
		return supported(skill) && skill.isDamage() && (aura(skill) || skill.getTargetType() == TargetType.AREA
			|| skill.getTargetType() == TargetType.FRONT_AREA);
	}

	static boolean supportsBareSlot(Skill skill)
	{
		return AcademyMechanics.bareAbnormalSlot(skill) && !skill.isPvPOnly() && AcademyScenario066.admittedSlotTarget(skill);
	}

	static boolean supportsHitProc(Skill skill, int level)
	{
		if (skill == null || !skill.isPassive() || skill.isGMSkill() || !skill.hasEffects(EffectScope.PASSIVE)) { return false; }
		final var effects = skill.getEffects(EffectScope.PASSIVE);
		if (effects.size() != 1) { return false; }
		final var effect = effects.getFirst();
		final var trigger = effect.getNpcHitTrigger();
		if (trigger == null || trigger.rate() <= 0 || level < trigger.firstLevel() || level > trigger.lastLevel()) { return false; }
		final var reference = effect.getReferencedSkills().getFirst();
		final var child = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(reference.getSkillId(), reference.getSkillLevel());
		return child != null && child.getTargetType() == TargetType.ONE && !child.isGMSkill() && !child.isPvPOnly()
			&& AcademyMechanics.safeForPrivateDispatch(child);
	}

	static boolean supportsReceivedCounter(Skill skill)
	{
		if (skill == null || !skill.isPassive() || skill.isGMSkill() || !skill.hasEffects(EffectScope.PASSIVE)) { return false; }
		final var effects = skill.getEffects(EffectScope.PASSIVE);
		if (effects.size() != 1) { return false; }
		final var effect = effects.getFirst();
		final var trigger = effect.getDamageReceivedTrigger();
		if (trigger == null || trigger.targetType() != TargetType.ONE || trigger.rate() <= 0
			|| effect.getReferencedSkills().size() != 1) { return false; }
		final var reference = effect.getReferencedSkills().getFirst();
		final var child = SkillData.getInstance().getExactSkill(reference.getSkillId(), reference.getSkillLevel());
		return child != null && child.getTargetType() == TargetType.ONE && child.hasNegativeEffect()
			&& !child.isPvPOnly() && AcademyMechanics.safeForPrivateDispatch(child);
	}

	static boolean supportsReflect(Skill skill)
	{
		return supportsReactiveStat(skill, Stat.REFLECT_DAMAGE_PERCENT);
	}

	static boolean supportsAbsorb(Skill skill)
	{
		return supportsReactiveStat(skill, Stat.ABSORB_DAMAGE_PERCENT) || supportsReactiveStat(skill, Stat.ABSORB_MANA_DAMAGE_PERCENT);
	}

	private static boolean supportsReactiveStat(Skill skill, Stat stat)
	{
		if (skill == null || skill.isGMSkill() || skill.isPvPOnly() || skill.isToggle() || skill.isTransformation()
			|| skill.isSuicideAttack()) { return false; }
		if (!skill.isPassive() && (!skill.isActive() || offensive(skill) || !AcademyMechanics.safeForPrivateDispatch(skill)
			|| switch (skill.getTargetType()) { case SELF, ONE, CLAN -> false; default -> true; })) { return false; }
		final var scope = skill.isPassive() ? EffectScope.PASSIVE : EffectScope.GENERAL;
		return skill.hasEffects(scope) && skill.getEffects(scope).stream().filter(effect -> effect.getFuncTemplates() != null
			&& effect.getFuncTemplates().stream().anyMatch(func -> func.getStat() == stat)).count() == 1;
	}

	private static boolean offensive(Skill skill)
	{
		return skill.isDamage() || skill.isDebuff() || skill.hasNegativeEffect();
	}

	static boolean self(Skill skill)
	{
		return skill.getTargetType() == TargetType.SELF || skill.getId() != HOLD_CANCEL && !offensive(skill);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge, BooleanSupplier cancelled)
		throws Exception
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC cast cancelled"); }
		final var cast = recipe.setup().npcCast();
		final var source = scene.monsters().get(cast.source());
		final var spec = recipe.setup().npcs().get(cast.source());
		if (AcademyQuietField068.exercise(recipe.setup()))
		{ return AcademyQuietField068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (AcademyMorale068.designated(rank, source))
		{ return AcademyMorale068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (cast.fieldSupport()) { return AcademyFieldSupport068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (AcademyMushroom068.designated(recipe, rank, source))
		{ return AcademyMushroom068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (cast.raidRecovery() && (!supportsRaidRecovery(rank) || !scene.monsters().getFirst().isRaid()))
		{ throw new AcademyActors.Unsupported("EXACT_RAID_RECOVERY_SOURCE"); }
		if (AcademyRaidReinforcement068.periodic(recipe, rank, source))
		{ return AcademyRaidReinforcement068.measurePeriodic(scene, recipe, source, rank, knowledge, cancelled); }
		if (AcademyRaidReinforcement068.attackSpeedPhase(recipe, rank, source))
		{ return AcademyRaidReinforcement068.measureAttackSpeed(scene, recipe, source, rank, knowledge, cancelled); }
		if (AcademyRaidReinforcement068.designated(recipe, rank, source))
		{ return AcademyRaidReinforcement068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (AcademySummonThreat068.designated(recipe, rank))
		{ return AcademySummonThreat068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (rank != null && rank == org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy.skill())
		{ return AcademyNpcCorpse068.measure(scene, recipe, source, rank, knowledge, cancelled); }
		if (cast.reinforcementDefense()) { throw new AcademyActors.Unsupported("EXACT_RAID_REINFORCEMENT_DEFENSE_SOURCE"); }
		final boolean disease = rank != null && cast.recipient() >= 0 && cast.reflectWeapon() == null && !cast.absorbProbe()
			&& HotSpringsDisease.diseases(source.getId()).contains(rank.getId());
		final boolean seedWorm = cast.recipient() >= 0 && cast.reflectWeapon() == null && !cast.absorbProbe()
			&& AcademySeedInfinity068.template(recipe.setup().encounter()) > 0
			&& SeedInfinityWorms.available(scene.left().get(cast.recipient()), source, rank);
		if (rank == null || rank.getId() != cast.id() || rank.getLevel() != cast.rank() || source.getId() != spec.id()
			|| source.getLevel() != spec.level() || !disease && !seedWorm
				&& (source.getTemplate().getSkills().get(cast.id()) != rank || source.getKnownSkill(cast.id()) != rank))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_RANK_SOURCE"); }
		if (org.l2jmobius.gameserver.model.actor.instance.NaiaSelfDestruct.rank(rank))
		{ return AcademyNaiaSelfDestruct068.measure(scene, recipe, source, rank, cancelled); }
		if (cast.reflectWeapon() != null)
		{
			if (!supportsReflect(rank)) { throw new AcademyActors.Unsupported("EXACT_NPC_REFLECT_RANK"); }
			return measureReflect(scene, recipe, source, rank, cancelled);
		}
		if (cast.absorbProbe())
		{
			if (!supportsAbsorb(rank) || rank.isPassive() != (cast.recipient() >= 0))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_ABSORB_RANK"); }
			return measureAbsorb(scene, recipe, source, scene.left().get(cast.recipient() < 0 ? 0 : cast.recipient()), rank, cancelled);
		}
		final boolean receivedCounter = supportsReceivedCounter(rank);
		if (supportsHitProc(rank, source.getLevel()) || receivedCounter)
		{
			if (cast.recipient() < 0) { throw new AcademyActors.Unsupported("EXACT_NPC_PROC_TARGET"); }
			return measureHitProc(scene, recipe, source, scene.left().get(cast.recipient()), rank, receivedCounter, cancelled);
		}
		if (AcademyNpcPassive068.supported(rank))
		{
			if (cast.recipient() < 0) { throw new AcademyActors.Unsupported("EXACT_NPC_PASSIVE_OBSERVER"); }
			return AcademyNpcPassive068.measure(scene, recipe, source, scene.left().get(cast.recipient()), rank, cancelled);
		}
		if (AcademyNpcElement068.annotation(rank))
		{
			if (cast.recipient() < 0) { throw new AcademyActors.Unsupported("EXACT_NPC_ELEMENT_OBSERVER"); }
			return AcademyNpcElement068.measure(scene, recipe, source, scene.left().get(cast.recipient()), rank, cancelled);
		}
		final boolean bareSlot = supportsBareSlot(rank);
		final Monster ally = cast.allyRecipient() < 0 ? null : scene.monsters().get(cast.allyRecipient());
		if (!(supported(rank) || bareSlot) || ally == null && self(rank) != (cast.recipient() < 0))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CAST_RANK_OR_TARGET"); }

		final boolean corpseArea = rank.isHostileCorpseArea();
		if (corpseArea && cast.recipient() <= 0) { throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_SLOT"); }
		final Player corpse = corpseArea ? scene.left().get(cast.recipient()) : null;
		final Player observer = scene.left().get(corpseArea || cast.recipient() < 0 ? 0 : cast.recipient());
		final Creature target = ally != null ? ally : corpseArea ? corpse : cast.recipient() < 0 ? source : observer;
		final Creature impactTarget = corpseArea ? observer : target;
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final Skill precursor = seedWorm ? SeedInfinityWorms.precursor(source.getTemplate(), rank.getId()) : null;
		final var wormState = cast.wormState();
		int primingCasts = 0;
		int observedWormLevel = -1;
		double observedWormHp = 0;
		if (precursor != null)
		{
			source.disableCoreAI(true);
			if (wormState != null)
			{
				primingCasts = prepareWormState(scene, observer, rank, wormState, deadline, cancelled);
			}
			prepareSeedWorm(scene, source, observer, precursor, deadline, cancelled);
			if (wormState != null)
			{
				observedWormLevel = SeedInfinityWorms.activeLevel(observer, rank.getId());
				final double hp = observer.getCurrentHp();
				final double maxHp = observer.getMaxHp();
				observedWormHp = hp / maxHp;
				if (observedWormLevel != wormState.abnormalLevel())
				{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SLOT_CHANGED"); }
				final int selected = SeedInfinityWorms.selectRank(rank.getId(), observedWormLevel, hp, maxHp);
				if (selected == 0) { throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SELECTION_NO_CAST"); }
				if (SkillData.getInstance().getExactSkill(rank.getId(), selected) != rank)
				{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SELECTION_RANK:" + selected); }
			}
			source.addSkill(rank);
		}
		final boolean aura = aura(rank);
		final int reach = aura ? rank.getAffectRange() : Math.max(0, rank.getCastRange()) + source.getTemplate().getCollisionRadius() + target.getTemplate().getCollisionRadius();
		if (!scene.contains(source) || !scene.contains(observer) || observer.isAlikeDead() || source.isAlikeDead()
			|| source.isCastingNow() || source.isCastingSimultaneouslyNow() || !source.checkDoCastConditions(rank)
			|| !source.isInsideRadius3D(target, reach)
			|| !corpseArea && !rank.checkCondition(source, aura ? source : target, false, false)
			|| !GeoEngine.getInstance().canSeeTarget(source, target))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CAST_CONDITION"); }
		if (corpseArea)
		{
			source.disableCoreAI(true);
			source.setTarget(corpse);
			if (!scene.contains(corpse) || corpse.isAlikeDead() || rank.getFirstOfTargetList(source) != null)
			{ throw new AcademyActors.Unsupported("EXACT_NPC_LIVING_CORPSE_ANCHOR"); }
			PlayerNativeWork.run(source, List.of(observer, corpse), "ACADEMY_NPC_CORPSE_PREPARATION", () -> corpse.doDie(source));
			if (!corpse.isDead() || !rank.checkCondition(source, corpse, false, false))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_NOT_ADMITTED"); }
		}
		if (ally != null)
		{
			if (rank.getTargetType() != TargetType.ONE || !rank.hasEffectType(EffectType.HEAL) || ally == source
				|| !scene.contains(ally) || ally.isAlikeDead() || !ally.isInMyClan(source))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_HEAL_RELATION"); }
			source.disableCoreAI(true);
			PlayerNativeWork.run(source, List.of(ally), "ACADEMY_NPC_HEAL_WOUND", () ->
			{
				ally.setCurrentHp(ally.getMaxRecoverableHp());
				if (org.l2jmobius.gameserver.ai.AttackableAI.canHealClanMember(source, ally, rank))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_HEAL_FULL_HP"); }
				ally.setCurrentHp(ally.getMaxRecoverableHp() * .5);
			});
			if (!org.l2jmobius.gameserver.ai.AttackableAI.canHealClanMember(source, ally, rank))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_HEAL_WOUNDED_ALLY"); }
		}
		if (disease) { prepareDisease(source, observer, rank, deadline, cancelled); }
		final var poisonChild = poisonChild(rank);
		if (poisonChild != null && (source.getKnownSkill(poisonChild.getId()) != poisonChild
			|| recipe.durationSeconds() < castDurationSeconds(rank)))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_POISON_CHAIN"); }
		final Skill bleedChild = BLEED_OPENERS.contains(rank.getId()) ? bleedSuccessor(rank) : null;
		final Skill deeperBleed = bleedSuccessor(bleedChild);
		if (bleedChild != null && (deeperBleed == null || recipe.durationSeconds() < castDurationSeconds(rank)))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_BLEED_CHAIN"); }
		final boolean channel = areaChannel(rank);
		final boolean attackStatus = ATTACK_STATUS_RANKS.contains(rank.getId());
		final boolean mist = rank.getId() == MIST_OF_OBLIVION;
		final Skill special = mist ? SkillData.getInstance().getExactSkill(42, 1) : null; // Sweeper exercises the static-skill gate.
		final boolean couldUseSpecial = special != null && special.isStatic() && observer.checkDoCastConditions(special);
		if (restoredControlChain(rank) || channel || attackStatus || mist || bleedChild != null) { source.disableCoreAI(true); }
		final double originalAttackSpeed = rank.getId() == ATTACK_SPEED_SLOW ? observer.getPAtkSpd() : 0;
		if (rank.getId() == HOLD_CANCEL) { prepareHold(source, observer, deadline, cancelled); }

		if (rank.getTargetType() == TargetType.FRONT_AURA || rank.getTargetType() == TargetType.BEHIND_AURA)
		{
			final int heading = LocationUtil.calculateHeadingFrom(source, target);
			source.setHeading(rank.getTargetType() == TargetType.BEHIND_AURA ? (heading + 32768) & 0xffff : heading);
		}
		source.setTarget(target);
		final var recipients = rank.getTargetList(source, false, target);
		final boolean selected = corpseArea ? recipients.contains(observer) && !recipients.contains(corpse) && rank.getFirstOfTargetList(source) == corpse
			: aura ? recipients.contains(target) : !recipients.isEmpty() && recipients.getFirst() == target && rank.getFirstOfTargetList(source) == target;
		if (!selected
			|| recipients.stream().anyMatch(entity -> !(entity instanceof Creature creature) || !scene.contains(creature)))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CAST_RECIPIENTS"); }
		if (rank.getId() == BURST_OF_PAIN || rank.getId() == DRAGON_VALLEY_VAMPIRIC_ATTACK || rank.getId() == DRAINING_BLEED
			|| rank.getId() == NPC_RANGE_DRAIN)
		{
			source.setCurrentHp(source.getMaxRecoverableHp() * .65);
			scene.left().forEach(player -> player.setCurrentCp(0));
		}
		final var weapons = new java.util.LinkedHashMap<Player, Item>();
		if (rank.getId() == BURST_OF_MISPLACE)
		{
			for (var entity : recipients)
			{
				if (entity instanceof Player player && player.getActiveWeaponInstance() != null)
				{ weapons.put(player, player.getActiveWeaponInstance()); }
			}
		}
		final String key = AcademyTactics.opponentComponentKey(observer, source, impactTarget, rank);
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_CAST_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(scene.monsters());
		recipients.forEach(entity -> roster.add(entity.asCreature()));
		final var roles = new TreeMap<Integer, AcademyCampaign.Recipient>();
		for (var entity : recipients)
		{
			if (entity != source && entity != observer && entity != target)
			{ roles.put(entity.getObjectId(), entity.isPlayable() ? AcademyCampaign.Recipient.SECONDARY_ENEMY : AcademyCampaign.Recipient.SECONDARY_ALLY); }
		}
		if (seedWorm)
		{
			// The native dispatch samples the cap again. Any admitted party member can be in the actual cast.
			for (var member : scene.left())
			{
				if (member != observer) { roles.put(member.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ENEMY); }
			}
		}
		final var metrics = identity(source, observer, impactTarget);
		if (ally != null)
		{
			metrics.put("nativeNpcHealFullHpRejected", 1d);
			metrics.put("nativeNpcHealTargetMaxHp", (double) ally.getMaxHp());
		}
		if (precursor != null)
		{
			metrics.put("nativeSeedWormPrecursor", (double) precursor.getId());
			metrics.put("nativeSeedWormRecipients", (double) recipients.stream().filter(WorldObject::isPlayer).count());
			if (wormState != null)
			{
				metrics.put("nativeSeedWormPriorLevel", (double) observedWormLevel);
				metrics.put("nativeSeedWormHpFraction", observedWormHp);
				metrics.put("nativeSeedWormResolvedRank", (double) rank.getLevel());
				metrics.put("nativeSeedWormPrimingCasts", (double) primingCasts);
			}
		}
		final int holdImmunity = corpseArea ? observer.getStat().getTraitsInvul()[TraitType.HOLD.ordinal()] : 0;
		if (rank.getCasterFanAngle() > 0)
		{ metrics.put("nativeNpcFanTargets", (double) recipients.stream().filter(WorldObject::isPlayer).count()); }
		if (restoredNpcStrike(rank))
		{
			metrics.put("nativeNpcStrikeDistance", source.calculateDistance3D(observer));
			metrics.put("nativeNpcStrikeElementPower", (double) rank.getElementPower());
		}
		final boolean shackle = rank.getId() == 5889 || rank.getId() == 5890;
		if (rank.getId() == 5916)
		{
			metrics.put("nativeUndyingMagicCriticalBefore", (double) source.getMCriticalHit(null, null));
			metrics.put("nativeUndyingMagicCriticalBasisBefore", source.calcStat(Stat.MCRITICAL_RATE, 1, null, null));
		}
		AcademyMagicResistance068.observe(metrics, source, target, rank);
		if (rank.isDamage() && rank.hasEffects(EffectScope.GENERAL)
			&& rank.getEffects(EffectScope.GENERAL).stream().anyMatch(effect -> effect.getEffectType() == EffectType.PHYSICAL_ATTACK))
		{
			final double physicalPower = source.calcStat(Stat.PHYSICAL_SKILL_POWER, 1, null, null);
			if (physicalPower != 1) { metrics.put("nativeNpcPhysicalSkillPower", physicalPower); }
		}
		if (disease) { metrics.put("nativeNpcDiseasePriorRank", (double) diseaseRank(observer, rank.getId())); }
		final var baseline = target == observer ? AcademyTactics.npcBurst(observer, source, rank) : null;
		if (baseline != null) { metrics.put(AcademyTactics.NPC_BURST_STOCK + baseline.domain(), baseline.stock()); }
		if (baseline != null && AcademyTactics.announcedNpcBurst(observer, source, knowledge, false) != null)
		{ throw new AcademyActors.Unsupported("EXACT_NPC_BURST_ALREADY_CASTING"); }
		final List<AcademyEffectTrace.Atom> atoms;
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, impactTarget, rank, Set.copyOf(roster),
			AcademyActions::arenaPath, corpse))
		{
			final var participants = new ArrayList<WorldObject>(recipients);
			if (!participants.contains(observer)) { participants.add(observer); }
			if (corpseArea) { participants.add(corpse); }
			PlayerNativeWork.run(source, participants, "ACADEMY_NPC_CAST", () ->
			{
				if (disease)
				{
					if (!HotSpringsDisease.infect(source, target, rank)) { throw new AcademyActors.Unsupported("EXACT_NPC_DISEASE_RANK"); }
				}
				else { source.doCast(rank); }
				final var projection = baseline == null ? null : AcademyTactics.announcedNpcBurst(observer, source, knowledge, true);
				if (projection != null)
				{
					final var estimate = projection.estimate();
					if (estimate != null)
					{ metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
					else { metrics.put("nativeNpcStockBurstAmount", projection.amount()); }
					final String dangerMetric = estimate == null ? "nativeNpcStockSupportDangerMs" : "nativeNpcBurstSupportDangerMs";
					PhantomTacticalDecision.supportDangerMillis(observer, List.of(source.getObjectId()),
						System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(15), knowledge)
						.ifPresent(danger -> metrics.put(dangerMetric, (double) danger));
				}
			});
			if (channel)
			{
				if (!source.isRaid() || scene.left().size() < AcademyScenarioSpec.MIN_RAID_PARTY || !source.isChanneling())
				{ throw new AcademyActors.Unsupported("EXACT_NPC_AREA_CHANNEL_START"); }
				measureAreaChannel(source, observer, scene.left().getLast(), rank, trace, metrics, deadline, cancelled);
			}
			while ((!trace.primaryCastFinished() || trace.impact().settlement() == null) && System.nanoTime() < deadline
				&& (source.isCastingNow() || source.isCastingSimultaneouslyNow()))
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC cast cancelled"); }
				Thread.sleep(20);
			}
			final var impact = trace.impact().settlement();
			if (impact == null || !trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_NPC_CAST_WITHOUT_SETTLEMENT"); }
			if (corpseArea)
			{
				metrics.put("nativeNpcCorpseAnchor", (double) corpse.getObjectId());
				metrics.put("nativeNpcCorpseRemainsDead", corpse.isDead() ? 1d : 0d);
				metrics.put("nativeNpcCorpseRootedObserver", observer.isRooted() && !observer.isAlikeDead() ? 1d : 0d);
				metrics.put("nativeNpcCorpseHoldImmunity", (double) (observer.getStat().getTraitsInvul()[TraitType.HOLD.ordinal()] - holdImmunity));
			}
			if (mist)
			{
				measureMist(source, observer, rank, special, couldUseSpecial, trace, metrics, deadline, cancelled);
			}
			if (ACTION_SEAL_RANKS.contains(rank.getId()))
			{
				measureActionSeal(scene.left(), source, observer, rank, metrics, deadline, cancelled);
			}
			if (rank.getId() == BLOOD_SPURT || rank.getId() == SONIC_STRIKE || seedWorm)
			{
				final List<? extends WorldObject> periodicRecipients = seedWorm ? scene.left() : recipients;
				while (System.nanoTime() < deadline && pendingPeriodicDamage(periodicRecipients, rank, trace, seedWorm))
				{
					if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC periodic damage cancelled"); }
					Thread.sleep(20);
				}
			}
			if (poisonChild != null && trace.endPending())
			{
				while (System.nanoTime() < deadline && !observer.isAlikeDead() && trace.endPending())
				{
					if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC poison expiry cancelled"); }
					Thread.sleep(20);
				}
				final var paralysis = observer.getEffectList().getBuffInfoBySkillId(poisonChild.getId());
				if (paralysis != null && paralysis.getSkill() == poisonChild && paralysis.getEffector() == source
					&& observer.isParalyzed() && observer.isMovementDisabled() && observer.isAttackDisabled())
				{ metrics.put("nativeNpcPoisonParalysis", 1d); }
			}
			if (bleedChild != null && trace.endPending())
			{
				final String childTick = "HP_CHILD_" + deeperBleed.getId() + "_" + deeperBleed.getLevel() + "_0";
				while (System.nanoTime() < deadline && !observer.isAlikeDead()
					&& trace.atoms().stream().noneMatch(atom -> atom.targetId() == observer.getObjectId()
						&& atom.handler().equals("CallSkill") && atom.operation().equals(childTick) && atom.after() < atom.before()))
				{
					if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC bleed expiry cancelled"); }
					Thread.sleep(20);
				}
			}
			if (rank.getId() == ATTACK_SPEED_SLOW)
			{
				final var slow = observer.getEffectList().getBuffInfoBySkillId(rank.getId());
				if (slow != null && slow.getEffector() == source && slow.getSkill() == rank)
				{
					while (observer.getEffectList().getBuffInfoBySkillId(rank.getId()) == slow && System.nanoTime() < deadline)
					{
						if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC attack speed status cancelled"); }
						Thread.sleep(25);
					}
					if (observer.getEffectList().getBuffInfoBySkillId(rank.getId()) == null && Math.abs(observer.getPAtkSpd() - originalAttackSpeed) < 1e-6)
					{ metrics.put("nativeNpcAttackSpeedRestored", 1d); }
				}
			}
			if (rank.getId() == BURST_OF_MISPLACE)
			{
				final var disarmed = weapons.keySet().stream()
					.filter(player -> player.isDisarmed() && player.getActiveWeaponInstance() == null).toList();
				while (disarmed.stream().anyMatch(Player::isDisarmed) && System.nanoTime() < deadline)
				{
					if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC disarm cancelled"); }
					Thread.sleep(20);
				}
				metrics.put("nativeNpcDisarmed", (double) disarmed.size());
				metrics.put("nativeNpcReequipped", (double) disarmed.stream()
					.filter(player -> !player.isDisarmed() && player.getActiveWeaponInstance() == weapons.get(player)).count());
			}
			atoms = trace.atoms();
			if (atoms.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_CAST_WITHOUT_NATIVE_WRITE"); }
			if (seedWorm)
			{
				metrics.put("nativeSeedWormApplied", (double) scene.left().stream().filter(member ->
					AcademyScenario066.statusActive(member.getEffectList().getBuffInfoBySkillId(rank.getId()), source, rank.getId(), rank.getLevel())).count());
			}
			if (channel)
			{
				metrics.put("nativeNpcChannelUntimedHits", (double) (atoms.stream().filter(AcademyNpcScenario068::channelHit).count()
					- trace.completedChannelAtoms().stream().filter(AcademyNpcScenario068::channelHit).count()));
			}
			if (disease) { metrics.put("nativeNpcDiseaseInstalledRank", (double) diseaseRank(observer, rank.getId())); }
			if (bareSlot && atoms.stream().noneMatch(AcademyScenario066::slotObservation))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_SLOT_OUTCOME_NOT_OBSERVED"); }
			if (aura && atoms.stream().noneMatch(atom -> atom.targetId() == observer.getObjectId()))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_AURA_WITHOUT_RECIPIENT"); }
			metrics.put("nativeNpcHpDamage", channel ? atoms.stream().filter(AcademyNpcScenario068::channelHit)
				.mapToDouble(atom -> atom.before() - atom.after()).sum() : impact.hp());
			metrics.put("nativeNpcCpDamage", impact.cp());
			if (restoredNpcStrike(rank))
			{
				metrics.put("nativeNpcStrikeRecipients", (double) atoms.stream().filter(atom -> atom.sourceId() == source.getObjectId()
					&& (atom.operation().equals("HP") || atom.operation().equals("CP")) && atom.before() > atom.after())
					.map(AcademyEffectTrace.Atom::targetId).distinct().count());
			}
			if (rank.getId() == 5905)
			{
				metrics.put("nativeNpcDualMuteRecipients", (double) scene.left().stream()
					.filter(member -> member.isMuted() && member.isPhysicalMuted() && !member.isAttackDisabled()).count());
			}
			if ((rank.getId() == 6168 || rank.getId() == AURA_SHOCK)
				&& observer.isStunned() && observer.isAllSkillsDisabled() && observer.isAttackDisabled())
			{
				metrics.put("nativeNpcShockDisabledActions", 1d);
			}
			if ((rank.getId() == HOLD || rank.getId() == NPC_FIELD_ROOT) && observer.isRooted()
				&& observer.isMovementDisabled() && !observer.isAttackDisabled())
			{ metrics.put("nativeNpcHeldMovementOnly", 1d); }
			if (rank.getId() == HOLD_CANCEL && !observer.isRooted() && !observer.isMovementDisabled()
				&& atoms.stream().anyMatch(atom -> atom.handler().equals("DispelBySlot") && atom.operation().equals("REMOVED_EXACT_6677_1")))
			{ metrics.put("nativeNpcHoldMovementRestored", 1d); }
			if (shackle)
			{
				final var locked = scene.left().stream().filter(member -> member.getLockedTarget() == source && member.getTarget() == source).toList();
				metrics.put("nativeNpcForcedTargets", (double) locked.size());
				metrics.put("nativeNpcControlRecipients", (double) locked.stream().filter(member -> rank.getId() == 5889
					? member.isMovementDisabled() && member.isAllSkillsDisabled() : member.isRooted() && !member.isAllSkillsDisabled()).count());
				if (locked.contains(observer))
				{
					scene.monsters().stream().filter(alternate -> alternate != source && !alternate.isAlikeDead()).findFirst().ifPresent(alternate ->
					{
						observer.setTarget(alternate);
						if (observer.getTarget() == source) { metrics.put("nativeNpcRetargetRefused", 1d); }
					});
				}
			}
			roles.keySet().retainAll(atoms.stream().map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet()));
		}
		final var actions = new ArrayList<AcademyCampaign.Action>();
		if (undyingAura(rank))
		{
			if (rank.getId() == 5916)
			{
				metrics.put("nativeUndyingMagicCriticalAfter", (double) source.getMCriticalHit(null, null));
				metrics.put("nativeUndyingMagicCriticalBasisAfter", source.calcStat(Stat.MCRITICAL_RATE, 1, null, null));
			}
			if (rank.getId() == 5917)
			{
				scene.left().stream().flatMap(member -> member.getSkills().values().stream())
					.filter(skill -> skill.isActive() && skill.isMagic() && skill.hasNegativeEffect()).findFirst().ifPresent(spell ->
					{
						metrics.put("nativeUndyingMagicEvasion", Formulas.magicSkillEvasionChance(source, spell));
						metrics.put("nativeUndyingFriendlyMagicEvasion", Formulas.magicSkillEvasionChance(source, rank));
					});
			}
		}
		if (rank.getId() == 5905)
		{
			final int attacks = AcademyRaidReinforcement068.respond(scene.left(), scene.monsters(), actions, Set.of(), start, deadline,
				knowledge, cancelled, member ->
				{
					final var silence = member.getEffectList().getBuffInfoBySkillId(rank.getId());
					return silence != null && silence.getEffector() == source && member.isMuted() && member.isPhysicalMuted();
				});
			metrics.put("nativeNpcAttacksWhileMuted", (double) attacks);
		}
		else if (undyingAura(rank) || undyingDebuff(rank) || undyingPressure(rank) || restoredNpcControl(rank) && !attackStatus)
		{
			AcademyRaidReinforcement068.respond(scene.left(), scene.monsters(), actions, Set.of(), start, deadline, knowledge, cancelled);
		}
		if (shackle)
		{
			metrics.put("nativeNpcStaleTargetLocks", (double) scene.left().stream().filter(member -> member.getLockedTarget() == source).count());
		}
		if (cast.raidRecovery())
		{
			final var wounded = atoms.stream().filter(atom -> atom.sourceId() == source.getObjectId() && atom.operation().equals("HP")
				&& atom.before() > atom.after()).map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet());
			wounded.retainAll(scene.left().stream().map(Player::getObjectId).toList());
			metrics.put("nativeRaidBurstWounded", (double) wounded.size());
			metrics.put("nativeRaidBurstSurvivingWounded", (double) scene.left().stream()
				.filter(member -> !member.isAlikeDead() && wounded.contains(member.getObjectId())).count());
			AcademyRaidReinforcement068.respond(scene.left(), scene.monsters(), actions, Set.of(), start, deadline, knowledge, cancelled);
			metrics.put("nativeRaidBurstRecoveredRecipients", (double) actions.stream().filter(action -> action.mechanic().equals("HEAL")
				&& action.effective() > 0 && wounded.contains(action.targetId())).map(AcademyCampaign.Action::targetId).distinct().count());
		}
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, roles);
	}

	private static int prepareWormState(AcademyActors scene, Player observer, Skill rank, AcademyScenarioSpec.WormState state,
		long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final int family = rank.getId();
		final int requiredLevel = state.abnormalLevel();
		int casts = 0;
		if (requiredLevel > 0 && SeedInfinityWorms.activeLevel(observer, family) < requiredLevel)
		{
			final int primer = SeedInfinityWorms.primer(family);
			final var first = SkillData.getInstance().getExactSkill(primer, 3);
			final var provider = scene.monsters().stream().filter(monster -> scene.contains(monster)
				&& SeedInfinityWorms.available(observer, monster, first)).findFirst().orElse(null);
			if (provider == null) { throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SLOT_SOURCE"); }
			provider.disableCoreAI(true);
			final var precursor = SeedInfinityWorms.precursor(provider.getTemplate(), primer);
			while (casts < 8 && System.nanoTime() < deadline && SeedInfinityWorms.activeLevel(observer, family) < requiredLevel)
			{
				prepareSeedWorm(scene, provider, observer, precursor, deadline, cancelled);
				final int prior = SeedInfinityWorms.activeLevel(observer, family);
				if (prior >= requiredLevel) { break; }
				final int selected = SeedInfinityWorms.selectRank(primer, prior, observer.getCurrentHp(), observer.getMaxHp());
				final var step = SkillData.getInstance().getExactSkill(primer, selected);
				if (!SeedInfinityWorms.available(observer, provider, step) || step.getAbnormalLevel() > requiredLevel)
				{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SLOT_STEP"); }
				provider.addSkill(step);
				prepareSeedWorm(scene, provider, observer, step, deadline, cancelled);
				casts++;
			}
		}
		if (SeedInfinityWorms.activeLevel(observer, family) != requiredLevel)
		{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SLOT_NOT_APPLIED"); }
		if (state.hpPermille() > 0)
		{
			PlayerNativeWork.run(observer, "ACADEMY_SEED_WORM_STARTING_HP",
				() -> observer.setCurrentHp(observer.getMaxHp() * state.hpPermille() / 1000.0));
		}
		return casts;
	}

	private static void prepareSeedWorm(AcademyActors scene, Monster source, Player observer, Skill precursor,
		long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		while (System.nanoTime() < deadline && (source.isCastingNow() || source.isCastingSimultaneouslyNow()
			|| source.isSkillDisabled(precursor))) { pause(cancelled); }
		if (System.nanoTime() >= deadline) { throw new AcademyActors.Unsupported("EXACT_SEED_WORM_SETUP_DEADLINE"); }
		if (!supported(precursor) || source.getKnownSkill(precursor.getId()) != precursor || !scene.contains(source)
			|| !scene.contains(observer) || observer.isAlikeDead() || !source.checkDoCastConditions(precursor))
		{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_PRECURSOR"); }
		source.setTarget(observer);
		final var targets = precursor.getTargetList(source, false, observer);
		if (!targets.contains(observer) || targets.stream().anyMatch(obj -> !(obj instanceof Creature c) || !scene.contains(c)))
		{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_PRECURSOR_TARGET"); }
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(scene.monsters());
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, observer, precursor,
			Set.copyOf(roster), AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(source, targets, "ACADEMY_SEED_WORM_PRECURSOR", () -> source.doCast(precursor));
			while ((!trace.primaryCastFinished() || source.isCastingNow() || source.isCastingSimultaneouslyNow())
				&& System.nanoTime() < deadline) { pause(cancelled); }
			if (!trace.primaryCastFinished() || trace.impact().settlement() == null)
			{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_PRECURSOR_SETTLEMENT:" + precursor.getId() + ":" + precursor.getLevel()); }
			if (observer.isAlikeDead())
			{ throw new AcademyActors.Unsupported("EXACT_SEED_WORM_PRECURSOR_LETHAL:" + precursor.getId() + ":" + precursor.getLevel()); }
		}
	}

	private static boolean pendingPeriodicDamage(List<? extends WorldObject> recipients, Skill rank, AcademyEffectTrace trace,
		boolean measureEach)
	{
		final var ticked = trace.atoms().stream().filter(atom -> atom.handler().equals("DamOverTime") && atom.phase().equals("TICK"))
			.map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet());
		return (measureEach || ticked.isEmpty()) && recipients.stream().map(WorldObject::asCreature).anyMatch(recipient ->
			!recipient.isAlikeDead() && !ticked.contains(recipient.getObjectId()) && recipient.getEffectList().getBuffInfoBySkillId(rank.getId()) != null);
	}

	private static void measureActionSeal(List<Player> party, Monster source, Player observer, Skill rank,
		TreeMap<String, Double> metrics, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final var status = observer.getEffectList().getBuffInfoBySkillId(rank.getId());
		if (!AcademyScenario066.statusActive(status, source, rank.getId(), rank.getLevel()) || observer.isAlikeDead()) { return; }
		if (observer.isParalyzed() && observer.isAttackDisabled() && observer.isAllSkillsDisabled() && observer.isMovementDisabled())
		{ metrics.put("nativeNpcSealDisabledActions", 1d); }

		// These probes exercise native settlement under the same status without relying on a second cast finishing in three seconds.
		PlayerNativeWork.run(source, List.of(observer), "ACADEMY_NPC_SEAL_DAMAGE", () ->
		{
			final double before = observer.getCurrentHp();
			observer.reduceCurrentHp(40, source, false, true, null);
			metrics.put("nativeNpcSealPeriodicDamage", Math.max(0, before - observer.getCurrentHp()));
			metrics.put("nativeNpcSealHpRegen", Formulas.calcHpRegen(observer));
			metrics.put("nativeNpcSealManaDamageBlocked", observer.isAffected(EffectFlag.COMBAT_DAMAGE_BLOCKED) ? 1d : 0d);
		});
		final var supporter = party.stream().filter(member -> member != observer && member.getKnownSkill(1040) != null).findFirst().orElse(null);
		final var buff = supporter == null ? null : supporter.getKnownSkill(1040);
		final boolean eligible = buff != null && observer.getEffectList().getBuffInfoBySkillId(buff.getId()) == null
			&& buff.checkCondition(supporter, observer, false, false) && buff.getTargetList(supporter, false, observer).contains(observer);
		if (eligible)
		{
			PlayerNativeWork.run(supporter, List.of(observer), "ACADEMY_NPC_SEAL_BUFF", () -> buff.applyEffects(supporter, observer));
			if (observer.getEffectList().getBuffInfoBySkillId(buff.getId()) == null)
			{ metrics.put("nativeNpcSealBuffRefused", 1d); }
		}
		if (rank.getId() != NPC_PETRIFY) { return; }

		while (observer.getEffectList().getBuffInfoBySkillId(rank.getId()) == status && System.nanoTime() < deadline)
		{
			pause(cancelled);
		}
		if (observer.isParalyzed() || observer.isInvul() || observer.isAffected(EffectFlag.BENEFICIAL_ABNORMAL_BLOCKED)) { return; }
		metrics.put("nativeNpcSealReleased", 1d);
		if (eligible)
		{
			PlayerNativeWork.run(supporter, List.of(observer), "ACADEMY_NPC_SEAL_BUFF_RELEASED", () -> buff.applyEffects(supporter, observer));
			if (AcademyScenario066.statusActive(observer.getEffectList().getBuffInfoBySkillId(buff.getId()), supporter, buff.getId(), buff.getLevel()))
			{ metrics.put("nativeNpcSealBuffRestored", 1d); }
		}
	}

	private static void measureMist(Monster source, Player observer, Skill rank, Skill special, boolean couldUseSpecial,
		AcademyEffectTrace trace, TreeMap<String, Double> metrics, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final var status = observer.getEffectList().getBuffInfoBySkillId(rank.getId());
		if (status == null || status.getSkill() != rank || status.getEffector() != source || observer.isAlikeDead()) { return; }
		if (observer.isMuted() && observer.isPhysicalMuted() && !observer.isAttackDisabled())
		{ metrics.put("nativeMistMutesWhileBasicAvailable", 1d); }
		if (couldUseSpecial && observer.isAffected(EffectFlag.SPECIAL_SKILL_MUTED) && !observer.checkDoCastConditions(special))
		{ metrics.put("nativeMistSpecialRefused", 1d); }
		// The aura has settled. Its source can now own a separate receipt for the ordinary strike.
		trace.impact().close();
		for (boolean incoming : List.of(true, false))
		{
			source.disableCoreAI(!incoming);
			final String handler = incoming ? "TriggerSkillByDamageReceived" : "TriggerSkillByDamageDealt";
			final long limit = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
			while (System.nanoTime() < limit && !observer.isAlikeDead() && !source.isAlikeDead()
				&& observer.getEffectList().getBuffInfoBySkillId(rank.getId()) == status)
			{
				if (trace.atoms().stream().anyMatch(atom -> atom.handler().equals(handler)
					&& atom.targetId() == observer.getObjectId() && atom.operation().startsWith("TARGET_CLEARED_CHILD_5902_1_"))) { break; }
				if (incoming ? !source.isAttackDisabled() : !observer.isAttackDisabled())
				{
					if (incoming)
					{
						PlayerNativeWork.run(observer, List.of(source), "ACADEMY_MIST_SELECT_INCOMING", () -> observer.setTarget(source));
					}
					basicAttack(observer, source, incoming, limit, cancelled);
				}
				pause(cancelled);
			}
		}
	}

	private static void measureAreaChannel(Monster source, Player observer, Player retreat, Skill rank, AcademyEffectTrace trace,
		TreeMap<String, Double> metrics, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final int dx = retreat.getX() - source.getX(), dy = retreat.getY() - source.getY();
		final double distance = Math.hypot(dx, dy);
		if (distance < 1) { throw new AcademyActors.Unsupported("EXACT_NPC_AREA_CHANNEL_RETREAT_ORIGIN"); }
		final double scale = (rank.getAffectRange() + 85) / distance;
		final var destination = new Location(source.getX() + (int) Math.round(dx * scale),
			source.getY() + (int) Math.round(dy * scale), retreat.getZ());
		if (!AcademyActions.arenaPath(retreat, destination))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_AREA_CHANNEL_RETREAT_PATH"); }
		long retreatHitsAtExit = -1, observerHitsAtExit = -1;
		try
		{
			if (!retreat.isInsideRadius3D(source, rank.getAffectRange()))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_AREA_CHANNEL_RETREAT_START"); }
			PlayerNativeWork.run(retreat, List.of(source), "ACADEMY_NPC_AREA_RETREAT", () ->
			{
				retreat.setRunning();
				retreat.getAI().setIntention(Intention.MOVE_TO, destination);
			});
			while (source.isChanneling() && System.nanoTime() < deadline)
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC channel cancelled"); }
				final var completed = trace.completedChannelAtoms();
				if (retreatHitsAtExit < 0 && !retreat.isInsideRadius3D(source, rank.getAffectRange() + 8))
				{
					retreatHitsAtExit = countChannelHits(completed, retreat);
					observerHitsAtExit = countChannelHits(completed, observer);
				}
				Thread.sleep(25);
			}
			if (source.isChanneling()) { throw new AcademyActors.Unsupported("EXACT_NPC_AREA_CHANNEL_TIMEOUT"); }
		}
		finally
		{
			if (source.isChanneling()) { source.abortCast(); }
		}
		final var completed = trace.completedChannelAtoms();
		metrics.put("nativeNpcChannelObserverHits", (double) countChannelHits(completed, observer));
		metrics.put("nativeNpcChannelRetreatHits", (double) countChannelHits(completed, retreat));
		if (retreatHitsAtExit >= 0)
		{
			metrics.put("nativeNpcChannelHitsAfterRetreat", (double) (countChannelHits(completed, retreat) - retreatHitsAtExit));
			metrics.put("nativeNpcChannelObserverHitsAfterRetreat", (double) (countChannelHits(completed, observer) - observerHitsAtExit));
		}
		metrics.put("nativeNpcChannelRegisteredAfter", retreat.getSkillChannelized().isChannelized() || observer.getSkillChannelized().isChannelized() ? 1d : 0d);
	}

	private static boolean channelHit(AcademyEffectTrace.Atom atom)
	{
		return atom.scope().equals("CHANNELING") && atom.operation().equals("HP") && atom.after() < atom.before();
	}

	private static long countChannelHits(List<AcademyEffectTrace.Atom> atoms, Player target)
	{
		return atoms.stream().filter(atom -> atom.targetId() == target.getObjectId() && channelHit(atom)).count();
	}

	private static int diseaseRank(Player target, int disease)
	{
		final var info = target.getEffectList().getBuffInfoBySkillId(disease);
		return info == null ? 0 : info.getSkill().getLevel();
	}

	private static void prepareHold(Monster source, Player target, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final var hold = SkillData.getInstance().getExactSkill(HOLD, 1);
		if (hold == null || source.getKnownSkill(HOLD) != hold || target.isMovementDisabled() || !supported(hold)
			|| !source.checkDoCastConditions(hold) || !hold.checkCondition(source, target, false, false))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_HOLD_PRECURSOR_CAST"); }
		source.setTarget(target);
		PlayerNativeWork.run(source, List.of(target), "ACADEMY_NPC_HOLD_PRECURSOR", () -> source.doCast(hold));
		while (System.nanoTime() < deadline && (source.isCastingNow() || source.isCastingSimultaneouslyNow()))
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC hold precursor cancelled"); }
			Thread.sleep(20);
		}
		final var status = target.getEffectList().getBuffInfoBySkillId(HOLD);
		if (status == null || status.getEffector() != source || status.getSkill() != hold || !target.isRooted() || !target.isMovementDisabled()
			|| System.nanoTime() >= deadline || source.isCastingNow() || source.isCastingSimultaneouslyNow())
		{ throw new AcademyActors.Unsupported("EXACT_NPC_HOLD_PRECURSOR"); }
	}

	private static void prepareDisease(Monster source, Player target, Skill rank, long deadline, BooleanSupplier cancelled)
		throws InterruptedException
	{
		while (HotSpringsDisease.next(source, target, rank.getId()) != rank)
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC disease cancelled"); }
			if (System.nanoTime() >= deadline || source.isAlikeDead() || target.isAlikeDead())
			{ throw new AcademyActors.Unsupported("EXACT_NPC_DISEASE_PRECURSOR"); }
			if (!source.isCastingNow() && !source.isCastingSimultaneouslyNow())
			{
				final var prior = HotSpringsDisease.next(source, target, rank.getId());
				if (prior == null || prior.getLevel() >= rank.getLevel() || !source.checkDoCastConditions(prior))
				{ throw new AcademyActors.Unsupported("EXACT_NPC_DISEASE_PRECURSOR_CAST"); }
				PlayerNativeWork.run(source, List.of(target), "ACADEMY_NPC_DISEASE_PRECURSOR", () -> HotSpringsDisease.infect(source, target, prior));
			}
			Thread.sleep(20);
		}
		while (source.isCastingNow() || source.isCastingSimultaneouslyNow())
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC disease cancelled"); }
			if (System.nanoTime() >= deadline) { throw new AcademyActors.Unsupported("EXACT_NPC_DISEASE_PRECURSOR_FINISH"); }
			Thread.sleep(20);
		}
	}

	private static AcademyCampaign.Result measureHitProc(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source,
		Player observer, Skill rank, boolean receivedCounter, BooleanSupplier cancelled) throws InterruptedException
	{
		final String key = AcademyTactics.opponentComponentKey(observer, source, observer, rank);
		if (key.isEmpty() || !scene.contains(source) || !scene.contains(observer) || source.isAlikeDead())
		{ throw new AcademyActors.Unsupported("EXACT_NPC_PROC_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final Set<Creature> roster = new HashSet<>(scene.left());
		roster.addAll(scene.monsters());
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final Creature attacker = receivedCounter ? observer : source;
		final Creature defender = receivedCounter ? source : observer;
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, observer, rank, roster, AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(source, List.of(observer), "ACADEMY_NPC_PROC_SETUP", () ->
			{
				trace.rebindOpponentPassive(source, rank);
				attacker.setTarget(defender);
			});
			while (System.nanoTime() < deadline && !observer.isAlikeDead() && !source.isAlikeDead()
				&& trace.atoms().stream().noneMatch(atom -> atom.operation().equals("PROC_ROLL")))
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC proc cancelled"); }
				if (!attacker.isAttackDisabled())
				{ PlayerNativeWork.run(attacker, List.of(defender), "ACADEMY_NPC_PROC_HIT", () -> attacker.doAttack(defender)); }
				Thread.sleep(20);
			}
			final var atoms = trace.atoms();
			if (atoms.stream().noneMatch(atom -> atom.operation().equals("PROC_ROLL")))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_PROC_WITHOUT_ROLL"); }
			final var metrics = identity(source, observer, observer);
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
				(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, java.util.Map.of());
		}
	}

	private static AcademyCampaign.Result measureReflect(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source,
		Skill rank, BooleanSupplier cancelled) throws InterruptedException
	{
		final Player observer = scene.left().getFirst();
		final Creature anchor = rank.isPassive() ? observer : source;
		final String key = AcademyTactics.opponentComponentKey(observer, source, anchor, rank);
		final var weapon = observer.getActiveWeaponItem();
		final boolean aboveRaidLimit = source.isRaid() && observer.getLevel() > source.getLevel() + 8;
		if (weapon == null || weapon.getItemType() != recipe.setup().npcCast().reflectWeapon()
			|| key.isEmpty() || !scene.contains(source) || !scene.contains(observer) || source.isInvul()
			|| aboveRaidLimit && weapon.isRange())
		{ throw new AcademyActors.Unsupported("EXACT_NPC_REFLECT_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final Set<Creature> roster = new HashSet<>(scene.left());
		roster.addAll(scene.monsters());
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, anchor, rank, roster, AcademyActions::arenaPath))
		{
			installReactiveStat(trace, source, observer, rank, roster, deadline, cancelled);
			if (source.getStat().calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null) <= 0)
			{ throw new AcademyActors.Unsupported("EXACT_NPC_REFLECT_NOT_INSTALLED"); }
			final boolean ranged = weapon.getItemType() == WeaponType.BOW || weapon.getItemType() == WeaponType.CROSSBOW;
			final String bypass = ranged ? "RANGED_BYPASS" : aboveRaidLimit ? "RAID_LEVEL_BYPASS" : "";
			observer.setTarget(source);
			while (System.nanoTime() < deadline && !observer.isAlikeDead() && !source.isAlikeDead())
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC reflect cancelled"); }
				if (observer.isAttackDisabled()) { Thread.sleep(20); continue; }
				try (var hit = AcademyImpact.open(observer.getNativeWorkOwner(), observer, source, null))
				{
					PlayerNativeWork.run(observer, List.of(source), "ACADEMY_NPC_REFLECT_HIT", () -> observer.doAttack(source));
					while (hit.settlement() == null && System.nanoTime() < deadline)
					{
						if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC reflect cancelled"); }
						Thread.sleep(20);
					}
					final var strike = hit.settlement();
					if (strike == null || strike.outcome() != AcademyImpact.Outcome.EFFECT) { continue; }
					final var atoms = trace.atoms();
					final var reflect = atoms.stream().filter(atom -> atom.phase().equals("REFLECT") && atom.targetId() == observer.getObjectId()).toList();
					final double damage = reflect.stream().filter(atom -> atom.operation().equals("HP") || atom.operation().equals("CP"))
						.mapToDouble(atom -> atom.before() - atom.after()).sum();
					if (bypass.isEmpty() ? damage <= 0 : damage != 0 || reflect.stream().noneMatch(atom -> atom.operation().equals(bypass)))
					{ throw new AcademyActors.Unsupported("EXACT_NPC_REFLECT_OUTCOME_NOT_OBSERVED"); }
					final var metrics = identity(source, observer, observer);
					metrics.put("nativeNpcReflectStrikeDamage", strike.hp() + strike.cp());
					metrics.put("nativeNpcReflectDamage", damage);
					return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
						(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
						metrics, opening, atoms, java.util.Map.of());
				}
			}
			throw new AcademyActors.Unsupported("EXACT_NPC_REFLECT_WITHOUT_HIT");
		}
	}

	private static AcademyCampaign.Result measureAbsorb(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source, Player observer,
		Skill rank, BooleanSupplier cancelled) throws InterruptedException
	{
		final Creature anchor = rank.isPassive() ? observer : source;
		if (!scene.contains(source) || !scene.contains(observer) || source.isAlikeDead() || observer.isAlikeDead() || observer.isInvul())
		{ throw new AcademyActors.Unsupported("EXACT_NPC_ABSORB_CONTEXT"); }
		final boolean hp = supportsReactiveStat(rank, Stat.ABSORB_DAMAGE_PERCENT);
		final boolean mp = supportsReactiveStat(rank, Stat.ABSORB_MANA_DAMAGE_PERCENT);
		if (hp) { source.setCurrentHp(source.getMaxRecoverableHp() * .65); }
		if (mp) { source.setCurrentMp(source.getMaxRecoverableMp() * .65); }
		final String key = AcademyTactics.opponentComponentKey(observer, source, anchor, rank);
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_ABSORB_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final Set<Creature> roster = new HashSet<>(scene.left());
		roster.addAll(scene.monsters());
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, anchor, rank, roster, AcademyActions::arenaPath))
		{
			installReactiveStat(trace, source, observer, rank, roster, deadline, cancelled);
			source.setTarget(observer);
			while (System.nanoTime() < deadline && !source.isAlikeDead() && !observer.isAlikeDead())
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC absorb cancelled"); }
				final var atoms = trace.atoms();
				if ((!hp || absorbed(atoms, "HP")) && (!mp || absorbed(atoms, "MP")))
				{
					return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
						(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
						identity(source, observer, source), opening, atoms, java.util.Map.of());
				}
				if (!source.isAttackDisabled())
				{ PlayerNativeWork.run(source, List.of(observer), "ACADEMY_NPC_ABSORB_HIT", () -> source.doAttack(observer)); }
				Thread.sleep(20);
			}
			throw new AcademyActors.Unsupported("EXACT_NPC_ABSORB_OUTCOME_NOT_OBSERVED");
		}
	}

	private static boolean absorbed(List<AcademyEffectTrace.Atom> atoms, String pool)
	{
		return atoms.stream().anyMatch(atom -> atom.phase().equals("ABSORB")
			&& (atom.operation().equals(pool) || atom.operation().equals(pool + "_RANGED_BYPASS")));
	}

	private static void installReactiveStat(AcademyEffectTrace trace, Monster source, Player observer, Skill rank, Set<Creature> roster,
		long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		if (rank.isPassive())
		{
			PlayerNativeWork.run(source, List.of(observer), "ACADEMY_NPC_REACTIVE_PASSIVE", () -> trace.rebindOpponentPassive(source, rank));
			return;
		}
		source.setTarget(source);
		final var recipients = rank.getTargetList(source, false, source);
		if (recipients.isEmpty() || recipients.getFirst() != source || rank.getFirstOfTargetList(source) != source
			|| recipients.stream().anyMatch(entity -> !(entity instanceof Creature creature) || !roster.contains(creature))
			|| !source.checkDoCastConditions(rank) || !rank.checkCondition(source, source, false, false))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_REACTIVE_CAST"); }
		final var participants = new ArrayList<WorldObject>(recipients);
		participants.add(observer);
		PlayerNativeWork.run(source, participants, "ACADEMY_NPC_REACTIVE_CAST", () -> source.doCast(rank));
		while ((!trace.primaryCastFinished() || trace.impact().settlement() == null) && System.nanoTime() < deadline
			&& (source.isCastingNow() || source.isCastingSimultaneouslyNow()))
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC reactive cast cancelled"); }
			Thread.sleep(20);
		}
		if (!trace.primaryCastFinished() || trace.impact().settlement() == null)
		{ throw new AcademyActors.Unsupported("EXACT_NPC_REACTIVE_CAST_WITHOUT_SETTLEMENT"); }
	}

	static double defeat(Player observer, Monster target, long before, long damageBefore, long deadline, BooleanSupplier cancelled)
		throws InterruptedException
	{
		final var evidence = observer.getNativeWorkOwner().evidence();
		final var victim = target.getNativeEvidenceTarget();
		while (System.nanoTime() < deadline && !observer.isAlikeDead())
		{
			final var kills = evidence.targetReceipts();
			final var damage = evidence.lastDamage();
			if (target.isDead() && kills.killSequence() > before && victim.equals(kills.killTarget())
				&& damage != null && damage.sequence() > damageBefore && victim.equals(damage.target()) && damage.hp() > 0)
			{ return damage.hp(); }
			if (!target.isAlikeDead() && !observer.isAttackDisabled())
			{ AcademyNpcScenario068.basicAttack(observer, target, false, deadline, cancelled); }
			AcademyNpcScenario068.pause(cancelled);
		}
		if (observer.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_NPC_DEFEAT_ACTOR_DEAD"); }
		if (!target.isDead())
		{
			throw new AcademyActors.Unsupported("EXACT_NPC_DEFEAT_TARGET_ALIVE_HP_" + Math.round(target.getCurrentHp())
				+ "_HITS_" + (evidence.currentSnapshot().damageSequence() - damageBefore));
		}
		throw new AcademyActors.Unsupported("EXACT_NPC_DEFEAT_RECEIPT");
	}


	static AcademyImpact.Settlement basicAttack(Player observer, Creature opponent, boolean incoming, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		if (!(opponent instanceof Monster) && !(opponent instanceof Player)) { return null; }
		final Creature attacker = incoming ? opponent : observer;
		final Creature target = incoming ? observer : opponent;
		final double radius = opponent instanceof Player player ? player.getCollisionRadius() : ((Monster) opponent).getCollisionRadius();
		final double reach = attacker.getPhysicalAttackRange() + observer.getCollisionRadius() + radius;
		if (attacker.calculateDistance3D(target) > reach)
		{
			if (!AcademyActions.arenaPath(attacker, target.getLocation())) { return null; }
			PlayerNativeWork.run(attacker, List.of(target), "ACADEMY_OPPONENT_APPROACH",
				() -> attacker.moveToLocation(target.getX(), target.getY(), target.getZ(), Math.max(1, (int) reach - 10)));
			while (attacker.isMoving() && attacker.calculateDistance3D(target) > reach && System.nanoTime() < deadline)
			{ pause(cancelled); }
		}
		if (attacker.calculateDistance3D(target) > reach || !target.isAutoAttackable(attacker) || System.nanoTime() >= deadline) { return null; }
		try (var hit = incoming && opponent instanceof Monster monster ? AcademyImpact.openOpponentBasic(observer.getNativeWorkOwner(), monster)
			: AcademyImpact.open(attacker.asPlayer().getNativeWorkOwner(), attacker, target, null))
		{
			final int projectileReuse = attacker.getBowAttackEndTime();
			PlayerNativeWork.run(attacker, List.of(target), "ACADEMY_OPPONENT_STRIKE", () ->
			{
				attacker.setTarget(target);
				attacker.doAttack(target);
			});
			// The native projectile can land after the attack animation has become idle.
			final boolean projectile = attacker.getBowAttackEndTime() != projectileReuse;
			while (hit.settlement() == null && (projectile || attacker.isAttackingNow()) && System.nanoTime() < deadline) { pause(cancelled); }
			return hit.settlement();
		}
	}

	static void pause(BooleanSupplier cancelled) throws InterruptedException
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy opponent action cancelled"); }
		Thread.sleep(20);
	}

	static TreeMap<String, Double> identity(Creature source, Player observer, Creature target)
	{
		final var metrics = new TreeMap<String, Double>();
		metrics.put("primitiveSourceId", (double) source.getObjectId());
		metrics.put("primitiveOwnerId", (double) observer.getObjectId());
		metrics.put("primitiveTargetId", (double) target.getObjectId());
		metrics.put("primitiveInstanceId", (double) source.getInstanceId());
		final long epoch = observer.getNativeWorkOwner().epoch();
		if (epoch < (1L << 53)) { metrics.put("primitiveOwnerEpoch", (double) epoch); }
		return metrics;
	}
}
