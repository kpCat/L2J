package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Attackable;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.NpcSupportMagic;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.holders.player.SummonRequestHolder;
import org.l2jmobius.gameserver.model.actor.instance.Cubic;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.actor.instance.Trap;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.skill.AbnormalType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.stats.TraitType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.CubicMode;

/** One isolated exact-rank measurement. Team play and role decisions stay in the shared tactical solver. */
public final class AcademyScenario066
{
	public enum Target { SELF, ALLY, ENEMY, OWN_SUMMON, ENEMY_SUMMON, DEAD_ALLY, DEAD_ENEMY, GROUND }

	static Target target(Skill skill)
	{
		if (skill == null) { return Target.ENEMY; }
		if (skill.isPassive()) { return Target.SELF; }
		return switch (skill.getTargetType())
		{
			case PC_BODY, CORPSE_CLAN -> Target.DEAD_ALLY;
			case CORPSE -> skill.hasNegativeEffect() ? Target.DEAD_ENEMY : Target.DEAD_ALLY;
			case CORPSE_MOB, AREA_CORPSE_MOB, AURA_CORPSE_MOB -> Target.DEAD_ENEMY;
			case GROUND -> Target.GROUND;
			case PET, SERVITOR, SUMMON, AREA_SUMMON, OWNER_PET -> Target.OWN_SUMMON;
			case ENEMY_SUMMON -> Target.ENEMY_SUMMON;
			case PARTY_MEMBER, PARTY_NOTME, PARTY_OTHER, TARGET_PARTY, CLAN_MEMBER -> Target.ALLY;
			case AREA_FRIENDLY -> skill.getCastRange() < 0 ? Target.SELF : Target.ALLY;
			case SELF, PARTY, PARTY_CLAN, CLAN, COMMAND_CHANNEL, AURA_FRIENDLY -> Target.SELF;
			default -> skill.hasNegativeEffect() || skill.isDamage() || skill.isDebuff() ? Target.ENEMY : Target.ALLY;
		};
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws Exception
	{
		return runBootstrapped(recipe, objective, petControl, knowledge, cancelled, false);
	}

	static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean stockPassive) throws Exception
	{
		return runBootstrapped(recipe, objective, petControl, knowledge, cancelled, stockPassive, null);
	}

	record InitialRank(int seat, Skill skill) { }
	record ConditionedObservation(AcademyCampaign.Result nativeResult, int initializedRanks, Double openingHit, Double openingCritical)
	{
		String outcome() { return nativeResult.outcome(); }
		boolean opening() { return nativeResult.opening() != null; }
		Map<String, Double> metrics() { return nativeResult.metrics(); }
		long elapsedMillis() { return nativeResult.elapsedMillis(); }
	}

	/** An independent contrast using the native scene after imposing an explicit private initial state. */
	static ConditionedObservation observeWithInitialRanks(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		List<InitialRank> ranks) throws Exception
	{
		return observeWithInitialRanks(recipe, objective, ranks, List.of());
	}

	/** Check the private books against the reservation before applying ranks or dispatching combat. */
	static ConditionedObservation observeWithSealedRanks(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		List<InitialRank> ranks, List<String> laws) throws Exception
	{
		if (ranks.size() != laws.size() || laws.stream().anyMatch(pin -> !pin.matches("[0-9a-f]{64}")))
		{ throw new IllegalArgumentException("CONDITIONED_ENCHANT_RANK_LAW_BINDING"); }
		return observeWithInitialRanks(recipe, objective, ranks, laws);
	}

	/** A prepared book is a common input for exact component jobs with independent combat seeds. */
	static ConditionedObservation observePhaseWithSealedRanks(Job job, AcademyObjectivePlan.Objective objective,
		AcademyNativeWorkWave072.RankOrder order, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws Exception
	{
		return observePhaseWithSealedRanks(job, objective, order, knowledge, cancelled, false);
	}

	static ConditionedObservation observeInitialPreparedPrimitive(Job job, AcademyObjectivePlan.Objective objective,
		AcademyNativeWorkWave072.RankOrder order) throws Exception
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || Boolean.getBoolean("phantom.academy.live")
			|| !objective.selector().isEmpty() || objective.transfersMp())
		{ throw new IllegalArgumentException("CONDITIONED_ENCHANT_INITIAL_PRIMITIVE_REQUIRED"); }
		return observePhaseWithSealedRanks(job, objective, order, AcademyKnowledge.empty(), () -> false, true);
	}

	private static ConditionedObservation observePhaseWithSealedRanks(Job job, AcademyObjectivePlan.Objective objective,
		AcademyNativeWorkWave072.RankOrder order, AcademyKnowledge knowledge, BooleanSupplier cancelled,
		boolean initialCurriculum) throws Exception
	{
		return observePhaseWithSealedRanks(job, objective, order, knowledge, cancelled, initialCurriculum, false);
	}

	private static ConditionedObservation observePhaseWithSealedRanks(Job job, AcademyObjectivePlan.Objective objective,
		AcademyNativeWorkWave072.RankOrder order, AcademyKnowledge knowledge, BooleanSupplier cancelled,
		boolean initialCurriculum, boolean rollKernel) throws Exception
	{
		final var phase = job.phase();
		if (phase == null || job.baseline() || !job.objectiveId().equals(objective.id()) || !objective.component()
			|| !objective.blindFixturePin().isEmpty() || objective.fixturePin().isEmpty()
			|| !objective.matchesFixture(job.recipe()) || !objective.fixturePin().equals(Job.fixturePin(job.recipe()))
			|| !objective.fixturePin().equals(order.fixture())
			|| job.recipe().holdout() != (phase != AcademyObjectivePlan.Phase.FIT)
			|| phase != AcademyObjectivePlan.Phase.FIT && (!initialCurriculum && objective.selector().isEmpty() || objective.transfersMp()
				|| phase != AcademyObjectivePlan.Phase.QUALIFICATION && phase != AcademyObjectivePlan.Phase.BLIND_EFFECT))
		{ throw new IllegalArgumentException("CONDITIONED_ENCHANT_EXACT_COMBAT_PHASE_REQUIRED"); }
		final var ranks = AcademyEnchantWork072.initialRanks(objective, job.recipe(), order.inputs());
		if (ranks.size() != order.laws().size() || order.laws().stream().anyMatch(pin -> !pin.matches("[0-9a-f]{64}")))
		{ throw new IllegalArgumentException("CONDITIONED_ENCHANT_RANK_LAW_BINDING"); }
		return observePreparedBook(job.recipe(), objective, ranks, order.laws(), knowledge, cancelled, initialCurriculum, rollKernel);
	}

	private static ConditionedObservation observeWithInitialRanks(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		List<InitialRank> ranks, List<String> laws) throws Exception
	{
		if (ranks.isEmpty() || !objective.blindFixturePin().isEmpty() || recipe.holdout() || !objective.matchesFixture(recipe))
		{ throw new IllegalArgumentException("CONDITIONED_ENCHANT_PRIMARY_FIXTURE_REQUIRED"); }
		return observePreparedBook(recipe, objective, ranks, laws, AcademyKnowledge.empty(), () -> false, false, false);
	}

	private static ConditionedObservation observePreparedBook(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		List<InitialRank> ranks, List<String> laws, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean initialCurriculum,
		boolean rollKernel) throws Exception
	{
		final int[] initialized = { 0 };
		final AcademyCampaign.Result result = runBootstrapped(recipe, objective, 0, knowledge, cancelled, false, arena ->
		{
			final var actors = new java.util.ArrayList<>(arena.left());
			actors.addAll(arena.right());
			for (int i = 0; i < laws.size(); i++)
			{
				final var rank = ranks.get(i);
				final var forecast = org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072.forecast(actors.get(rank.seat()), rank.skill());
				if (!laws.get(i).equals(AcademyEnchantWork072.availableLawPin(forecast)))
				{ throw new AcademyActors.Unsupported("CONDITIONED_ENCHANT_SEALED_LAW_CHANGED"); }
			}
			for (int i = 0; i < ranks.size(); i++)
			{
				final var rank = ranks.get(i);
				final var prediction = org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072.condition(actors.get(rank.seat()), rank.skill());
				if (!prediction.available() || prediction.success() == 0 || prediction.steps().isEmpty())
				{ throw new AcademyActors.Unsupported("CONDITIONED_ENCHANT_" + prediction.rejection()); }
				if (!laws.isEmpty() && !laws.get(i).equals(AcademyEnchantWork072.availableLawPin(prediction)))
				{ throw new AcademyActors.Unsupported("CONDITIONED_ENCHANT_SEALED_LAW_CHANGED"); }
				initialized[0]++;
			}
		}, null, false, initialCurriculum, rollKernel);
		return new ConditionedObservation(result, initialized[0], AcademyBasicCalibration072.openingHit(objective, result),
			AcademyBasicCalibration072.openingCritical(objective, result));
	}

	private static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean stockPassive,
		java.util.function.Consumer<AcademyActors> entryState) throws Exception
	{
		return runBootstrapped(recipe, objective, petControl, knowledge, cancelled, stockPassive, entryState, null);
	}

	/** Observe the native passive after a reachable, explicitly conditioned rank, without running acquisition. */
	static AcademyCampaign.Result observePreparedPassive(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		AcademyEnchantWork072.PassiveEntry entry)
		throws Exception
	{
		return observePreparedPassive(recipe, objective, entry, false);
	}

	static AcademyCampaign.Result observePreparedPassive(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		AcademyEnchantWork072.PassiveEntry entry, boolean program) throws Exception
	{
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (!AcademyFactorizedPlan.passiveFixture(objective, recipe) || !AcademyPassiveStats.calculatorDefinition(rank) || rank.getLevel() < 100
			|| !entry.law().matches("[a-f0-9]{64}") || recipe.setup().left().getFirst().gear() != null)
		{ throw new IllegalArgumentException("CONDITIONED_PASSIVE_PRIMARY_FIXTURE_REQUIRED"); }
		return runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, true, arena ->
		{
			final var owner = arena.left().getFirst();
			final var forecast = org.l2jmobius.gameserver.phantoms.player.AcademyPreparedEnchant072.condition(owner, rank);
			if (!entry.law().equals(AcademyEnchantWork072.availableLawPin(forecast)))
			{ throw new AcademyActors.Unsupported("CONDITIONED_PASSIVE_ENCHANT_LAW_CHANGED"); }
			PlayerNativeWork.run(owner, "ACADEMY_PREPARED_PASSIVE_RESTORE", owner::fullRestore);
		}, entry, program);
	}

	private static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean stockPassive,
		java.util.function.Consumer<AcademyActors> entryState, AcademyEnchantWork072.PassiveEntry entry) throws Exception
	{
		return runBootstrapped(recipe, objective, petControl, knowledge, cancelled, stockPassive, entryState, entry, false);
	}

	static AcademyCampaign.Result observePassiveProgram(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective)
		throws Exception
	{
		return runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, true, null, null, true);
	}

	static AcademyCampaign.Result observeInitialPrimitive(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective)
		throws Exception
	{
		final int hp = recipe.setup() == null ? 0 : recipe.setup().left().getFirst().initialHpPermille();
		if (hp == 0)
		{ return runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, true, null, null, false, true); }
		try (var health = new AcademyNativeEpisode.StartingHealthAudit())
		{
			final var result = runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, true, scene ->
			{
				final var lead = scene.left().getFirst();
				PlayerNativeWork.run(lead, "ACADEMY_REPRESENTATIVE_HP", () -> lead.setCurrentHp(lead.getMaxRecoverableHp() * (hp / 1000.0)));
			}, null, false, true);
			return !result.outcome().equals("MEASURED") || health.witnessed(result.opening())
				? result : refused("INITIAL_REPRESENTATIVE_HP_NOT_WITNESSED");
		}
	}

	private static final class KernelDraw extends RuntimeException
	{
		private static final long serialVersionUID = 1L;
		final AcademyInitialRoll072.KernelObservation sample;

		KernelDraw(AcademyInitialRoll072.KernelObservation sample) { this.sample = sample; }
	}

	static AcademyInitialRoll072.KernelObservation observeStockRollKernel(Job job, AcademyObjectivePlan.Objective objective,
		AcademyNativeWorkWave072.RankOrder prepared) throws Exception
	{
		final var recipe = job.recipe();
		final var rank = AcademyMechanisticModel.rank(objective.first(), objective.firstRank());
		if (!Boolean.getBoolean("phantom.academy.standalone") || Boolean.getBoolean("phantom.academy.live")
			|| job.phase() == null || job.baseline() || !job.objectiveId().equals(objective.id())
			|| recipe.holdout() != (job.phase() != AcademyObjectivePlan.Phase.FIT)
			|| !AcademyInitialComposition072.ordinarySource(objective) || !objective.blindFixturePin().isEmpty()
			|| !objective.fixturePin().equals(Job.fixturePin(recipe)) || !objective.matchesFixture(recipe)
			|| recipe.setup() == null || !AcademyInitialComposition072.ordinaryScene(recipe.setup())
			|| !AcademyInitialRoll072.supports(rank) || target(rank) != Target.ENEMY)
		{ return new AcademyInitialRoll072.KernelObservation(null, "OUTSIDE_KERNEL_FIXTURE"); }
		try
		{
			final var outcome = prepared == null
				? runBootstrapped(recipe, objective, 0, AcademyKnowledge.empty(), () -> false, false, null, null, false, true, true)
				: observePhaseWithSealedRanks(job, objective, prepared, AcademyKnowledge.empty(), () -> false, true, true).nativeResult();
			if (!outcome.outcome().startsWith("UNSUPPORTED_"))
			{ throw new IllegalStateException("ACADEMY_ROLL_KERNEL_DISPATCHED"); }
			return new AcademyInitialRoll072.KernelObservation(null, outcome.outcome());
		}
		catch (KernelDraw draw)
		{
			if (draw.getSuppressed().length != 0) { throw draw; }
			return draw.sample;
		}
	}

	private static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean stockPassive,
		java.util.function.Consumer<AcademyActors> entryState, AcademyEnchantWork072.PassiveEntry entry, boolean programPassive) throws Exception
	{
		return runBootstrapped(recipe, objective, petControl, knowledge, cancelled, stockPassive, entryState, entry, programPassive, false);
	}

	private static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean stockPassive,
		java.util.function.Consumer<AcademyActors> entryState, AcademyEnchantWork072.PassiveEntry entry, boolean programPassive,
		boolean capturePreparationRefusal) throws Exception
	{
		return runBootstrapped(recipe, objective, petControl, knowledge, cancelled, stockPassive, entryState, entry, programPassive,
			capturePreparationRefusal, false);
	}

	private static AcademyCampaign.Result runBootstrapped(AcademyCampaign.Recipe recipe, AcademyObjectivePlan.Objective objective,
		int petControl, AcademyKnowledge knowledge, BooleanSupplier cancelled, boolean stockPassive,
		java.util.function.Consumer<AcademyActors> entryState, AcademyEnchantWork072.PassiveEntry entry, boolean programPassive,
		boolean capturePreparationRefusal, boolean rollKernel) throws Exception
	{
		checkStop(cancelled);
		final int skillId = objective.first(), rank = objective.firstRank(), itemId = objective.itemId();
		if (!AcademyEquipment066.unavailableStockItemSource(itemId).isEmpty()) { return refused("EXACT_STOCK_ITEM_SOURCE_UNAVAILABLE"); }
		if (!objective.component() || !objective.professions().contains(recipe.leftClasses()[0]) || recipe.level() < objective.level()
			|| recipe.level() > objective.lastLevel()) { return refused("OBJECTIVE_RECIPE_MISMATCH"); }
		final Skill skill = skillId == 0 ? null : SkillData.getInstance().getSkill(skillId, rank);
		if (skillId == 0 && rank != 0 || skillId > 0 && (skill == null || skill.getLevel() != rank)) { return refused("EXACT_STOCK_RANK"); }
		final String link = objective.linkedSource();
		final boolean rune = itemId > 0 && skill != null && skill.isPassive()
			&& org.l2jmobius.gameserver.data.xml.ItemData.getInstance().getTemplate(itemId) instanceof org.l2jmobius.gameserver.model.item.EtcItem inventory
			&& AcademyEquipment066.inventoryCombatRune(inventory) == skill;
		if (rune && (recipe.setup() == null || !link.isEmpty() || petControl != 0)) { return refused("EXACT_INVENTORY_RUNE_PROVIDER"); }
		final int groundHerb = recipe.setup() == null ? 0 : recipe.setup().groundHerb();
		final var maguen = recipe.setup() == null ? null : recipe.setup().maguenPlasma();
		final boolean npcCast = recipe.setup() != null && recipe.setup().npcCast() != null;
		final var reagentCast = recipe.setup() == null ? null : recipe.setup().reagentCast();
		final var trapCast = recipe.setup() == null ? null : recipe.setup().trapCast();
		final var npcSupport = recipe.setup() == null ? null : recipe.setup().supportGrant();
		final var petMeal = recipe.setup() == null ? null : recipe.setup().petMeal();
		final var petCall = recipe.setup() == null ? null : recipe.setup().petCall();
		final var revival = recipe.setup() == null ? null : recipe.setup().revival();
		final boolean delayedRevival = revival != null && revival.delayed();
		final String encounter = recipe.setup() == null ? objective.encounter() : recipe.setup().encounter();
		final var flight = AcademyGraciaCombat068.form(encounter);
		final boolean seedExercise = AcademySeedInfinity068.template(encounter) > 0;
		final boolean pailakaExercise = AcademyPailakaSupport068.template(encounter) > 0;
		final boolean beastExercise = AcademyBeastFeeding068.isEncounter(encounter);
		final boolean chestExercise = AcademyChestUnlock068.isEncounter(encounter);
		final boolean doorExercise = AcademyDoorUnlock068.isEncounter(encounter);
		final var paganGate = AcademyPaganKeys068.gate(encounter);
		final boolean zoneExercise = AcademyZoneEfficacy068.zone(encounter) > 0;
		final var hazard = AcademyFixedZone068.source(encounter);
		final int silenosSpear = AcademyPailakaSilenos068.spear(encounter);
		final boolean pailakaDragon = AcademyPailakaDragon068.template(encounter) > 0;
		final boolean pailakaKeg = AcademyPailakaPowderKeg068.template(encounter) > 0;
		final var chamber = AcademyChamberTreasure068.stage(encounter);
		final boolean raidPairRecovery = recipe.setup() != null && recipe.setup().pairedRaidRecovery();
		final boolean swampZone = AcademySwampNpcZone068.isEncounter(encounter);
		final boolean treykan = itemId == 0 && link.isEmpty() && petControl == 0 && AcademyTreykan068.admits(recipe.setup(), skill);
		final boolean gustav = itemId == 0 && link.isEmpty() && petControl == 0 && AcademyGustavWindow068.admits(recipe.setup(), skill);
		if (!objective.matchesEncounter(encounter)) { return refused("EXACT_ENCOUNTER_MISMATCH"); }
		if (pailakaDragon && (itemId != 0 || !link.isEmpty() || petControl != 0 || !AcademyPailakaDragon068.admits(recipe.setup(), skill)))
		{ return refused("EXACT_PAILAKA_DRAGON_PROVIDER"); }
		if (pailakaKeg && (itemId != 0 || !link.isEmpty() || petControl != 0 || skill != org.l2jmobius.gameserver.model.actor.PailakaPowderKeg.rank()))
		{ return refused("EXACT_PAILAKA_KEG_PROVIDER"); }
		if (chamber != null && (itemId != 0 || !link.isEmpty() || petControl != 0 || chamber.rank() != skill))
		{ return refused("EXACT_CHAMBER_TREASURE_PROVIDER"); }
		if (raidPairRecovery && (itemId != 0 || !link.isEmpty() || petControl != 0 || !AcademyRaidPairRecovery068.rank(skill)))
		{ return refused("EXACT_RAID_PAIR_RECOVERY_PROVIDER"); }
		if (silenosSpear > 0 && petControl != 0) { return refused("EXACT_SILENOS_SPEAR_PROVIDER"); }
		if (beastExercise && (!link.isEmpty() || petControl != 0)) { return refused("EXACT_BEAST_SPICE_PROVIDER"); }
		if ((zoneExercise || hazard != null || swampZone) && petControl != 0) { return refused("EXACT_EFFECT_ZONE_PROVIDER"); }
		if (groundHerb != 0 && (itemId != 0 || !link.isEmpty() || petControl != 0)) { return refused("EXACT_GROUND_HERB_PROVIDER"); }
		if (maguen != null && (itemId != 0 || !link.isEmpty() || petControl != 0)) { return refused("EXACT_MAGUEN_PROVIDER"); }
		if (npcCast && (itemId != 0 || !link.isEmpty())) { return refused("EXACT_NPC_CAST_PROVIDER"); }
		if (npcSupport != null && (itemId != 0 || !link.isEmpty() || petControl != 0
			|| skillId == NpcSupportMagic.LIFE_CUBIC && (rank != 1 || npcSupport.servitor() != null)))
		{ return refused("EXACT_NPC_SUPPORT_PROVIDER"); }
		if (petMeal != null && (itemId != 0 || !link.isEmpty() || petControl != 0 || skill != null && skill.getFeed() <= 0))
		{ return refused("EXACT_PET_MEAL_SOURCE"); }
		if (petCall != null && (itemId != 0 || !link.isEmpty() || petControl != 0)) { return refused("EXACT_PET_CALL_SOURCE"); }
		if (revival != null && (!link.isEmpty() || petControl != 0 || (delayedRevival
			? itemId != 0 || !AcademyMechanics.delayedResurrection(skill) : !AcademyMechanics.directResurrection(skill))))
		{ return refused("EXACT_REVIVAL_SOURCE"); }
		if (reagentCast != null && (skill == null || itemId != 0 || !link.isEmpty())) { return refused("EXACT_REAGENT_CONSUMER"); }
		if (trapCast != null && (skill == null || skill.getTrapCounter() == null || itemId != 0 || !link.isEmpty()))
		{ return refused("EXACT_TRAP_COUNTER_SKILL"); }
		final int pinnedPet = link.startsWith("p") ? Integer.parseInt(link.substring(1)) : 0;
		final Skill summoning;
		if (link.startsWith("s"))
		{
			final int sep = link.indexOf(':');
			final int summonRank = Integer.parseInt(link.substring(sep + 1));
			summoning = SkillData.getInstance().getSkill(Integer.parseInt(link.substring(1, sep)), summonRank);
			if (summoning == null || summoning.getLevel() != summonRank || petControl != 0) { return refused("EXACT_SERVITOR_SOURCE"); }
		}
		else { summoning = null; }
		if (pinnedPet > 0 && petControl > 0 && pinnedPet != petControl) { return refused("EXACT_PET_CONTROL_CONFLICT"); }
		final var passiveForecast = stockPassive && skill != null && skill.isPassive() && petControl == 0
			? programPassive ? AcademyPassiveExact072.predictProgram(recipe, objective, skill, null, entry)
				: AcademyPassiveExact072.predict(recipe, objective, skill, null, entry) : null;
		try (var scene = AcademyActors.open(recipe, pinnedPet > 0 ? pinnedPet : petControl, objective.distance(), objective.weaponFamily(), encounter,
			flight == null && !seedExercise && !pailakaExercise && !beastExercise && !chestExercise && !doorExercise && paganGate == null
				&& !treykan && !gustav && !pailakaDragon && !pailakaKeg && chamber == null && silenosSpear == 0
				&& petCall == null && revival == null
				&& (skill == null || AcademyMechanics.bindings(skill).stream().noneMatch(b -> b.handler().equals("Summon"))),
			flight == null && itemId == 0 && groundHerb == 0 && maguen == null && !npcCast && petMeal == null && petCall == null && revival == null
				&& !zoneExercise && hazard == null && silenosSpear == 0 && !swampZone && !treykan && !gustav && !pailakaDragon
				&& !pailakaKeg && chamber == null && !raidPairRecovery
				&& !guideCubic(recipe, skill) ? skill : null,
			pinnedPet > 0, summoning, cancelled))
		{
			if (flight != null) { return AcademyGraciaCombat068.measure(scene, recipe, flight, skill, knowledge, cancelled); }
			if (AcademyVenomRaid068.exercise(recipe.setup())) { return AcademyVenomRaid068.measure(scene, recipe, skill, cancelled); }
			if (seedExercise) { AcademySeedInfinity068.prepareCureSources(scene, recipe.setup(), itemId); }
			if (entryState != null) { entryState.accept(scene); }
			try { applyStatusProgram(scene, recipe, cancelled); }
			catch (AcademyActors.Unsupported refusal)
			{
				if (!capturePreparationRefusal || refusal.getSuppressed().length != 0) { throw refusal; }
				return new AcademyCampaign.Result("UNSUPPORTED_" + refusal.getMessage().split(":", 2)[0], List.of(), 0, 0, 0,
					Map.of(AcademyInitialEvidence072.STATUS_PREPARATION_REFUSAL, 1d));
			}
			if (rollKernel)
			{
				awaitPreparedFormRank(scene.left().getFirst(), recipe, skill, cancelled);
				return measure(scene, recipe, skill, Target.ENEMY, 0, false, knowledge, cancelled, null, null, true, true);
			}
			if (pailakaExercise) { return AcademyPailakaSupport068.measure(scene, recipe, skill, cancelled); }
			if (pailakaKeg) { return AcademyPailakaPowderKeg068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (beastExercise) { return AcademyBeastFeeding068.measure(scene, recipe, skill, itemId, cancelled); }
			if (chestExercise) { return AcademyChestUnlock068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (doorExercise) { return AcademyDoorUnlock068.measure(scene, recipe, skill, cancelled); }
			if (paganGate != null) { return AcademyPaganKeys068.measure(scene, recipe, paganGate, skill, itemId, knowledge, cancelled); }
			if (itemId == 0 && link.isEmpty() && petControl == 0 && AcademyEquippedEscape068.admits(recipe.setup(), skill))
			{ return AcademyEquippedEscape068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (capturePreparationRefusal && pinnedPet > 0 && AcademyInitialRecall072.supports(objective, recipe, skill))
			{ return AcademyInitialRecall072.measure(scene, recipe, skill, pinnedPet, cancelled); }
			if (zoneExercise) { return AcademyZoneEfficacy068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (AcademyZoneOverlap068.ENCOUNTER.equals(encounter)) { return AcademyZoneOverlap068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (treykan) { return AcademyTreykan068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (gustav) { return AcademyGustavWindow068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (pailakaDragon) { return AcademyPailakaDragon068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (chamber != null) { return AcademyChamberTreasure068.measure(scene, recipe, chamber, skill, knowledge, cancelled); }
			if (hazard != null) { return AcademyFixedZone068.measure(scene, recipe, skill, hazard, knowledge, cancelled); }
			if (silenosSpear > 0) { return AcademyPailakaSilenos068.measure(scene, recipe, skill, silenosSpear, knowledge, cancelled); }
			if (swampZone) { return AcademySwampNpcZone068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (rune) { return AcademyInventoryRunes068.measure(scene, recipe, skill, itemId, knowledge, cancelled); }
			if (groundHerb != 0) { return AcademyGroundHerb068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (maguen != null) { return AcademyMaguen068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (recipe.setup() != null && recipe.setup().fieldPull() != null)
			{ return AcademySocialPull068.measure(scene, recipe, knowledge, cancelled); }
			if (raidPairRecovery) { return AcademyRaidPairRecovery068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (recipe.setup() != null && recipe.setup().pairedRaid())
			{ return AcademyRaidPair068.measure(scene, recipe, knowledge, cancelled); }
			if (AcademyPrimevalFeeding068.supports(recipe.setup()))
			{ return AcademyPrimevalFeeding068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (npcCast && recipe.setup().npcCast().beastTraining() != null)
			{ return AcademyTamedBeasts068.measure(scene, recipe, skill, cancelled); }
			if (AcademyRaidVictoryZone068.admits(recipe.setup(), skill))
			{ return AcademyRaidVictoryZone068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (AcademyNaiaSporeZone068.admits(recipe.setup()))
			{ return AcademyNaiaSporeZone068.measure(scene, recipe, skill, knowledge, cancelled); }
			final var sepulcher = AcademySepulcherHazard068.source(recipe.setup());
			if (sepulcher != null)
			{ return AcademySepulcherHazard068.measure(scene, recipe, skill, sepulcher, knowledge, cancelled); }
			if (npcCast) { return AcademyNpcScenario068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (petMeal != null) { return AcademyPetFood068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (petCall != null) { return AcademyPetCall068.measure(scene, recipe, skill, knowledge, cancelled); }
			if (delayedRevival)
			{
				final var patient = scene.left().get(revival.delayedTarget());
				if (skill.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF && patient != scene.left().getFirst())
				{ return refused("EXACT_DEATH_REVIVAL_SELF"); }
				return measure(scene, recipe, skill, target(skill), 0, false, knowledge, cancelled, patient);
			}
			if (revival != null) { return AcademyRevival068.measure(scene, recipe, skill, itemId, knowledge, cancelled); }
			awaitPreparedFormRank(scene.left().getFirst(), recipe, skill, cancelled);
			if (npcSupport != null) { return AcademyNpcSupport068.measure(scene, recipe, skill, knowledge, cancelled, capturePreparationRefusal); }
			if (trapCast != null)
			{
				final var trap = prepareOpponentTrap(scene, recipe, trapCast, cancelled);
				return measure(scene, recipe, skill, target(skill), 0, false, knowledge, cancelled, trap);
			}
			if (reagentCast != null) { return consumeProducedReagent(scene, recipe, skill, reagentCast, knowledge, cancelled); }
			final var summoned = scene.left().getFirst().getSummon();
			if (pinnedPet > 0 && (summoned == null || !summoned.isPet() || summoned.asPet().getControlItem().getId() != pinnedPet)
				|| summoning != null && (!(summoned instanceof org.l2jmobius.gameserver.model.actor.instance.Servitor servitor)
					|| servitor.getReferenceSkill() != summoning.getId() || servitor.getReferenceSkillRank() != summoning.getLevel())) { return refused("LINKED_SOURCE_UNAVAILABLE"); }
			return measure(scene, recipe, skill, target(skill), itemId, !link.isEmpty(), knowledge, cancelled, null, passiveForecast,
				capturePreparationRefusal);
		}
		catch (AcademyActors.Unsupported refusal)
		{
			if (refusal.getSuppressed().length != 0) { throw refusal; }
			if (capturePreparationRefusal && refusal.beforeEvent())
			{
				return new AcademyCampaign.Result("UNSUPPORTED_" + refusal.getMessage().split(":", 2)[0], List.of(), 0, 0, 0,
					Map.of(AcademyInitialEvidence072.EVENT_NOT_REACHED, 1d));
			}
			return refused(refusal.getMessage().split(":", 2)[0]);
		}
	}

	private static boolean guideCubic(AcademyCampaign.Recipe recipe, Skill skill)
	{
		return recipe.setup() != null && recipe.setup().supportGrant() != null
			&& skill != null && skill.getId() == NpcSupportMagic.LIFE_CUBIC && skill.getLevel() == 1;
	}

	private static Trap prepareOpponentTrap(AcademyActors scene, AcademyCampaign.Recipe recipe, AcademyScenarioSpec.TrapCast step,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var owner = scene.right().get(step.owner());
		final Skill rank = SkillData.getInstance().getExactSkill(step.id(), step.rank());
		if (rank == null || AcademyTactics.trainingSkill(owner, step.id()) != rank || target(rank) != Target.SELF || !safeCast(rank)
			|| AcademyMechanics.bindings(rank).stream().noneMatch(binding -> binding.handler().equals("SummonTrap"))
			|| owner.getTrap() != null || scene.left().stream().anyMatch(c -> c.isInsideRadius2D(owner, 150))
			|| !prepareResource(owner, rank, recipe.durationSeconds(), cancelled)
			|| !rank.checkCondition(owner, owner, false, false) || !owner.checkDoCastConditions(rank)
			|| !rank.getTargetList(owner, false, owner).equals(List.of(owner)))
		{ throw new AcademyActors.Unsupported("EXACT_HOSTILE_TRAP_PRODUCER"); }
		final boolean[] dispatched = { false };
		PlayerNativeWork.run(owner, "ACADEMY_HOSTILE_TRAP", () ->
		{
			owner.setTarget(owner);
			dispatched[0] = owner.useMagic(rank, false, false);
		});
		if (!dispatched[0]) { throw new AcademyActors.Unsupported("EXACT_HOSTILE_TRAP_DISPATCH"); }
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		while ((owner.getTrap() == null || castingStatus(owner)) && System.nanoTime() < until)
		{ checkStop(cancelled); Thread.sleep(20); }
		final Trap trap = owner.getTrap();
		if (!scene.contains(trap) || trap.isTriggered() || castingStatus(owner))
		{ throw new AcademyActors.Unsupported("EXACT_HOSTILE_TRAP_NOT_OBSERVED"); }
		return trap;
	}

	private static AcademyCampaign.Result consumeProducedReagent(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill consumer,
		AcademyScenarioSpec.ReagentCast step, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final Skill producer = SkillData.getInstance().getExactSkill(step.id(), step.rank());
		final var grant = AcademyMechanics.reagentGrant(producer);
		final Player actor = scene.left().getFirst();
		final var inventory = actor.getInventory();
		if (grant == null || AcademyTactics.trainingSkill(actor, step.id()) != producer || consumer.getItemConsumeId() != grant.id()
			|| consumer.getItemConsumeCount() <= 0 || consumer.getItemConsumeCount() > grant.count()
			|| inventory.getInventoryItemCount(grant.id(), -1) != 0) { return refused("EXACT_REAGENT_SOURCE_OR_STOCK"); }
		final var prepared = measure(scene, recipe, producer, Target.SELF, null, cancelled);
		if (!prepared.outcome().equals("MEASURED") || inventory.getInventoryItemCount(grant.id(), -1) != grant.count()
			|| prepared.atoms().stream().noneMatch(atom -> atom.operation().equals("REAGENT_" + grant.id() + "_GRANTED")
				&& atom.before() == 0 && atom.after() == grant.count())) { return refused("NATIVE_REAGENT_NOT_PRODUCED"); }
		// Deadly Roulette has a native crossbow and at-most-ten-percent HP condition.
		if (consumer.getId() == 510) { actor.setCurrentHp(actor.getMaxHp() * .07); }
		final var result = measure(scene, recipe, consumer, target(consumer), knowledge, cancelled);
		if (!result.outcome().equals("MEASURED")) { return result; }
		final long remaining = grant.count() - consumer.getItemConsumeCount();
		if (inventory.getInventoryItemCount(grant.id(), -1) != remaining
			|| result.atoms().stream().noneMatch(atom -> atom.operation().equals("ITEM_COST_" + grant.id())
				&& atom.before() == grant.count() && atom.after() == remaining)) { return refused("NATIVE_REAGENT_NOT_CONSUMED"); }
		// Each component result is pinned to one opening rank. Persist validated preparation separately from combat atoms.
		final var metrics = new TreeMap<>(result.metrics());
		metrics.put("reagentProducerSkill", (double) step.id());
		metrics.put("reagentProducerRank", (double) step.rank());
		metrics.put("reagentProducedItem", (double) grant.id());
		metrics.put("reagentProducedCount", (double) grant.count());
		return new AcademyCampaign.Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
			prepared.elapsedMillis() + result.elapsedMillis(), metrics, result.opening(), result.atoms(), result.recipients());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Target selector,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		return measure(scene, recipe, skill, selector, 0, false, knowledge, cancelled);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Target selector,
		int itemId, boolean pinnedLink, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		return measure(scene, recipe, skill, selector, itemId, pinnedLink, knowledge, cancelled, null);
	}

	static AcademyCampaign.Result measureRevival(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Creature corpse,
		int itemId, AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		return measure(scene, recipe, skill, Target.DEAD_ALLY, itemId, false, knowledge, cancelled, corpse);
	}

	private static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Target selector,
		int itemId, boolean pinnedLink, AcademyKnowledge knowledge, BooleanSupplier cancelled, Creature preparedTarget) throws InterruptedException
	{
		return measure(scene, recipe, skill, selector, itemId, pinnedLink, knowledge, cancelled, preparedTarget, null);
	}

	private static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Target selector,
		int itemId, boolean pinnedLink, AcademyKnowledge knowledge, BooleanSupplier cancelled, Creature preparedTarget,
		AcademyPassiveExact072.Prediction passiveForecast) throws InterruptedException
	{
		return measure(scene, recipe, skill, selector, itemId, pinnedLink, knowledge, cancelled, preparedTarget, passiveForecast, false);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Target selector,
		int itemId, boolean pinnedLink, AcademyKnowledge knowledge, BooleanSupplier cancelled, Creature preparedTarget,
		AcademyPassiveExact072.Prediction passiveForecast, boolean initialCurriculum) throws InterruptedException
	{
		return measure(scene, recipe, skill, selector, itemId, pinnedLink, knowledge, cancelled, preparedTarget, passiveForecast,
			initialCurriculum, false);
	}

	private static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill skill, Target selector,
		int itemId, boolean pinnedLink, AcademyKnowledge knowledge, BooleanSupplier cancelled, Creature preparedTarget,
		AcademyPassiveExact072.Prediction passiveForecast, boolean initialCurriculum, boolean rollKernel) throws InterruptedException
	{
		checkStop(cancelled);
		final Trap counterTarget = preparedTarget instanceof Trap trap ? trap : null;
		final boolean delayedRevival = recipe.setup() != null && recipe.setup().revival() != null && recipe.setup().revival().delayed();
		if (skill != null && skill.getTrapCounter() != null && counterTarget == null) { return refused("EXACT_TRAP_SETUP_REQUIRED"); }
		final Player actor = scene.left().getFirst();
		final boolean guideCubic = guideCubic(recipe, skill);
		final var item = itemId > 0 ? org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066.prepare(actor, itemId, skill) : null;
		final var option = itemId == 0 && !pinnedLink && recipe.setup() != null
			? AcademyEquipment066.optionGrant(recipe.setup().left().getFirst().gear(), skill) : null;
		final var equippedSet = itemId == 0 && !pinnedLink && recipe.setup() != null
			? AcademyEquipment066.setGrant(recipe.setup().left().getFirst().gear(), skill) : null;
		final var itemRank = itemId == 0 && !pinnedLink && recipe.setup() != null
			? AcademyEquipment066.itemGrant(recipe.setup().left().getFirst().gear(), skill) : null;
		final var provider = itemRank == null ? null : itemRank.item(actor);
		if (option != null && (option.item(actor) == null || actor.getKnownSkill(skill.getId()) != skill))
		{ return refused("NATIVE_EQUIPPED_OPTION_RANK_ABSENT"); }
		if (equippedSet != null && (!equippedSet.active(actor) || actor.getKnownSkill(skill.getId()) != skill))
		{ return refused("NATIVE_EQUIPPED_SET_RANK_ABSENT"); }
		if (itemRank != null && (provider == null || actor.getKnownSkill(skill.getId()) != skill))
		{ return refused("NATIVE_EQUIPPED_ITEM_RANK_ABSENT"); }
		final var equipmentBefore = option != null || equippedSet != null || itemRank != null
			? AcademyStockEquipment072.snapshot(actor, recipe, skill) : null;
		final Summon linked = item == null && (pinnedLink || skill != null && AcademyTactics.trainingSkill(actor, skill.getId()) != skill)
			&& AcademyTactics.legalLinkedRank(actor, actor.getSummon(), skill) ? actor.getSummon() : null;
		if (pinnedLink && linked == null) { return refused("LINKED_COMMAND_REFUSED"); }
		final Creature source = linked == null ? actor : linked;
		final boolean channel = skill != null && skill.isChanneling() && skill.getChannelingSkillId() > 0;
		if (channel && (source != actor || item != null || !nativeChannel(skill))) { return refused("NATIVE_CHANNEL_OWNER_OR_CHILD"); }
		final List<? extends Creature> enemies = scene.right().isEmpty() ? scene.monsters() : scene.right();
		final Creature enemy = enemies.getFirst();
		final var elementScroll = item == null ? null : AcademyElementScroll068.prepare(actor, enemies, skill, itemId);
		final Creature target = preparedTarget != null ? preparedTarget : switch (selector)
		{
			case SELF -> source;
			case ALLY -> scene.left().size() == 1 ? actor : scene.left().get(1);
			case DEAD_ALLY -> scene.left().size() == 1 ? null : scene.left().get(1);
			case OWN_SUMMON -> linked != null && skill.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.OWNER_PET ? actor : actor.getSummon();
			case ENEMY_SUMMON -> enemy instanceof Player p ? p.getSummon() : null;
			case ENEMY, DEAD_ENEMY, GROUND -> enemy;
		};
		if (target == null || !scene.contains(target)) { return refused("REQUIRED_NATIVE_RECIPIENT"); }
		if (!guideCubic && item == null && linked == null && skill != null && AcademyTactics.trainingSkill(actor, skill.getId()) != skill && (!skill.isPassive() || actor.getKnownSkill(skill.getId()) != skill))
		{
			final String reason = org.l2jmobius.gameserver.phantoms.player.AcademyAcquisition066.prepare(actor, skill);
			if (!reason.isEmpty()) { return refused(reason); }
			if (AcademyTactics.trainingSkill(actor, skill.getId()) != skill && (!skill.isPassive() || actor.getKnownSkill(skill.getId()) != skill))
			{ return refused("EXACT_RANK_NOT_ACQUIRED"); }
		}
		final var bindings = skill == null ? List.<AcademyMechanics.Binding>of() : AcademyMechanics.bindings(skill);
		final var spoilRoute = initialCurriculum && linked == null && itemId == 0
			? AcademyInitialPrivateDispatch072.stockSpoilRoute(recipe, skill) : null;
		final boolean observeSpoil = spoilRoute == AcademyInitialPrivateDispatch072.Route.STOCK_SPOIL;
		final boolean inactiveSpoil = spoilRoute == AcademyInitialPrivateDispatch072.Route.STOCK_SPOIL_NO_MONSTER;
		final var callRoute = initialCurriculum && linked == null && itemId == 0
			? AcademyInitialPrivateDispatch072.callRoute(recipe, skill) : null;
		final Player friend = callRoute == AcademyInitialPrivateDispatch072.Route.CALL_FRIEND_REQUEST ? target.asPlayer() : null;
		if (callRoute == AcademyInitialPrivateDispatch072.Route.CALL_FRIEND_REQUEST
			&& (friend == null || friend == actor || !scene.left().contains(friend) || !AcademyEffectTrace.privateOwner(friend)
				|| !actor.isInParty() || actor.getParty() != friend.getParty() || friend.getScript(SummonRequestHolder.class) != null
				|| !PlayerNativeWork.transientInventory(actor) || !PlayerNativeWork.transientInventory(friend)))
		{ return refused("EXACT_OWNED_SUMMON_REQUEST"); }
		if (callRoute == AcademyInitialPrivateDispatch072.Route.EMPTY_PARTY_CALL && (target != actor || actor.isInParty()))
		{ return refused("EXACT_SOLO_PARTY_CALL"); }
		final var transaction = initialCurriculum && linked == null && itemId == 0 && AcademyInitialInventory072.enabled()
			&& PlayerNativeWork.transientInventory(actor)
			? AcademyInitialInventory072.transaction(recipe, skill) : null;
		final String privateHandler = callRoute != null ? friend == null ? callRoute.inactiveBinding : callRoute.binding
			: observeSpoil || inactiveSpoil ? "Spoil" : transaction == null ? "" : transaction.handler;
		if (skill != null && (skill.isGMSkill() || bindings.stream().anyMatch(binding -> !binding.researchable()
			&& !binding.handler().equals(privateHandler))))
		{ return refused("OUTSIDE_PRIVATE_DOMAIN"); }
		final boolean summonsTrap = bindings.stream().anyMatch(b -> b.handler().equals("SummonTrap"));
		final CubicMode cubicMode = guideCubic ? CubicMode.HEAL : recipe.setup() == null ? null : recipe.setup().cubicMode();
		final int cubicId = cubicMode == null ? 0 : cubicId(skill);
		Player healRecipient = null;
		if (cubicMode != null)
		{
			if (cubicId <= 0 || item != null || linked != null) { return refused("EXACT_CUBIC_SUMMONER"); }
			if (cubicMode == CubicMode.HEAL)
			{
				healRecipient = scene.left().size() == 1 ? actor : scene.left().get(1);
				healRecipient.setCurrentHp(healRecipient.getMaxHp() * .25);
			}
			if (cubicMode == CubicMode.CURE && (!Cubic.curesDebuffs(cubicId) || actor.getEffectList().getDebuffs().stream()
				.noneMatch(info -> info.isInUse() && info.getSkill().canBeDispeled())))
			{ return refused("EXACT_CUBIC_CURABLE_STATUS"); }
		}
		final int cubicPatient = healRecipient == null ? 0 : healRecipient.getObjectId();
		final boolean bareSlot = AcademyMechanics.bareAbnormalSlot(skill);
		if (skill != null && !skill.isPassive() && !safeCast(skill, true, privateHandler)
			&& !(bareSlot && admittedSlotTarget(skill)))
		{ return refused("REQUIRES_SPECIALIZED_NATIVE_LIFECYCLE"); }
		final var talisman = linked == null && item == null ? AcademyTactics.equippedTalisman(actor, skill) : null;
		if (talisman != null) { AcademyEquipment066.awaitTalisman(actor, skill, cancelled); }
		else if (provider != null && skill.isActive() && provider.getEquipReuseDelay() > 0)
		{ AcademyEquipment066.awaitItemSkill(actor, provider, skill, cancelled); }
		if (linked == null && skill != null && !recipe.loadout().equals("depleted")
			&& !prepareResource(actor, skill, recipe.durationSeconds(), cancelled)) { return refused("NATIVE_CHARGE_SETUP"); }
		if (linked == null && !prepareReceivedCondition(scene, actor, target, skill, recipe.durationSeconds(), cancelled))
		{ return refused("NATIVE_RECEIVED_CONDITION"); }
		if (requiresRecipientStatus(bindings)
			&& !AcademyPailakaSilenos068.preparedStorm(recipe.setup(), actor, skill)
			&& !hasPreparedStatus(scene, recipe, target))
		{
			final boolean offensive = AcademyActors.opponents(actor, target);
			final Creature supplier = offensive ? target : enemy;
			if (!prepareStatus(scene, supplier, target, !offensive, recipe.durationSeconds(), cancelled)) { return refused("NATIVE_STATUS_SETUP"); }
		}
		if (bindings.stream().anyMatch(b -> b.handler().equals("TargetCancel")) && selector == Target.ENEMY)
		{ announcedCast(scene, enemy, actor, cancelled); }
		if (transaction != null && transaction.sweep())
		{
			final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
			if (!(target instanceof Monster monster) || !AcademyInitialInventory072.prepareSweep(actor, monster, end, cancelled))
			{ return refused("NATIVE_INVENTORY_CLAIM_NOT_PREPARED"); }
		}
		else if (preparedTarget == null && (selector == Target.DEAD_ALLY || selector == Target.DEAD_ENEMY))
		{
			final Creature killer = selector == Target.DEAD_ALLY ? enemy : actor;
			PlayerNativeWork.run(actor, "ACADEMY_CORPSE_SETUP", () -> target.doDie(killer));
			if (!target.isDead()) { return refused("CORPSE_NOT_OBSERVED"); }
		}
		if (selector == Target.GROUND) { actor.setCurrentSkillWorldPosition(target.getLocation()); }
		final boolean groupRecovery = skill != null && (skill.getTargetType() == TargetType.PARTY
			|| item != null && skill.isStatic() && selector == Target.SELF && skill.getTargetType() == TargetType.AREA_FRIENDLY);
		final List<? extends Creature> patients = groupRecovery ? scene.left() : List.of(target);
		final boolean absorb = bindings.stream().anyMatch(AcademyMechanics.Binding::absorbsFromAttack);
		final boolean absorbHp = bindings.stream().anyMatch(b -> b.statDependencies().contains("ABSORB_DAMAGE_PERCENT"));
		final boolean absorbMp = bindings.stream().anyMatch(b -> b.statDependencies().contains("ABSORB_MANA_DAMAGE_PERCENT"));
		final int resourceCeiling = skill != null && selector == Target.SELF ? skill.requiredResourceCeiling() : 0;
		for (var patient : patients)
		{
			if (patient == actor && resourceCeiling > 0)
			{
				final double depleted = resourceCeiling / 200d;
				patient.setCurrentHp(patient.getMaxHp() * depleted);
				patient.setCurrentMp(patient.getMaxMp() * depleted);
				patient.setCurrentCp(patient.getMaxCp() * depleted);
				continue;
			}
			if (bindings.stream().anyMatch(b -> b.mechanism() == AcademyMechanics.Mechanism.HEAL || b.mechanism() == AcademyMechanics.Mechanism.PERIODIC_HEAL))
			{ patient.setCurrentHp(patient.getMaxHp() * .35); }
			else if (absorbHp) { patient.setCurrentHp(patient.getMaxRecoverableHp() * .65); }
			if (bindings.stream().anyMatch(b -> b.observation() == AcademyMechanics.Observation.MP && !skill.hasNegativeEffect()))
			{ patient.setCurrentMp(patient.getMaxMp() * .45); }
			else if (absorbMp) { patient.setCurrentMp(patient.getMaxRecoverableMp() * .65); }
			if (bindings.stream().anyMatch(b -> b.observation() == AcademyMechanics.Observation.CP && !skill.hasNegativeEffect()))
			{ patient.setCurrentCp(patient.getMaxCp() * .4); }
		}
		actor.setTarget(target);
		if (linked != null) { linked.setTarget(target); }
		if (linked != null && skill == null && linked != target)
		{
			final int reach = linked.getPhysicalAttackRange() + linked.getTemplate().getCollisionRadius() + target.getTemplate().getCollisionRadius();
			if (!linked.isInsideRadius2D(target, reach))
			{
				final var destination = target.getLocation();
				if (!org.l2jmobius.gameserver.phantoms.player.AcademyActions.arenaPath(linked, destination)) { return refused("LINKED_APPROACH_PATH"); }
				PlayerNativeWork.run(actor, "ACADEMY_LINKED_APPROACH", () ->
				{
					linked.setFollowStatus(false);
					linked.getAI().setIntention(Intention.MOVE_TO, destination);
				});
				final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.min(4, recipe.durationSeconds()));
				while (!linked.isInsideRadius2D(target, reach) && System.nanoTime() < until) { checkStop(cancelled); Thread.sleep(20); }
				linked.stopMove(null);
				if (!linked.isInsideRadius2D(target, reach)) { return refused("LINKED_APPROACH_UNREACHED"); }
			}
		}
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), enemies, recipe.setup());
		// A friend request uses stock remote reach. Its scoped trial keys the initiating owner and attributes the actual recipient separately.
		final Creature contextTarget = friend != null || transaction != null && transaction.sweep() && skill.getTargetType() == TargetType.AURA_CORPSE_MOB
			? actor : target;
		final String key = guideCubic ? AcademyTactics.npcLifeCubicComponentKey(actor, skill, recipe.setup().supportGrant().route())
			: item != null ? AcademyTactics.itemComponentKey(actor, target, skill, itemId)
			: linked == null ? AcademyTactics.componentKey(actor, contextTarget, skill) : AcademyTactics.componentKey(actor, linked, target, skill);
		if (key.isEmpty()) { return refused("PRIMITIVE_CONTEXT_UNAVAILABLE"); }
		final String area = AcademyKnowledge.areaContext(key, scene.left().size(), enemies.size());
		// A primitive uses the unmodified stock cast. Frozen rows are read only to calibrate the observed outcome.
		final var opening = new AcademyCampaign.Opening(key, initial, skill == null ? 0 : skill.getId(), -1, false, false);
		final long start = System.nanoTime();
		final var metrics = new TreeMap<String, Double>();
		if (item != null && AcademySeedInfinity068.itemRank(itemId, skill.getId(), skill.getLevel()))
		{
			final var world = InstanceManager.getInstance().getPlayerWorld(actor);
			if (world != null && world.getInstanceId() == scene.instanceId())
			{ metrics.put("nativeSeedInstanceTemplate", (double) world.getTemplateId()); }
		}
		AcademyMagicResistance068.observe(metrics, source, target, skill);
		final double stockMp = item == null && linked == null ? AcademyTactics.stockCastMp(actor, target, skill, key) : 0;
		if (stockMp > 0)
		{
			metrics.put("primitiveStockCastMp", stockMp);
			AcademyOwnerMp072.capture(metrics, actor, skill, stockMp);
		}
		if (knowledge != null)
		{
			for (var estimate : knowledge.components(key))
			{ metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
			for (var estimate : knowledge.components(area))
			{ metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
			if (stockMp > 0)
			{
				for (var estimate : knowledge.components(AcademyTactics.castMpContext(skill)))
				{ metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d); }
			}
		}
		metrics.put("primitiveTargetId", (double)target.getObjectId());
		metrics.put("primitiveSourceId", (double)source.getObjectId());
		metrics.put("primitiveOwnerId", (double)actor.getObjectId());
		metrics.put("primitiveOpeningDistance", actor.calculateDistance2D(enemy));
		if (skill == null && item == null && Boolean.getBoolean("phantom.academy.basicAudit"))
		{
			final var attackSource = linked == null ? AcademyInitialEffectOutcome072.AttackSource.PLAYER : AcademyInitialEffectOutcome072.AttackSource.LINKED;
			final var family = source.getAttackType();
			metrics.put("primitiveAttackOrder072", (double) attackSource.launchShape(source, family).ordinal());
			if (family != null) { metrics.put("primitiveAttackType072", (double) family.ordinal()); }
		}
		if (actor.getActiveWeaponItem() != null) { metrics.put("primitiveWeaponFamily", (double) actor.getActiveWeaponItem().getItemType().ordinal()); }
		if (linked != null)
		{
			metrics.put("primitiveLinkedNpc", (double)linked.getId());
			metrics.put("primitiveLinkedLevel", (double)linked.getLevel());
			if (linked.isPet()) { metrics.put("primitivePetControl", (double)linked.asPet().getControlItem().getId()); }
			else if (linked instanceof org.l2jmobius.gameserver.model.actor.instance.Servitor servitor)
			{
				metrics.put("primitiveSummoningSkill", (double)servitor.getReferenceSkill());
				metrics.put("primitiveSummoningRank", (double)servitor.getReferenceSkillRank());
			}
		}
		metrics.put("primitiveInstanceId", (double)actor.getInstanceId());
		if (actor.getNativeWorkOwner().epoch() < (1L << 53)) { metrics.put("primitiveOwnerEpoch", (double)actor.getNativeWorkOwner().epoch()); }
		metrics.put("nativePartyMembers", (double) (actor.getParty() == null ? 1 : actor.getParty().getMembers().size()));
		metrics.put("nativeEnemyRoster", (double) enemies.size());
		metrics.put("nativePetLinked", actor.hasSummon() && scene.contains(actor.getSummon()) ? 1d : 0d);
		List<AcademyEffectTrace.Atom> atoms;
		Map<String, Double> castTiming = Map.of();
		final Map<String, Double> buffStatForecasts = new TreeMap<>();
		double stockRoll = -1;
		String passiveMetric = "";
		final var recipients = new TreeMap<Integer, AcademyCampaign.Recipient>();
		final var roster = new HashSet<Creature>();
		roster.addAll(scene.left()); roster.addAll(enemies);
		if (counterTarget != null) { roster.add(counterTarget); }
		for (var member : Set.copyOf(roster))
		{
			if (member instanceof Player p && p.hasSummon() && scene.contains(p.getSummon())) { roster.add(p.getSummon()); }
		}
		// Bind identities before the cast, while even recipients that may die or despawn still belong to this scene.
		for (var member : roster)
		{
			if (member == actor || member == source || member == target || !scene.contains(member)) { continue; }
			if (AcademyActors.opponents(actor, member)) { recipients.put(member.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ENEMY); }
			else
			{
				final var ally = member instanceof Summon summon ? summon.getOwner() : member.asPlayer();
				if (ally != null && AcademyActors.allies(actor, ally)) { recipients.put(member.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ALLY); }
			}
		}
		if (skill != null && skill.isPassive())
		{
			final boolean reactive = absorb || bindings.stream().anyMatch(b -> b.mechanism() == AcademyMechanics.Mechanism.PROC
				|| b.mechanism() == AcademyMechanics.Mechanism.REFLECT || b.mechanism() == AcademyMechanics.Mechanism.TRANSFER_DAMAGE);
			final Creature setOpponent = equippedSet == null && itemRank == null ? null : enemy;
			if (!reactive)
			{
				final var observation = passive(actor, recipe, skill, null, option != null, setOpponent, passiveForecast);
				atoms = observation.atoms();
				passiveMetric = observation.stockMetric();
			}
			else
			{
				for (var b : bindings)
				{
					if (b.mechanism() != AcademyMechanics.Mechanism.PROC) { continue; }
					if (skill.getEffects(b.scope()).stream().filter(e -> AcademyMechanics.ordinalOf(skill, b.scope(), e) == b.ordinal())
						.flatMap(e -> e.getReferencedSkills().stream()).anyMatch(ref -> ref.getSkill() == null || ref.getSkill().getLevel() != ref.getSkillLevel()
							|| !AcademyMechanics.safeForPrivateDispatch(ref.getSkill()))) { return refused("PASSIVE_CHILD_DOMAIN"); }
				}
				try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, actor, skill, roster,
					org.l2jmobius.gameserver.phantoms.player.AcademyActions::arenaPath))
				{
					final var values = new ArrayList<>(passive(actor, recipe, skill, trace, option != null, setOpponent, null).atoms());
					pressure(actor, enemy, skill, bindings, roster);
					final long until = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
					while (System.nanoTime() < until && !enemy.isDead() && !actor.isDead() && !reactionObserved(trace.atoms(), absorb))
					{ checkStop(cancelled); Thread.sleep(20); }
					values.addAll(trace.atoms());
					atoms = List.copyOf(values);
				}
			}
		}
		else
		{
			if (!GeoEngine.getInstance().canSeeTarget(source, target)) { return refused("NATIVE_LOS"); }
			if (skill == null && (!AcademyActors.opponents(actor, target) || !target.isAutoAttackable(source)
				|| linked != null && !linked.canAttack(false))) { return refused("NATIVE_ATTACK_TARGET"); }
			final List<WorldObject> selected = skill == null ? List.of(target) : skill.getTargetList(source, false, target);
			if (selected.isEmpty() || counterTarget != null && !selected.contains(counterTarget)
				|| selected.stream().anyMatch(o -> !roster.contains(o))) { return refused("NATIVE_TARGET_LIST"); }
			if (inactiveSpoil && selected.stream().anyMatch(WorldObject::isMonster)) { return refused("EXACT_PRIVATE_SPOIL_RECIPIENT"); }
			if (observeSpoil && selected.stream().anyMatch(object -> !(object instanceof Monster monster) || monster.isAlikeDead()))
			{ return refused("EXACT_PRIVATE_SPOIL_RECIPIENT"); }
			final var conversion = transaction == AcademyInitialInventory072.Transaction.CONVERSION
				? AcademyInitialInventory072.OpeningWeapon.capture(actor) : null;
			final var claim = transaction != null && transaction.sweep() && target instanceof Monster monster
				? AcademyInitialInventory072.SweepClaim.capture(monster, scene.left(), transaction) : null;
			if (transaction == AcademyInitialInventory072.Transaction.CONVERSION && conversion == null
				|| transaction != null && transaction.sweep() && (claim == null || !selected.equals(List.of(target))))
			{ return refused("NATIVE_INVENTORY_ADMISSION"); }
			if (skill != null && (source.isSkillDisabled(skill) || linked == null && skill.blockedByStockEquipment(actor) || !source.checkDoCastConditions(skill)
				|| !skill.checkCondition(source, target, false, false))) { return refused("NATIVE_CAST_CONDITION"); }
			final Creature primary = skill == null ? target : switch (skill.getTargetType())
			{
				case AURA, AURA_CORPSE_MOB, FRONT_AURA, BEHIND_AURA, GROUND, AURA_FRIENDLY -> source;
				case AREA_SUMMON -> actor.getSummon();
				default -> selected.getFirst().asCreature();
			};
			if (initialCurriculum && source == actor && item == null && primary == target)
			{
				final var destination = AcademyStockLocalTransition072.flight(actor, target, skill);
				if (destination != null) { metrics.put(AcademyStockLocalTransition072.FLIGHT_DISTANCE, source.calculateDistance3D(destination)); }
			}
			final var swing = initialCurriculum && skill == null && linked == null && item == null
				&& AcademyInitialEffectOutcome072.playerOpening(recipe.setup()) && Boolean.getBoolean("phantom.academy.basicAudit")
				? AcademyInitialEffectOutcome072.prepare(actor, target) : null;
			try (var audit = swing == null ? null : AcademyInitialEffectOutcome072.requestAudit();
				var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), source, primary, skill, roster,
				org.l2jmobius.gameserver.phantoms.player.AcademyActions::arenaPath))
			{
				final long until = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
				trace.observeEquipmentEndsUntil(until);
				final var supplies = exactCombatSupplies(recipe, actor, linked, skill);
				final boolean[] issued = { false };
				final long itemCount = item == null ? 0 : actor.getInventory().getInventoryItemCount(itemId, -1);
				final long reagentBefore = delayedRevival && skill.getItemConsumeId() > 0
					? actor.getInventory().getInventoryItemCount(skill.getItemConsumeId(), -1) : 0;
				final var clock = item == null && linked == null && !guideCubic ? AcademyMechanisticModel.castTiming(actor, skill)
					: java.util.Optional.<AcademyCastTiming072.Forecast>empty();
				final boolean scopedRoll = initialCurriculum && item == null && linked == null && !guideCubic
					&& (selected.equals(List.of(target)) || observeSpoil && primary == target);
				if (rollKernel)
				{
					throw new KernelDraw(scopedRoll ? AcademyInitialRoll072.kernel(actor, target, skill)
						: new AcademyInitialRoll072.KernelObservation(null, "OUTSIDE_RESOLVED_TARGET"));
				}
				if (scopedRoll)
				{
					stockRoll = AcademyInitialRoll072.forecast(actor, target, skill).orElse(-1);
				}
				PlayerNativeWork.run(actor, "ACADEMY_PRIMITIVE", () ->
				{
					if (item != null) { issued[0] = org.l2jmobius.gameserver.phantoms.player.AcademyConsumables066.use(actor, item); }
					else if (guideCubic)
					{
						NpcSupportMagic.castLifeCubic(actor);
						issued[0] = true;
					}
					else if (skill == null)
					{
						if (linked == null) { actor.getAI().setIntention(Intention.ATTACK, target); }
						else { linked.doSummonAttack(target); }
						issued[0] = source.isAttackingNow() || source.getAI().getAttackTarget() == target || trace.impact().settlement() != null;
					}
					else { issued[0] = linked == null ? actor.useMagic(skill, false, false) : linked.useMagic(skill, false, false); }
				});
				if (!issued[0]) { return refused("NATIVE_DISPATCH_REFUSED"); }
				if (initialCurriculum && !guideCubic)
				{
					AcademyStockDispatch072.observe(metrics, recipe.setup(), skill, itemId, item != null, linked != null, pinnedLink);
				}
				final boolean periodic = bindings.stream().anyMatch(b -> b.mechanism().name().contains("PERIODIC"));
				final int endSeconds = endObservationSeconds(skill);
				final boolean waitForEnd = endSeconds > 0 && endSeconds <= recipe.durationSeconds();
				final boolean reactive = absorb || bindings.stream().anyMatch(b -> b.mechanism() == AcademyMechanics.Mechanism.PROC
					|| b.mechanism() == AcademyMechanics.Mechanism.REFLECT || b.mechanism() == AcademyMechanics.Mechanism.TRANSFER_DAMAGE
					|| b.handler().equals("SummonCubic")) || summonsTrap;
				final var receivedChainEnd = reactive ? receivedChainEnd(skill) : null;
				boolean pressure = false;
				while (System.nanoTime() < until)
				{
					checkStop(cancelled);
					if (claim != null && trace.primaryCastFinished() && claim.settled()) { break; }
					if (callRoute != null && trace.primaryCastFinished() && !castingStatus(source)) { break; }
					if (delayedRevival && trace.primaryCastFinished() && !castingStatus(source)) { break; }
					if (talisman != null)
					{
						final var observed = trace.atoms();
						final String prefix = "TALISMAN_" + talisman.getId() + "_MANA_";
						if (observed.stream().anyMatch(a -> a.operation().equals(prefix + "INSUFFICIENT")))
						{ return refused("NATIVE_TALISMAN_MANA_INSUFFICIENT"); }
						if (!talisman.isEquipped() && !castingStatus(source) && observed.stream().anyMatch(a ->
							a.operation().equals(prefix + "COST") && a.after() == 0)) { break; }
					}
					if (channel && trace.completedChannelAtoms().stream().anyMatch(AcademyScenario066::channelWrite)) { break; }
					if (trace.impact().settlement() != null)
					{
						if (reactive && !pressure && !enemy.isDead() && !actor.isAttackingOrCastingNow())
						{
							pressure = true;
							if (cubicMode == null) { pressure(target == enemy ? actor : target, enemy, skill, bindings, roster); }
							else if (cubicId != Cubic.LIFE_CUBIC) { startCubicCombat(trace.cubicOwners(), enemy); }
						}
						final var observed = trace.atoms();
						final boolean reacted = cubicMode == null ? reactionObserved(observed, absorb, receivedChainEnd)
							: cubicObserved(trace, observed, cubicMode, cubicPatient);
						final boolean shortStatus = observed.stream().anyMatch(a -> a.operation().equals("DURATION_SECONDS") && a.after() + 1 < recipe.durationSeconds());
						if (!delayedRevival && !channel && !trace.secondaryHitsPending() && !trace.equipmentEndPending() && (!reactive || reacted)
							&& (!waitForEnd || trace.primaryCastFinished() && !trace.endPending())
							&& (!periodic || observed.stream().anyMatch(a -> a.phase().equals("TICK") || a.operation().equals("CONTINUOUS_RESIST")))
							&& (!shortStatus || observed.stream().anyMatch(a -> a.operation().equals("STATUS_EXPIRED")))) { break; }
					}
					Thread.sleep(20);
				}
				if (delayedRevival)
				{
					if (!trace.primaryCastFinished() || castingStatus(source) || System.nanoTime() >= until)
					{ return refused("NATIVE_DEATH_REVIVAL_CAST_TIMEOUT"); }
					final long paid = skill.getItemConsumeId() == 0 ? 0
						: reagentBefore - actor.getInventory().getInventoryItemCount(skill.getItemConsumeId(), -1);
					if (paid != skill.getItemConsumeCount()) { return refused("NATIVE_DEATH_REVIVAL_REAGENT"); }
					AcademyRevival068.afterDeath(scene, recipe, skill, actor, target.asPlayer(), enemy, trace, metrics);
				}
				if (channel)
				{
					source.abortCast();
					if (trace.completedChannelAtoms().stream().noneMatch(AcademyScenario066::channelWrite)) { return refused("NATIVE_CHANNEL_WITHOUT_EFFECT"); }
				}
				final var values = new ArrayList<>(channel ? trace.completedChannelAtoms() : trace.atoms());
				castTiming = AcademyCastTiming072.capture(clock, trace, actor, skill, values);
				if (AcademyActiveStat072.available()) { trace.copyBuffStatForecasts(buffStatForecasts); }
				if (AcademyContinuousGate072.fixedRank(skill)) { trace.copyContinuousGate(metrics); }
				if (trace.trapSourceId() > 0) { metrics.put("primitiveTrapSourceId", (double) trace.trapSourceId()); }
				if (cubicMode != null)
				{
					if (!cubicObserved(trace, values, cubicMode, cubicPatient))
					{ return refused("NATIVE_CUBIC_ACTION_NOT_OBSERVED"); }
					final var cubeOwners = trace.cubicOwners();
					for (int i = 0; i < cubeOwners.size(); i++)
					{ metrics.put("primitiveCubicOwner" + i, (double) cubeOwners.get(i).getObjectId()); }
				}
				if (item != null)
				{
					final long remaining = actor.getInventory().getInventoryItemCount(itemId, -1);
					if (remaining >= itemCount) { return refused("ITEM_DEBIT_NOT_OBSERVED"); }
					values.add(intrinsic(actor, actor, skill, "ItemUse", "DEBIT", "ITEM_" + itemId + "_COST", itemCount, remaining));
					if ("Elixir".equals(item.getEtcItem().getHandlerName()) && item.getSharedReuseGroup() >= 0)
					{
						final long reuse = actor.getReuseDelayOnGroup(item.getSharedReuseGroup());
						if (reuse > 0)
						{ values.add(intrinsic(actor, actor, skill, "ItemUse", "STATE", "ELIXIR_GROUP_REUSE_MS", 0, reuse)); }
					}
				}
				final var settlement = trace.impact().settlement();
				if (transaction != null)
				{
					final boolean castFinished = conversion != null ? settlement != null : trace.primaryCastFinished();
					if (!castFinished) { return refused("NATIVE_INVENTORY_CAST_UNFINISHED"); }
					if (!(conversion != null ? conversion.settled(actor) : claim.settled()))
					{ return refused("NATIVE_INVENTORY_UNSETTLED"); }
					final var binding = bindings.stream().filter(candidate -> candidate.scope() == EffectScope.GENERAL
						&& candidate.handler().equals(transaction.handler)).findFirst().orElseThrow();
					values.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
						target.getObjectId(), actor.getInstanceId(), skill.getId(), skill.getLevel(), binding.ordinal(), EffectScope.GENERAL.name(),
						transaction.handler, "SETTLED", transaction.operation, 0, 1));
				}
				if (Boolean.getBoolean("phantom.academy.impactNumericForecast"))
				{
					final var numeric = trace.numericImpactMetrics(settlement);
					if (metrics.size() + numeric.size() <= 64) { metrics.putAll(numeric); }
				}
				if (settlement == null)
				{
					values.removeIf(atom -> atom.phase().equals("TRIAL") && !(observeSpoil && trace.primaryCastFinished()
						&& atom.handler().equals("Spoil") && atom.operation().equals("INSTANT_RESIST")));
				}
				else
				{
					for (var supply : supplies)
					{
						final long after = actor.getInventory().getInventoryItemCount(supply.id(), -1);
						if (after < supply.before())
						{
							values.add(intrinsic(actor, actor, skill, "StockCombatSupply", "DEBIT",
								supply.category() + "_" + supply.id() + "_COST", supply.before(), after));
						}
					}
				}
				if (skill == null && settlement != null)
				{
					if (Boolean.getBoolean("phantom.academy.basicAudit"))
					{
						final var diagnostics = trace.impact().basicAuditMetrics();
						if (swing != null) { swing.record(metrics, diagnostics, actor, target); }
						else if (diagnostics.size() + metrics.size() <= 64) { metrics.putAll(diagnostics); }
					}
					if (settlement.outcome() == AcademyImpact.Outcome.EFFECT)
					{
						if (settlement.hp() > 0) { values.add(intrinsic(actor, source, target, null, "BasicAttack", "HIT", "HP_LOSS", 0, settlement.hp())); }
						if (linked != null && settlement.conditional() && !settlement.soulshot() && settlement.hp() > 0 && settlement.cp() == 0)
						{ values.add(intrinsic(actor, source, target, null, "BasicAttack", "HIT", "HP_LOSS_UNGUARDED", 0, settlement.hp())); }
						if (settlement.cp() > 0) { values.add(intrinsic(actor, source, target, null, "BasicAttack", "HIT", "CP_LOSS", 0, settlement.cp())); }
					}
					else { values.add(intrinsic(actor, source, target, null, "BasicAttack", "HIT", settlement.outcome().name(), 0, 1)); }
				}
				if (friend != null)
				{
					if (!trace.primaryCastFinished() || castingStatus(source) || !scene.contains(friend) || actor.getParty() != friend.getParty())
					{ return refused("NATIVE_SUMMON_REQUEST_UNSETTLED"); }
					final var request = friend.getScript(SummonRequestHolder.class);
					if (request != null && request.getSummoner() != actor) { return refused("NATIVE_SUMMON_REQUEST_OWNER"); }
					final var binding = bindings.stream().filter(candidate -> candidate.scope() == EffectScope.GENERAL
						&& candidate.handler().equals(callRoute.binding)).findFirst().orElseThrow();
					values.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
						friend.getObjectId(), actor.getInstanceId(), skill.getId(), skill.getLevel(), binding.ordinal(), EffectScope.GENERAL.name(),
						callRoute.binding, "TRIAL", "CALL_REQUEST", 0, request == null ? 0 : 1));
					if (request != null) { PlayerNativeWork.run(friend, "ACADEMY_SUMMON_REQUEST_CLOSE", () -> friend.removeScript(SummonRequestHolder.class)); }
				}
				if (settlement != null && skill != null && linked == null && actor.hasSummon() && scene.contains(actor.getSummon())
					&& bindings.stream().anyMatch(b -> b.handler().equals("Summon"))
					&& actor.getSummon() instanceof org.l2jmobius.gameserver.model.actor.instance.Servitor created && !roster.contains(created)
					&& created.getOwner() == actor && created.getReferenceSkill() == skill.getId() && created.getReferenceSkillRank() == skill.getLevel())
				{
					values.add(intrinsic(actor, created, skill, "Summon", "LINK", "SUMMON_CREATED", 0, 1));
					recipients.put(created.getObjectId(), AcademyCampaign.Recipient.LINKED_NEW);
				}
				atoms = List.copyOf(values);
			}
		}
		if (atoms.isEmpty())
		{
			if (passiveMetric.startsWith("passiveInactive_"))
			{
				return new AcademyCampaign.Result("UNSUPPORTED_STOCK_PASSIVE_INACTIVE", List.of(), 0, 0,
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), Map.of(passiveMetric, 1d));
			}
			return refused("NO_NATIVE_COMPONENT_WRITE");
		}
		if (elementScroll != null)
		{
			atoms = new ArrayList<>(atoms);
			elementScroll.observe(actor, skill, atoms, metrics, start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds()), cancelled);
		}
		if (bareSlot && atoms.stream().noneMatch(AcademyScenario066::slotObservation))
		{ return refused("NATIVE_SLOT_OUTCOME_NOT_OBSERVED"); }
		if (option != null)
		{
			atoms = new ArrayList<>(atoms);
			atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(), actor.getObjectId(),
				actor.getInstanceId(), skill.getId(), skill.getLevel(), -1, "EQUIPMENT", "Option" + option.optionId(), "PROVENANCE", "RANK_EQUIPPED", 0, 1));
		}
		if (equippedSet != null)
		{
			atoms = new ArrayList<>(atoms);
			atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(), actor.getObjectId(),
				actor.getInstanceId(), skill.getId(), skill.getLevel(), -1, "EQUIPMENT", "ArmorSet" + equippedSet.set().getChestId(),
				"PROVENANCE", equippedSet.bonus().name(), 0, 1));
		}
		if (itemRank != null)
		{
			atoms = new ArrayList<>(atoms);
			atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(), actor.getObjectId(),
				actor.getInstanceId(), skill.getId(), skill.getLevel(), -1, "EQUIPMENT", "Item" + itemRank.piece().id(), "PROVENANCE",
				itemRank.rank().minimumEnchant() == 0 ? "RANK_EQUIPPED" : "RANK_ENCHANT_4", 0, 1));
		}
		recipients.keySet().retainAll(atoms.stream().map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet()));
		if (metrics.size() + castTiming.size() <= 64) { metrics.putAll(castTiming); }
		if (!passiveMetric.isEmpty() && metrics.size() < 64) { metrics.put(passiveMetric, 1d); }
		final String equipmentProof = AcademyStockEquipment072.settle(equipmentBefore, actor, recipe, skill, atoms);
		if (!equipmentProof.isEmpty() && metrics.size() < 64) { metrics.put(equipmentProof, 1d); }
		if (metrics.size() + buffStatForecasts.size() <= 64) { metrics.putAll(buffStatForecasts); }
		if (stockRoll >= 0 && metrics.size() < 64) { metrics.put(AcademyInitialRoll072.PROBABILITY, stockRoll); }
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(p -> !p.isDead()).count(),
			(int) enemies.stream().filter(p -> !p.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, recipients);
	}

	static boolean admittedSlotTarget(Skill skill)
	{
		return skill.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF
			|| skill.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.ONE
				&& skill.getCastRange() >= AcademyNpcScenario068.OPENING_DISTANCE;
	}

	static boolean slotObservation(AcademyEffectTrace.Atom atom)
	{
		return atom.handler().equals("AbnormalState") && switch (atom.operation())
		{
			case "STATUS_INSTALLED", "SLOT_BLOCKED", "STACK_BLOCKED" -> true;
			case "RESIST" -> atom.after() == 1;
			default -> false;
		};
	}

	private record CombatSupply(int id, long before, String category) { }

	private static List<CombatSupply> exactCombatSupplies(AcademyCampaign.Recipe recipe, Player actor, Summon linked, Skill skill)
	{
		if (recipe.setup() == null) { return List.of(); }
		final var fixture = recipe.setup().left().getFirst();
		if (linked != null)
		{
			final var shots = fixture.beastShots();
			if (shots == null || shots.item() == 0) { return List.of(); }
			final boolean supported = shots.mode() == AcademyScenarioSpec.Shot.SS ? skill == null || skill.useSoulShot()
				: skill != null && skill.useSpiritShot();
			return supported ? List.of(new CombatSupply(shots.item(), shots.count(), "BEAST_SHOT")) : List.of();
		}
		final var gear = fixture.gear();
		if (gear == null) { return List.of(); }
		final var inventory = actor.getInventory();
		final var rows = new ArrayList<CombatSupply>();
		if (gear.shotId() != 0)
		{ rows.add(new CombatSupply(gear.shotId(), gear.shots(), "SHOT")); }
		for (var supply : gear.supplies())
		{
			final var held = inventory.getItemByItemId(supply.id());
			if (held == null || !(held.getItemType() == EtcItemType.ARROW || held.getItemType() == EtcItemType.BOLT)) { continue; }
			rows.add(new CombatSupply(supply.id(), held.getCount(), "AMMUNITION"));
		}
		return rows;
	}

	private static boolean reactionObserved(List<AcademyEffectTrace.Atom> atoms, boolean absorb)
	{
		return reactionObserved(atoms, absorb, null);
	}

	private static boolean reactionObserved(List<AcademyEffectTrace.Atom> atoms, boolean absorb, Skill receivedChainEnd)
	{
		if (receivedChainEnd != null)
		{
			final String terminal = "STATUS_INSTALLED_CHILD_" + receivedChainEnd.getId() + "_" + receivedChainEnd.getLevel() + "_";
			return atoms.stream().anyMatch(atom -> atom.operation().startsWith(terminal));
		}
		return absorb ? atoms.stream().anyMatch(atom -> atom.phase().equals("ABSORB")) : atoms.stream().anyMatch(atom ->
			atom.operation().contains("_CHILD_") || atom.operation().equals("PROC_ROLL")
				|| atom.phase().equals("REFLECT") || atom.phase().equals("TRANSFER"));
	}

	static int cubicId(Skill skill)
	{
		if (skill == null) { return 0; }
		final var effects = skill.getEffects(EffectScope.GENERAL);
		if (effects == null) { return 0; }
		return effects.stream().filter(effect -> effect.getName().equals("SummonCubic"))
			.mapToInt(effect -> effect.getLinkedDefinitionId()).findFirst().orElse(0);
	}

	private static void startCubicCombat(List<Player> owners, Creature enemy)
	{
		for (Player owner : owners)
		{
			if (!enemy.isAutoAttackable(owner)) { continue; }
			PlayerNativeWork.run(owner, List.of(enemy), "ACADEMY_CUBIC_COMBAT", () ->
			{
				owner.setTarget(enemy);
				owner.getAI().setIntention(Intention.ATTACK, enemy);
			});
		}
	}

	private static boolean cubicOutcome(AcademyEffectTrace.Atom atom, CubicMode mode, int patient)
	{
		if (!atom.handler().equals("SummonCubic")) { return false; }
		return switch (mode)
		{
			case ATTACK -> atom.operation().equals("CUBIC_ACTIVATION") && atom.after() == 0 || atom.operation().contains("_CHILD_");
			case HEAL -> atom.targetId() == patient && atom.operation().startsWith("HP_CHILD_" + Cubic.SKILL_CUBIC_HEAL + "_")
				&& atom.after() > atom.before();
			case CURE -> atom.operation().startsWith("REMOVED_CHILD_" + Cubic.SKILL_CUBIC_CURE + "_");
		};
	}

	private static boolean cubicObserved(AcademyEffectTrace trace, List<AcademyEffectTrace.Atom> values, CubicMode mode, int patient)
	{
		if (mode != CubicMode.ATTACK) { return values.stream().anyMatch(atom -> cubicOutcome(atom, mode, patient)); }
		final var owners = trace.cubicOwners();
		return !owners.isEmpty() && owners.stream().allMatch(owner -> values.stream().anyMatch(atom -> atom.sourceId() == owner.getObjectId()
			&& cubicOutcome(atom, mode, patient)));
	}

	private static boolean channelWrite(AcademyEffectTrace.Atom atom)
	{
		return atom.scope().equals("CHANNELING") && !atom.phase().equals("TRIAL")
			|| atom.handler().equals("ChannelSkill") && atom.operation().contains("_CHILD_");
	}

	static boolean nativeChannel(Skill skill)
	{
		if (!skill.isChanneling() || skill.getChannelingSkillId() <= 0 || skill.getChannelingTickInitialDelay() < 0
			|| skill.getChannelingTickInterval() <= 0) { return false; }
		final var data = SkillData.getInstance();
		final int id = skill.getChannelingSkillId(), max = data.getMaxLevel(id);
		if (max <= 0) { return false; }
		for (int rank = 1; rank <= max; rank++)
		{
			final var child = data.getExactSkill(id, rank);
			if (child == null || child.isGMSkill() || (id != skill.getId() && !AcademyMechanics.safeForPrivateDispatch(child)))
			{ return false; }
		}
		return true;
	}

	static void announcedCast(AcademyActors scene, Creature caster, Player recipient, BooleanSupplier cancelled) throws InterruptedException
	{
		if (!scene.contains(caster) || !scene.contains(recipient) || !AcademyActors.opponents(recipient, caster)) { throw new AcademyActors.Unsupported("NATIVE_INTERRUPT_ROSTER"); }
		if (caster.announcesMagicCastAt(recipient)) { return; }
		final var book = caster instanceof Player player ? AcademyTactics.trainingSkills(player) : List.copyOf(caster.getAllSkills());
		final var ranks = book.stream().filter(s -> s.isActive() && s.isMagic() && s.hasNegativeEffect() && s.isDamage() && !s.isGMSkill()
			&& !s.isAOE() && !s.isToggle() && s.getTargetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.ONE
			&& AcademyMechanics.safeForPrivateDispatch(s)).sorted(java.util.Comparator.comparingInt((Skill s) -> caster.calculateSkillCastTime(s))
				.reversed().thenComparingInt(Skill::getId)).toList();
		for (Skill rank : ranks)
		{
			checkStop(cancelled);
			if (caster.isSkillDisabled(rank) || !caster.checkDoCastConditions(rank) || !rank.checkCondition(caster, recipient, false, false)
				|| !GeoEngine.getInstance().canSeeTarget(caster, recipient)
				|| !rank.getTargetList(caster, false, recipient).equals(List.of(recipient))) { continue; }
			PlayerNativeWork.run(caster, List.of(recipient), "ACADEMY_ANNOUNCED_CAST", () ->
			{
				caster.setTarget(recipient);
				if (caster instanceof Player player) { player.useMagic(rank, false, false); }
				else { caster.doCast(rank); }
			});
			final long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300);
			while (!caster.announcesMagicCastAt(recipient) && System.nanoTime() < until)
			{ checkStop(cancelled); Thread.sleep(10); }
			if (caster.announcesMagicCastAt(recipient)) { return; }
			if (caster.isCastingNow()) { break; }
		}
		throw new AcademyActors.Unsupported("NO_ANNOUNCED_NATIVE_CAST");
	}

	private static void pressure(Creature defender, Creature enemy, Skill skill, List<AcademyMechanics.Binding> bindings, Set<Creature> roster)
	{
		boolean cast = false;
		if (defender instanceof Player participant)
		{
			for (var b : bindings)
			{
				if (!b.handler().equals("TriggerSkillBySkill")) { continue; }
				final int needed = skill.getEffects(b.scope()).stream().filter(e -> AcademyMechanics.ordinalOf(skill, b.scope(), e) == b.ordinal())
					.mapToInt(org.l2jmobius.gameserver.model.effects.AbstractEffect::getActivationSkillId).findFirst().orElse(0);
				final var activation = AcademyTactics.trainingSkill(participant, needed);
				if (activation == null || activation.isGMSkill() || !AcademyMechanics.safeForPrivateDispatch(activation)) { continue; }
				final Creature aim = activation.hasNegativeEffect() ? enemy : participant;
				final var recipients = activation.getTargetList(participant, false, aim);
				if (recipients.isEmpty() || recipients.stream().anyMatch(o -> !roster.contains(o))) { continue; }
				participant.setTarget(aim);
				cast = participant.useMagic(activation, false, false);
				if (cast) { break; }
			}
		}
		if (!cast && enemy.isAutoAttackable(defender)) { defender.getAI().setIntention(Intention.ATTACK, enemy); }
		if (enemy.isPlayer() && !defender.isAutoAttackable(enemy)) { return; }
		final var received = receivedEffect(skill);
		if (received != null && received.getDamageReceivedTrigger().targetType() == TargetType.ONE)
		{
			// The stock handler checks the selected target in addition to the AI's attack intention.
			PlayerNativeWork.run(enemy, List.of(defender), "ACADEMY_RECEIVED_PROC_ATTACK", () ->
			{
				enemy.setTarget(defender);
				enemy.getAI().setIntention(Intention.ATTACK, defender);
			});
		}
		else { enemy.getAI().setIntention(Intention.ATTACK, defender); }
	}

	private record PassiveObservation(List<AcademyEffectTrace.Atom> atoms, String stockMetric) { }

	private static PassiveObservation passive(Player actor, AcademyCampaign.Recipe recipe, Skill skill, AcademyEffectTrace trace,
		boolean equippedOption, Creature setOpponent, AcademyPassiveExact072.Prediction prediction)
	{
		final boolean beforeNight = prediction != null && AcademyPassiveExact072.night();
		final String beforeEquipment = prediction == null ? "" : AcademyMechanics.equipmentFingerprint(actor);
		final boolean traits = prediction != null && AcademyPassiveStats.traitDefinition(skill);
		final boolean program = prediction != null && prediction.program();
		final var contrast = AcademyPassiveStats.compare(actor, skill, () -> program ? AcademyPassiveStats.programSnapshot(actor, skill)
			: passiveStats(actor, equippedOption, setOpponent != null, setOpponent != null && setOpponent.isPlayer(), traits),
			rank ->
			{
				if (trace == null) { actor.addSkill(rank, false); }
				else { trace.reacquirePassive(actor, rank); }
			});
		if (contrast == null) { return new PassiveObservation(List.of(), ""); }
		final var out = new ArrayList<AcademyEffectTrace.Atom>();
		final var bindings = AcademyMechanics.bindings(skill);
		contrast.with().forEach((name, value) ->
		{
			final double absent = contrast.without().get(name);
			if (value.doubleValue() == absent) { return; }
			final String dependency = program ? name.substring(6) : switch (name)
			{
				case "P_ATK" -> "POWER_ATTACK";
				case "M_ATK" -> "MAGIC_ATTACK";
				case "P_DEF" -> "POWER_DEFENCE";
				case "M_DEF" -> "MAGIC_DEFENCE";
				case "P_ATK_SPD" -> "POWER_ATTACK_SPEED";
				case "M_ATK_SPD" -> "MAGIC_ATTACK_SPEED";
				case "RUN_SPEED" -> "MOVE_SPEED";
				default -> name;
			};
			final var matches = bindings.stream().filter(b -> b.statDependencies().contains(dependency)).toList();
			if (matches.size() == 1)
			{
				final var b = matches.getFirst();
				out.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
					actor.getObjectId(), actor.getInstanceId(), skill.getId(), skill.getLevel(), b.ordinal(),
					b.scope() == null ? "INTRINSIC" : b.scope().name(), b.handler(), "PAIRED", name, absent, value));
			}
			else { out.add(intrinsic(actor, actor, skill, "AcquiredPassive", "PAIRED", name, absent, value)); }
		});
		return new PassiveObservation(List.copyOf(out), AcademyPassiveExact072.settle(prediction, actor, recipe, skill, beforeNight,
			beforeEquipment, contrast, out));
	}

	static boolean requiresRecipientStatus(List<AcademyMechanics.Binding> bindings)
	{
		return bindings.stream().anyMatch(binding -> binding.mechanism() == AcademyMechanics.Mechanism.DISPEL
			|| binding.mechanism() == AcademyMechanics.Mechanism.STEAL);
	}

	private static boolean prepareStatus(AcademyActors scene, Creature supplier, Creature patient, boolean negative,
		int seconds, BooleanSupplier cancelled) throws InterruptedException
	{
		final var book = supplier instanceof Player p ? AcademyTactics.trainingSkills(p) : List.copyOf(supplier.getAllSkills());
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		final var options = book.stream().filter(s -> s.isActive() && !s.isToggle() && !s.isGMSkill() && s.isContinuous()
			&& s.isDebuff() == negative && s.canBeDispeled() && AcademyMechanics.safeForPrivateDispatch(s))
			.sorted(java.util.Comparator.comparingInt(Skill::getId)).toList();
		for (Skill setup : options)
		{
			if (System.nanoTime() >= deadline) { return false; }
			checkStop(cancelled);
			if (supplier.isSkillDisabled(setup) || !supplier.checkDoCastConditions(setup) || !setup.checkCondition(supplier, patient, false, false)) { continue; }
			final var recipients = setup.getTargetList(supplier, false, patient);
			if (!recipients.contains(patient) || recipients.stream().anyMatch(o -> !(o instanceof Creature creature) || !scene.contains(creature))) { continue; }
			if (patient.isAffectedBySkill(setup.getId())) { return true; }
			final boolean[] dispatched = { false };
			PlayerNativeWork.run(supplier, recipients, "ACADEMY_STATUS_SETUP", () ->
			{
				supplier.setTarget(patient);
				if (supplier instanceof Player p) { dispatched[0] = p.useMagic(setup, false, false); }
				else { supplier.doCast(setup); dispatched[0] = supplier.isCastingNow() || patient.isAffectedBySkill(setup.getId()); }
			});
			if (!dispatched[0]) { continue; }
			while (System.nanoTime() < deadline && supplier.isCastingNow() && !patient.isAffectedBySkill(setup.getId()))
			{ checkStop(cancelled); Thread.sleep(20); }
			if (patient.isAffectedBySkill(setup.getId())) { return true; }
		}
		return false;
	}

	static void applyStatusProgram(AcademyActors scene, AcademyCampaign.Recipe recipe, BooleanSupplier cancelled) throws InterruptedException
	{
		if (recipe.setup() == null || recipe.setup().statuses().isEmpty()) { return; }
		final var roster = new java.util.ArrayList<Creature>(scene.left());
		roster.addAll(scene.right());
		roster.addAll(scene.monsters());
		long preparationMillis = TimeUnit.SECONDS.toMillis(recipe.durationSeconds());
		for (var status : recipe.setup().statuses())
		{
			checkStop(cancelled);
			final var skill = SkillData.getInstance().getExactSkill(status.id(), status.rank());
			final var source = statusActor(scene, roster.get(status.source()), status.sourceLink());
			if (skill != null) { preparationMillis += Math.max(0L, source.calculateSkillCastTime(skill)) + 100; }
			if (status.sourceLink() == null && status.itemId() == 0 && !status.acquire() && source instanceof Player actor)
			{
				AcademyEquipment066.awaitTalisman(actor, skill, cancelled);
				if (status.source() == 0 && skill != null && skill.isActive())
				{
					final var grant = AcademyEquipment066.itemGrant(recipe.setup().left().getFirst().gear(), skill);
					final var item = grant == null ? null : grant.item(actor);
					if (item != null && item.getEquipReuseDelay() > 0) { AcademyEquipment066.awaitItemSkill(actor, item, skill, cancelled); }
				}
			}
		}
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(preparationMillis);
		// Teach before any cast can put a provider into combat or consume its limited resources.
		for (var status : recipe.setup().statuses())
		{
			if (!status.acquire()) { continue; }
			checkStop(cancelled);
			final var exact = SkillData.getInstance().getExactSkill(status.id(), status.rank());
			if (!(roster.get(status.source()) instanceof Player actor) || exact == null || !conditionalStatus(exact)
				|| System.nanoTime() >= deadline)
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_ACQUISITION_PROVIDER:" + status.id()); }
			final String refusal = AcademyAcquisition066.prepare(actor, exact);
			if (!refusal.isEmpty())
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_ACQUISITION_" + refusal + ":" + status.id()); }
		}
		for (var status : recipe.setup().statuses())
		{
			final Creature source = statusActor(scene, roster.get(status.source()), status.sourceLink());
			final Creature recipient = statusActor(scene, roster.get(status.recipient()), status.recipientLink());
			final Skill skill = status.itemId() > 0 ? SkillData.getInstance().getExactSkill(status.id(), status.rank())
				: source instanceof Summon summon ? linkedStatusRank(summon, status)
				: source instanceof Player player ? AcademyTactics.trainingSkill(player, status.id())
				: source.getAllSkills().stream().filter(rank -> rank.getId() == status.id() && rank.getLevel() == status.rank()).findFirst().orElse(null);
			final boolean agathion = status.agathionId() > 0;
			final var form = AcademyAcquisition066.groundCombatForm(skill);
			if (skill == null || skill.getLevel() != status.rank() || !(agathion ? agathionSummonId(skill) == status.agathionId()
				: status.acquire() ? conditionalStatus(skill) : nativeStatus(skill)))
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_RANK_OR_PROVIDER:" + status.id()); }
			if (agathion && source.asPlayer().getAgathionId() == status.agathionId())
			{ throw new AcademyActors.Unsupported("EXACT_AGATHION_ALREADY_ACTIVE:" + status.id()); }
			while (castingStatus(source) && System.nanoTime() < deadline) { checkStop(cancelled); Thread.sleep(20); }
			checkStop(cancelled);
			if (status.acquire() && source instanceof Player player
				&& !prepareResource(player, skill, (int) Math.max(0, TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime())), cancelled))
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_RESOURCE:" + status.id()); }
			if (source instanceof Player player && !prepareReceivedCondition(scene, player, recipient, skill,
				(int) Math.max(0, TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime())), cancelled))
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_RECEIVED_CONDITION:" + status.id()); }
			if (status.itemId() > 0 && !(source instanceof Player))
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_ITEM_OWNER:" + status.id()); }
			final var item = status.itemId() > 0 ? AcademyConsumables066.prepare(source.asPlayer(), status.itemId(), skill) : null;
			if (System.nanoTime() >= deadline || source.isSkillDisabled(skill) || !source.checkDoCastConditions(skill)
				|| !skill.checkCondition(source, recipient, false, false))
			{
				final boolean alive = !source.isAlikeDead();
				final String reason = receivedConditionSource(skill) == null ? "" : ":hp=" + source.getCurrentHp() + "/" + skill.getHpConsume()
					+ ",alive=" + alive + ",disabled=" + source.isSkillDisabled(skill) + ",expired=" + (System.nanoTime() >= deadline);
				throw new AcademyActors.Unsupported("EXACT_STATUS_CAST_CONDITION:" + status.id() + reason);
			}
			final var recipients = skill.getTargetList(source, false, recipient);
			if (!recipients.contains(recipient) || recipients.stream().anyMatch(target -> !(target instanceof Creature c) || !scene.contains(c)))
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_TARGET:" + status.id()); }
			final long stock = item == null ? 0 : source.asPlayer().getInventory().getInventoryItemCount(status.itemId(), -1);
			final var before = recipient.getEffectList().getBuffInfoBySkillId(status.id());
			final boolean[] dispatched = { false };
			PlayerNativeWork.run(source, recipients, "ACADEMY_EXACT_STATUS_SETUP", () ->
			{
				source.setTarget(recipient);
				if (item != null) { dispatched[0] = AcademyConsumables066.use(source.asPlayer(), item); }
				else if (source instanceof Player player) { dispatched[0] = player.useMagic(skill, false, false); }
				else if (source instanceof Summon summon) { dispatched[0] = summon.useMagic(skill, false, false); }
				else { source.doCast(skill); dispatched[0] = true; }
			});
			if (!dispatched[0]) { throw new AcademyActors.Unsupported("EXACT_STATUS_NATIVE_DISPATCH:" + status.id()); }
			while (System.nanoTime() < deadline)
			{
				checkStop(cancelled);
				// Observe cast finalization before reading the effect installed by the hit task.
				final boolean casting = castingStatus(source);
				final var observed = recipient.getEffectList().getBuffInfoBySkillId(status.id());
				if (agathion ? source.asPlayer().getAgathionId() == status.agathionId()
					: observed != before && statusActive(observed, source, status.id(), status.rank())
						&& (form == null || recipient instanceof Player player && player.getTransformation() == form)) { break; }
				if (!casting) { throw new AcademyActors.Unsupported("EXACT_STATUS_NOT_APPLIED:" + status.id()); }
				Thread.sleep(20);
			}
			if (System.nanoTime() >= deadline) { throw new AcademyActors.Unsupported("EXACT_STATUS_DEADLINE:" + status.id()); }
			if (item != null)
			{
				final long spent = stock - source.asPlayer().getInventory().getInventoryItemCount(status.itemId(), -1);
				if (form == null ? spent <= 0 : spent != skill.getItemConsumeCount())
				{ throw new AcademyActors.Unsupported("EXACT_STATUS_ITEM_DEBIT:" + status.itemId()); }
			}
		}
		for (var status : recipe.setup().statuses())
		{
			if (!status.retain()) { continue; }
			final var source = statusActor(scene, roster.get(status.source()), status.sourceLink());
			final var recipient = statusActor(scene, roster.get(status.recipient()), status.recipientLink());
			final var form = AcademyAcquisition066.groundCombatForm(SkillData.getInstance().getExactSkill(status.id(), status.rank()));
			if (status.agathionId() > 0 ? source.asPlayer().getAgathionId() != status.agathionId()
				: !statusActive(recipient.getEffectList().getBuffInfoBySkillId(status.id()), source, status.id(), status.rank())
					|| form != null && (!(recipient instanceof Player player) || player.getTransformation() != form))
			{ throw new AcademyActors.Unsupported("EXACT_STATUS_PROFILE_LOST:" + status.id()); }
		}
	}

	private static boolean hasPreparedStatus(AcademyActors scene, AcademyCampaign.Recipe recipe, Creature target)
	{
		if (recipe.setup() == null || recipe.setup().statuses().isEmpty()) { return false; }
		final var roster = new ArrayList<Creature>(scene.left());
		roster.addAll(scene.right());
		roster.addAll(scene.monsters());
		for (var status : recipe.setup().statuses())
		{
			if (status.retain() && status.agathionId() == 0 && statusActor(scene, roster.get(status.recipient()), status.recipientLink()) == target
				&& statusActive(target.getEffectList().getBuffInfoBySkillId(status.id()),
					statusActor(scene, roster.get(status.source()), status.sourceLink()), status.id(), status.rank()))
			{ return true; }
		}
		return false;
	}

	static int agathionSummonId(Skill skill)
	{
		if (skill == null || skill.getTargetType() != org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF
			|| !skill.isActive() || skill.isGMSkill() || !AcademyMechanics.safeForPrivateDispatch(skill)) { return 0; }
		for (var scope : EffectScope.values())
		{
			final var effects = skill.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				if (effect.getClass().getSimpleName().equals("SummonAgathion")) { return effect.getLinkedDefinitionId(); }
			}
		}
		return 0;
	}

	private static void awaitPreparedFormRank(Player actor, AcademyCampaign.Recipe recipe, Skill rank, BooleanSupplier cancelled)
		throws InterruptedException
	{
		final var form = actor.getTransformation();
		if (rank == null || form == null || recipe.setup() == null) { return; }
		for (var status : recipe.setup().statuses())
		{
			if (!status.retain() || status.recipient() != 0 || status.recipientLink() != null) { continue; }
			final var entry = SkillData.getInstance().getExactSkill(status.id(), status.rank());
			if (AcademyAcquisition066.groundCombatForm(entry) != form
				|| AcademyAcquisition066.formBar(entry, actor.getAppearance().isFemale()).stream().noneMatch(
					grant -> grant.skill() == rank && actor.getLevel() >= grant.first() && actor.getLevel() <= grant.last())) { continue; }
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
			while (actor.getTransformation() == form && actor.getTransformSkill(rank.getId()) != rank && System.nanoTime() < deadline)
			{ checkStop(cancelled); Thread.sleep(20); }
			if (actor.getTransformation() != form || actor.getTransformSkill(rank.getId()) != rank || AcademyTactics.trainingSkill(actor, rank.getId()) != rank)
			{ throw new AcademyActors.Unsupported("EXACT_FORM_BAR_RANK:" + rank.getId()); }
			return;
		}
	}

	private static Creature statusActor(AcademyActors scene, Creature member, AcademyScenarioSpec.Link link)
	{
		if (link == null) { return member; }
		final var summon = member.asPlayer().getSummon();
		final boolean exact = link.pet() ? summon instanceof Pet pet && pet.getControlItem() != null
			&& pet.getControlItem().getId() == link.id() && pet.getLevel() == link.rank()
			: summon instanceof Servitor servitor && servitor.getReferenceSkill() == link.id() && servitor.getReferenceSkillRank() == link.rank();
		if (!exact || !scene.contains(summon) || !summon.isSpawned() || summon.isAlikeDead())
		{ throw new AcademyActors.Unsupported("EXACT_STATUS_COMPANION:" + link.id()); }
		return summon;
	}

	private static Skill linkedStatusRank(Summon summon, AcademyScenarioSpec.Status status)
	{
		final var skill = SkillData.getInstance().getExactSkill(status.id(), status.rank());
		return skill != null && AcademyTactics.legalLinkedRank(summon.getOwner(), summon, skill) ? skill : null;
	}

	static boolean nativeStatus(Skill skill)
	{
		return skill.isActive() && !skill.isToggle() && skill.isContinuous() && skill.getAbnormalTime() > 0
			&& !skill.isGMSkill() && AcademyMechanics.safeForPrivateDispatch(skill);
	}

	static boolean conditionalStatus(Skill skill)
	{
		return skill.isActive() && !skill.isToggle() && skill.isContinuous() && skill.getAbnormalTime() > 0
			&& !skill.isGMSkill() && !skill.isTransformation() && safeCast(skill)
			&& AcademyMechanics.bindings(skill).stream().allMatch(binding -> switch (binding.execution())
			{
				case CAST -> true;
				case PRIVATE_SCENE_REQUIRED -> binding.mechanism() == AcademyMechanics.Mechanism.PROC
					|| binding.mechanism() == AcademyMechanics.Mechanism.TRIGGER_CAST;
				default -> false;
			});
	}

	private static boolean castingStatus(Creature source)
	{
		return source.isCastingNow() || source.isCastingSimultaneouslyNow();
	}

	static boolean statusActive(org.l2jmobius.gameserver.model.skill.BuffInfo info, Creature source, int id, int rank)
	{
		return info != null && info.getEffector() == source && info.getSkill().getId() == id && info.getSkill().getLevel() == rank
			&& info.isInUse() && info.getTime() > 0;
	}

	static boolean prepareResource(Player actor, Skill requested, int seconds, BooleanSupplier cancelled) throws InterruptedException
	{
		return prepareResource(actor, requested, requested.getMaxSoulConsumeCount() > 0 ? 1 : 0, seconds, cancelled);
	}

	static boolean prepareResource(Player actor, Skill requested, int requiredSouls, int seconds,
		BooleanSupplier cancelled) throws InterruptedException
	{
		if (requested.getChargeConsumeCount() <= actor.getCharges() && actor.getChargedSouls() >= requiredSouls) { return true; }
		final boolean charge = requested.getChargeConsumeCount() > actor.getCharges();
		final int desired = charge ? requested.getChargeConsumeCount() : requiredSouls;
		final java.util.function.IntSupplier amount = charge ? actor::getCharges : actor::getChargedSouls;
		final String handler = charge ? "FocusEnergy" : "FocusSouls";
		final var source = AcademyTactics.trainingSkills(actor).stream().filter(s -> s != requested && s.isActive() && !s.isToggle() && !s.isGMSkill()
			&& AcademyMechanics.safeForPrivateDispatch(s) && AcademyMechanics.bindings(s).stream().anyMatch(b -> b.handler().equals(handler)))
			.sorted(java.util.Comparator.comparingInt(Skill::getId)).findFirst().orElse(null);
		if (source == null) { return false; }
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		while (amount.getAsInt() < desired)
		{
			checkStop(cancelled);
			if (System.nanoTime() >= deadline) { return false; }
			if (actor.isCastingNow() || actor.isSkillDisabled(source)) { Thread.sleep(20); continue; }
			if (!actor.checkDoCastConditions(source) || !source.checkCondition(actor, actor, false, false)
				|| !source.getTargetList(actor, false, actor).equals(List.of(actor))) { return false; }
			final int before = amount.getAsInt();
			final boolean[] issued = { false };
			PlayerNativeWork.run(actor, "ACADEMY_RESOURCE_SETUP", () -> { actor.setTarget(actor); issued[0] = actor.useMagic(source, false, false); });
			if (!issued[0]) { return false; }
			while (System.nanoTime() < deadline && actor.isCastingNow()) { checkStop(cancelled); Thread.sleep(20); }
			if (amount.getAsInt() <= before) { return false; }
		}
		return true;
	}

	static int endObservationSeconds(Skill skill)
	{
		return endObservationSeconds(skill, false);
	}

	static int endObservationSeconds(Skill skill, boolean skillMastery)
	{
		if (skill == null || !skill.isContinuous() || !skill.hasEffects(EffectScope.END) || !skill.isActive()
			|| skill.isGMSkill() || skill.getAbnormalTime() <= 0 || skill.getAbnormalTime() > 590) { return 0; }
		// The native duration roll can double a non-static player skill before applying resistances.
		final int duration = skillMastery && !skill.isStatic() ? skill.getAbnormalTime() * 2 : skill.getAbnormalTime();
		final int seconds = duration + Math.ceilDiv(skill.getHitTime(), 1000) + 4;
		return seconds <= 600 ? seconds : 0;
	}

	static boolean hasOrdinarySkillMastery(org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass profession, int level)
	{
		final var tree = SkillTreeData.getInstance().getCompleteClassSkillTree(profession);
		return java.util.stream.IntStream.of(330, 331).mapToObj(id -> tree.get(SkillData.getSkillHashCode(id, 1)))
			.anyMatch(learn -> learn != null && learn.getGetLevel() <= level);
	}

	static int optionEndSeconds(Skill child)
	{
		final int seconds = endObservationSeconds(child);
		if (seconds == 0 || child.getTargetType() != TargetType.ONE
			|| child.getEffects(EffectScope.END).stream().anyMatch(effect -> !effect.getName().equals("CallSkill"))) { return 0; }
		return safeCast(child) ? seconds : 0;
	}

	static boolean safeCast(Skill skill)
	{
		return safeCast(skill, false);
	}

	static boolean safeCast(Skill skill, boolean receivedChains)
	{
		return safeCast(skill, receivedChains, "");
	}

	private static boolean safeCast(Skill skill, boolean receivedChains, String privateHandler)
	{
		if (AcademyMechanics.safeForPrivateDispatch(skill)) { return true; }
		for (var binding : AcademyMechanics.bindings(skill))
		{
			if (binding.scope() == EffectScope.GENERAL && binding.handler().equals(privateHandler)) { continue; }
			if (!binding.researchable()) { return false; }
			if (binding.execution() == AcademyMechanics.Execution.CAST || binding.execution() == AcademyMechanics.Execution.TOGGLE) { continue; }
			if (binding.handler().equals("ChannelSkill") || binding.handler().equals("ChannelUpkeep"))
			{
				if (!nativeChannel(skill)) { return false; }
				continue;
			}
			if (binding.handler().equals("SummonTrap"))
			{
				final var effects = skill.getEffects(binding.scope());
				final var effect = effects.stream().filter(e -> AcademyMechanics.ordinalOf(skill, binding.scope(), e) == binding.ordinal()).findFirst().orElseThrow();
				final var template = org.l2jmobius.gameserver.data.xml.NpcData.getInstance().getTemplate(effect.getLinkedDefinitionId());
				final var reference = template == null ? null : template.getParameters().getObject("trap_skill", org.l2jmobius.gameserver.model.skill.holders.SkillHolder.class);
				if (reference == null || reference.getSkill() == null || reference.getSkill().getLevel() != reference.getSkillLevel()
					|| reference.getSkill().isGMSkill() || !AcademyMechanics.safeForPrivateDispatch(reference.getSkill())) { return false; }
				continue;
			}
			if (binding.mechanism() == AcademyMechanics.Mechanism.MOVEMENT || binding.mechanism() == AcademyMechanics.Mechanism.REVIVE
				|| binding.mechanism() == AcademyMechanics.Mechanism.CORPSE || binding.handler().equals("Summon")
				|| binding.handler().equals("SummonCubic") || binding.handler().equals("Unsummon")
				|| skill.getTrapCounter() != null && (binding.handler().equals("TrapDetect") || binding.handler().equals("TrapRemove"))) { continue; }
			if (binding.mechanism() != AcademyMechanics.Mechanism.PROC && binding.mechanism() != AcademyMechanics.Mechanism.TRIGGER_CAST) { return false; }
			final var effects = skill.getEffects(binding.scope());
			final var effect = effects.stream().filter(e -> AcademyMechanics.ordinalOf(skill, binding.scope(), e) == binding.ordinal()).findFirst().orElseThrow();
			if (receivedChains && effect == receivedEffect(skill) && receivedChainEnd(skill) != null) { continue; }
			if (effect.getReferencedSkills().isEmpty() || effect.getReferencedSkills().stream().anyMatch(ref ->
			{
				final var child = ref.getSkill();
				return child == null || child.getLevel() != ref.getSkillLevel() || child.isGMSkill() || !AcademyMechanics.safeForPrivateDispatch(child);
			})) { return false; }
		}
		return true;
	}

	static AbstractEffect receivedEffect(Skill skill)
	{
		if (skill == null) { return null; }
		final var effects = skill.getEffects(skill.isPassive() ? EffectScope.PASSIVE : EffectScope.GENERAL);
		if (effects == null) { return null; }
		return effects.stream().filter(effect -> effect.getDamageReceivedTrigger() != null).findFirst().orElse(null);
	}

	static Skill receivedChild(AbstractEffect effect)
	{
		if (effect == null || effect.getDamageReceivedTrigger().rate() <= 0 || effect.getReferencedSkills().size() != 1) { return null; }
		final var ref = effect.getReferencedSkills().getFirst();
		return ref.getSkillLevel() > 0 ? SkillData.getInstance().getExactSkill(ref.getSkillId(), ref.getSkillLevel()) : null;
	}

	static Skill receivedChainEnd(Skill root)
	{
		if (root == null || root.isPassive() || root.getTargetType() != TargetType.SELF || root.getAbnormalType() == AbnormalType.NONE)
		{ return null; }
		var stage = root;
		for (int depth = 0; depth < 8; depth++)
		{
			final var effect = receivedEffect(stage);
			final var child = receivedChild(effect);
			if (child == null || effect.getDamageReceivedTrigger().targetType() != TargetType.SELF || !child.isActive()
				|| child.isGMSkill() || !child.isContinuous() || child.getTargetType() != TargetType.SELF
				|| child.getAbnormalType() != root.getAbnormalType() || child.getAbnormalLevel() <= stage.getAbnormalLevel())
			{ return null; }
			final var next = receivedEffect(child);
			if (AcademyMechanics.bindings(child).stream().anyMatch(binding ->
				binding.execution() != AcademyMechanics.Execution.CAST && binding.execution() != AcademyMechanics.Execution.TOGGLE
					&& (next == null || binding.scope() != EffectScope.GENERAL
						|| binding.ordinal() != AcademyMechanics.ordinalOf(child, EffectScope.GENERAL, next))))
			{ return null; }
			if (next == null || next.getDamageReceivedTrigger().rate() == 0
				|| next.getReferencedSkills().stream().allMatch(ref -> ref.getSkillLevel() == 0))
			{ return depth > 0 ? child : null; }
			stage = child;
		}
		return null;
	}

	static Skill receivedConditionSource(Skill requested)
	{
		if (requested == null || requested.getLevel() != 1 || !requested.hasCastPreconditions()) { return null; }
		final int root = switch (requested.getId())
		{
			case 762 -> 761;
			case 785 -> 784;
			case 787 -> 786;
			case 789 -> 788;
			default -> 0;
		};
		return root == 0 ? null : SkillData.getInstance().getExactSkill(root, 1);
	}

	private static boolean prepareReceivedCondition(AcademyActors scene, Player actor, Creature target, Skill requested,
		int seconds, BooleanSupplier cancelled) throws InterruptedException
	{
		final var root = receivedConditionSource(requested);
		if (root == null || requested.checkCondition(actor, target, false, false)) { return true; }
		final var end = receivedChainEnd(root);
		if (end == null || end.getLevel() != 3 || !AcademyEffectTrace.privateOwner(actor) || seconds < 1
			|| !AcademyAcquisition066.prepare(actor, root).isEmpty() || !root.checkCondition(actor, actor, false, false)
			|| !actor.checkDoCastConditions(root) || actor.isCastingNow())
		{ return false; }
		final var threats = new ArrayList<Creature>();
		threats.addAll(scene.left());
		threats.addAll(scene.right());
		threats.addAll(scene.monsters());
		threats.removeIf(enemy -> !AcademyActors.opponents(actor, enemy) || enemy.isAlikeDead() || !actor.isAutoAttackable(enemy)
			|| !enemy.isInsideRadius2D(actor, 250));
		if (threats.isEmpty()) { return false; }
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		final boolean[] issued = { false };
		PlayerNativeWork.run(actor, "ACADEMY_RECEIVED_CONDITION_SEED", () ->
		{
			actor.setTarget(actor);
			issued[0] = actor.useMagic(root, false, false);
		});
		if (!issued[0]) { return false; }
		while (!actor.isAffectedBySkill(root.getId()) && !actor.isAffectedBySkill(end.getId()) && System.nanoTime() < until)
		{ checkStop(cancelled); Thread.sleep(20); }
		if (System.nanoTime() >= until) { return false; }
		final var started = new ArrayList<Creature>();
		try
		{
			for (var enemy : threats)
			{
				if (enemy.isInCombat() || enemy.isAttackingOrCastingNow()) { continue; }
				PlayerNativeWork.run(enemy, List.of(actor), "ACADEMY_RECEIVED_CONDITION_PRESSURE", () ->
				{
					if (enemy instanceof Attackable npc) { npc.addDamageHate(actor, 0, 1); }
					enemy.setTarget(actor);
					enemy.getAI().setIntention(Intention.ATTACK, actor);
				});
				started.add(enemy);
			}
			while (!actor.isAlikeDead() && System.nanoTime() < until)
			{
				checkStop(cancelled);
				final var observed = actor.getEffectList().getBuffInfoBySkillId(end.getId());
				if (observed != null && observed.isInUse() && observed.getEffector() == actor && observed.getSkill() == end
					&& !castingStatus(actor) && requested.checkCondition(actor, target, false, false))
				{ return true; }
				Thread.sleep(30);
			}
			return false;
		}
		finally
		{
			for (var enemy : started)
			{
				if (enemy.isAlikeDead() || enemy.getTarget() != actor) { continue; }
				PlayerNativeWork.run(enemy, List.of(actor), "ACADEMY_RECEIVED_CONDITION_SETTLED", () ->
				{
					enemy.abortAttack();
					enemy.abortCast();
					if (enemy instanceof Attackable npc) { npc.stopHating(actor); }
					enemy.getAI().setIntention(Intention.IDLE);
				});
			}
		}
	}

	static Map<String, Double> stats(Player p)
	{
		return new TreeMap<>(Map.of("P_ATK", p.getPAtk(null), "M_ATK", p.getMAtk(null, null), "P_DEF", p.getPDef(null),
			"M_DEF", p.getMDef(null, null), "MAX_HP", (double) p.getMaxHp(), "MAX_MP", (double) p.getMaxMp(),
			"MAX_CP", (double) p.getMaxCp(), "P_ATK_SPD", p.getPAtkSpd(), "RUN_SPEED", p.getRunSpeed()));
	}

	static Map<String, Double> optionStats(Player player)
	{
		final var stats = stats(player);
		stats.put("M_ATK_SPD", (double) player.getMAtkSpd());
		stats.put("ACCURACY_COMBAT", (double) player.getAccuracy());
		stats.put("EVASION_RATE", (double) player.getEvasionRate(null));
		stats.put("CRITICAL_RATE", (double) player.getCriticalHit(null, null));
		stats.put("MCRITICAL_RATE", (double) player.getMCriticalHit(null, null));
		stats.put("SHIELD_DEFENCE", (double) player.getShldDef());
		stats.put("REGENERATE_HP_RATE", Formulas.calcHpRegen(player, false));
		stats.put("REGENERATE_MP_RATE", Formulas.calcMpRegen(player, false));
		stats.put("REGENERATE_CP_RATE", Formulas.calcCpRegen(player));
		return stats;
	}

	static Map<String, Double> passiveStats(Player player, boolean equippedOption, boolean equipmentRank, boolean playerOpponent)
	{
		if (!equipmentRank) { return equippedOption ? optionStats(player) : stats(player); }
		final var stats = optionStats(player);
		stats.put("CLOAK_SLOT", player.getStat().canEquipCloak() ? 1d : 0d);
		stats.put("ATTACK_COUNT_MAX", player.calcStat(Stat.ATTACK_COUNT_MAX, 1, null, null));
		for (byte i = 0; i < 6; i++)
		{
			stats.put("ELEMENT_DEFENCE_" + i, (double) player.getDefenseElementValue(i));
		}
		for (var trait : TraitType.values())
		{
			stats.put("DEFENCE_TRAIT_" + trait.name(), (double) player.getStat().getDefenceTrait(trait));
		}
		if (playerOpponent)
		{
			for (var stat : List.of(Stat.PVP_PHYSICAL_DEF, Stat.PVP_PHYS_SKILL_DEF, Stat.PVP_MAGICAL_DEF,
				Stat.PVP_PHYSICAL_DMG, Stat.PVP_PHYS_SKILL_DMG, Stat.PVP_MAGICAL_DMG))
			{
				stats.put(stat.name(), player.calcStat(stat, 1, null, null));
			}
		}
		return stats;
	}

	static Map<String, Double> passiveStats(Player player, boolean equippedOption, boolean equipmentRank, boolean playerOpponent, boolean traits)
	{
		final var result = passiveStats(player, equippedOption, equipmentRank, playerOpponent);
		if (!traits) { return result; }
		final var stats = new TreeMap<>(result);
		final var stock = player.getStat();
		for (var trait : TraitType.values())
		{
			final int i = trait.ordinal();
			stats.put("ATTACK_TRAIT_" + trait.name(), (double) stock.getAttackTrait(trait));
			stats.put("DEFENCE_TRAIT_" + trait.name(), (double) stock.getDefenceTrait(trait));
			stats.put("ATTACK_TRAIT_COUNT_" + trait.name(), (double) stock.getAttackTraitsCount()[i]);
			stats.put("DEFENCE_TRAIT_COUNT_" + trait.name(), (double) stock.getDefenceTraitsCount()[i]);
			stats.put("TRAIT_IMMUNITY_" + trait.name(), (double) stock.getTraitsInvul()[i]);
		}
		return stats;
	}

	private static AcademyEffectTrace.Atom intrinsic(Player owner, Creature target, Skill skill, String handler, String phase,
		String operation, double before, double after)
	{
		return intrinsic(owner, owner, target, skill, handler, phase, operation, before, after);
	}

	private static AcademyEffectTrace.Atom intrinsic(Player owner, Creature source, Creature target, Skill skill, String handler, String phase,
		String operation, double before, double after)
	{
		return new AcademyEffectTrace.Atom(owner.getObjectId(), owner.getNativeWorkOwner().epoch(), source.getObjectId(), target.getObjectId(),
			owner.getInstanceId(), skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel(), -1, "INTRINSIC",
			handler, phase, operation, before, after);
	}

	static void checkStop(BooleanSupplier cancelled) throws InterruptedException
	{
		if (Thread.interrupted() || cancelled.getAsBoolean()) { throw new InterruptedException("Academy primitive stopped"); }
	}

	private static AcademyCampaign.Result refused(String reason)
	{ return new AcademyCampaign.Result("UNSUPPORTED_" + reason, List.of(), 0, 0, 0); }

	private AcademyScenario066() { }
}
