/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.combat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.MatchedPublication;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.MatchedDecision;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPaidSimAdvisor.Event;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.Refusal;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DamageReceipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.Target;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.tasks.creature.MagicUseTask;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.model.zone.ZoneType;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.TacticalPotion;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.TacticalWalk;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.ExplorationCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience.ExplorationEvent;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatAdvisor.ShotEvent;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Action;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Effect;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Kind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Scene;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Threat;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;

/** Read-only bridge from an admitted native actor to the shared individual planner. */
public final class PhantomTacticalDecision
{
	static double stockControlChance(int activationRate)
	{
		return activationRate > 0 ? Math.clamp(activationRate / 100.0, 0.1, 0.7) : 0.35;
	}

	private static final Logger LOGGER = Logger.getLogger(PhantomTacticalDecision.class.getName());
	private static final long PLAN_NANOS = 2_000_000L;
	private static final long TRAINING_PLAN_NANOS = 150_000_000L;
	private static final int WAIT_FOR_REUSE = -1;
	private static final int HEALING_POTION = -2;
	private static final int QUIET_REST = -3;
	private static final int COMBAT_SPACING = -4;
	private static final int COMBAT_RETREAT = -5;
	private static final long MAX_REUSE_WAIT_MILLIS = 650;
	private static final int LOCAL_OBSERVATION_LIMIT = 96;
	private static final AtomicLong NEXT_TRACE = new AtomicLong();
	private static final Calibration CALIBRATION = new Calibration(256);
	private static final long EXACT_CAST_DEFINITION = 1L << Integer.SIZE;
	private static final int MAX_ADVISOR_QUERIES = 4;
	private static final long ADVISOR_RESERVE_NANOS = 400_000;
	static final int RAID_DAMAGE_ROUTE = 9;
	static final int EPIC_DAMAGE_ROUTE = 10;

	/** Exact actor, profile lifetime, class and NPC spawn. Skill identity is unknown for this aggregate receipt. */
	public record Encounter(int actor, long epoch, int classId, int classIndex, Target target) { }
	public static final class Calibration
	{
		private record Sample(Encounter encounter, long sequence, long time, double ratio, int samples) { }
		private record SkillKey(int actor, long epoch, int classId, int classIndex, int instance, int npcId,
			int skillId, int level, int weaponObjectId) { }
		private record SkillSample(long sequence, long time, double ratio, int samples) { }
		private final LinkedHashMap<Integer, Sample> _samples = new LinkedHashMap<>(32, 0.75f, true);
		private final LinkedHashMap<SkillKey, SkillSample> _skillSamples = new LinkedHashMap<>(32, 0.75f, true);
		private final int _limit;

		public Calibration(int limit) { _limit = Math.clamp(limit, 1, 256); }

		public synchronized double estimate(Encounter encounter, DamageReceipt receipt, double prior, long now)
		{
			final var last = _samples.get(encounter.actor());
			final boolean same = last != null && last.encounter().equals(encounter) && now - last.time() <= 8_000_000_000L;
			if (!same && last != null) { _samples.remove(encounter.actor()); }
			if (receipt == null || receipt.actorObjectId() != encounter.actor() || receipt.epoch() != encounter.epoch()
				|| !encounter.target().equals(receipt.target()) || receipt.sequence() <= 0 || receipt.observedNanos() > now
				|| now - receipt.observedNanos() > 3_000_000_000L || receipt.hp() <= 0 || !Double.isFinite(receipt.hp())
				|| same && receipt.sequence() <= last.sequence())
			{
				return same ? corrected(prior, last) : prior;
			}
			final double interval = same ? (receipt.observedNanos() - last.time()) / 1_000_000_000.0 : 0;
			final boolean contiguous = same && receipt.sequence() == last.sequence() + 1 && interval >= 0.2 && interval <= 6;
			final double ratio = contiguous ? Math.clamp(receipt.hp() / interval / Math.max(1, prior), 0.5, 2) : 1;
			final var sample = new Sample(encounter, receipt.sequence(), receipt.observedNanos(),
				contiguous ? last.ratio() * 0.75 + ratio * 0.25 : 1, contiguous ? Math.min(16, last.samples() + 1) : 0);
			_samples.put(encounter.actor(), sample);
			if (_samples.size() > _limit) { _samples.pollFirstEntry(); }
			return corrected(prior, sample);
		}

		private static double corrected(double prior, Sample sample)
		{
			return prior * (1 + (sample.ratio() - 1) * sample.samples() / (sample.samples() + 3));
		}

		public synchronized double skillMultiplier(Encounter encounter, int npcId, int skillId, int level,
			int weaponObjectId, double expected, DamageReceipt receipt, long now)
		{
			if (!Double.isFinite(expected) || expected <= 0) { return 1; }
			final var key = new SkillKey(encounter.actor(), encounter.epoch(), encounter.classId(), encounter.classIndex(),
				encounter.target().instanceId(), npcId, skillId, level, weaponObjectId);
			var sample = _skillSamples.get(key);
			if (sample != null && now - sample.time() > 30_000_000_000L)
			{
				_skillSamples.remove(key);
				sample = null;
			}
			final var skill = receipt == null ? null : receipt.skill();
			if (skill != null && receipt.actorObjectId() == key.actor() && receipt.epoch() == key.epoch()
				&& encounter.target().equals(receipt.target()) && receipt.sequence() > (sample == null ? 0 : sample.sequence())
				&& receipt.observedNanos() <= now && now - receipt.observedNanos() <= 3_000_000_000L
				&& Double.isFinite(receipt.hp()) && receipt.hp() > 0 && skill.skillId() == key.skillId()
				&& skill.skillLevel() == key.level() && skill.classId() == key.classId() && skill.classIndex() == key.classIndex()
				&& skill.weaponObjectId() == key.weaponObjectId())
			{
				final double ratio = Math.clamp(receipt.hp() / expected, 0.5, 2);
				sample = new SkillSample(receipt.sequence(), receipt.observedNanos(),
					sample == null ? ratio : sample.ratio() * 0.75 + ratio * 0.25,
					sample == null ? 1 : Math.min(16, sample.samples() + 1));
				_skillSamples.put(key, sample);
				if (_skillSamples.size() > _limit) { _skillSamples.pollFirstEntry(); }
			}
			return sample == null ? 1 : 1 + (sample.ratio() - 1) * sample.samples() / (sample.samples() + 3);
		}
	}

	private record DamageContext(Encounter encounter, int npcId, int weaponObjectId, DamageReceipt receipt, long now) { }
	private record ExperienceFrame(PhantomCombatExperience memory, long profile, PhantomCombatExperience.Context context,
		Encounter encounter, DamageContext damage, long now, long millis, java.util.Map<Integer, ExperienceTrial> trials)
	{
	}
	private enum TrialKind { DIRECT, SLEEP, PERIODIC }
	private record ExperienceTrial(ExperienceFrame frame, long definition, double expected, int rank, TrialKind kind, int nativeShots,
		DecisionForecast shot)
	{
		ExperienceTrial(ExperienceFrame frame, long definition, double expected, int rank, TrialKind kind)
		{
			this(frame, definition, expected, rank, kind, -1, null);
		}
	}
	private record LocalSource(Creature creature, boolean incoming) { }
	private record LocalThreats(List<LocalSource> sources, boolean truncated) { }
	private record ShotFacts(boolean magic, double offense, double power, double defense)
	{
		double prior(DirectShot mode)
		{
			final int boost = switch (mode) { case NONE -> 1; case SS, SPS -> 2; case BSS -> 4; };
			return plainDirectDamage(magic, offense * boost, power, defense);
		}
	}
	private record ShotForecast(PhantomNativeShotContext.State state, ShotFacts facts, PhantomSkillInventory.Composition composition)
	{
		double prior() { return facts.prior(state.mode()); }

		boolean dispatchCurrent(Player player, Creature target, Skill skill)
		{
			return state.equals(PhantomNativeShotContext.capture(player, skill, facts.magic()).state())
				&& effectCurrent(player, target, skill);
		}

		boolean effectCurrent(Player player, Creature target, Skill skill)
		{
			return target instanceof Monster monster && advisorEncounter(player, monster, true) == null
				&& !monster.isCastingNow() && player.getActiveWeaponInstance() == state.weapon()
				&& skill.matchesScalarWeaponConditions(player.getActiveWeaponItem())
				&& facts.equals(shotFacts(player, target, skill, facts.magic()))
				&& advisorSkill(target, skill, composition, prior());
		}
	}
	private record DecisionForecast(Skill skill, PhantomCombatKnowledgeStore.Query query, PhantomCombatKnowledgeStore.Generation generation,
		double stock, DamageReceipt previousHit, ShotForecast shot, boolean learned) { }
	private record MatchedChoice(PhantomNativeCombatAdvisor advisor, MatchedPublication publication,
		PhantomCombatMatchedProjection.Context context, Action opening, boolean compatible, java.util.concurrent.atomic.AtomicBoolean applied,
		PaidChoice paid)
	{
		void record(MatchedDecision event, MatchedDecision exact, MatchedDecision distance)
		{
			if (paid != null)
			{
				paid.advisor().record(event == MatchedDecision.SELECTED ? Event.SELECTED : Event.SUBMITTED);
				return;
			}
			advisor.matchedDecision(publication, event);
			advisor.matchedDecision(publication, compatible ? distance : exact);
		}

		void appliedOnce()
		{
			if (applied.compareAndSet(false, true))
			{
				if (paid != null) { paid.advisor().applied(paid.source(), paid.context().channel(opening.id()).mode()); }
				else { advisor.matchedDecision(publication, compatible ? MatchedDecision.COMPATIBLE_APPLIED : MatchedDecision.EXACT_APPLIED); }
			}
		}

		int weaponObjectId() { return paid == null ? context.weaponObjectId() : paid.context().weapon().getObjectId(); }
	}

	private record PaidChoice(PhantomPaidSimAdvisor advisor, PhantomPaidSimAdvisor.Generation generation, PhantomShotSimIndex.Row source,
		PhantomPaidCombatProjection.Context context)
	{
		boolean witnessedDebit(Player actor, PhantomPaidCombatProjection.Channel used)
		{
			final var other = used == context.physical() ? context.magic() : context.physical();
			return sameReserve(actor, used, used.count() - used.cost()) && sameReserve(actor, other, other.count());
		}
	}

	/** Relates the existing native HP witness to launch, impact and recharge of the same opening. */
	private static final class ReserveReceipt implements Runnable
	{
		private final MatchedChoice match;
		private final PaidChoice paid;
		private final Player actor;
		private final Monster target;
		private final long spawn;
		private final long priorDamage;
		private final PhantomReserveShots055.Stock used, other;
		private final PhantomReserveShots055.Channel launch, impact;
		private final DirectShot shot;
		private boolean launched, hit;

		ReserveReceipt(MatchedChoice match, Player actor, Monster target, boolean magic)
		{
			this.match = match;
			this.actor = actor;
			this.target = target;
			spawn = generation(target);
			paid = match.paid();
			final var regime = paid.context().reserve();
			final var prior = regime.owner().evidence().lastDamage();
			priorDamage = prior == null ? 0 : prior.sequence();
			used = magic ? regime.magic() : regime.physical();
			other = magic ? regime.physical() : regime.magic();
			launch = used.state() == null ? null : used.state().prepare(regime.prepares());
			impact = launch == null || match.opening().id() == 0 ? launch : launch.beforeSkillImpact();
			shot = impact != null && impact.charged() ? used.mode() : DirectShot.NONE;
		}

		private boolean matches(PhantomReserveShots055.Channel expected)
		{
			final var owner = paid.context().reserve().owner();
			final var unaffected = other.state();
			final int active = (expected != null && expected.auto() ? 1 : 0) + (unaffected != null && unaffected.auto() ? 1 : 0);
			return paid.advisor().current() == paid.generation() && actor.getNativeWorkOwner() == owner && owner.isCurrent()
				&& !owner.sealed() && owner.nativeObservationHealthy() && actor.getActiveWeaponInstance() == paid.context().weapon()
				&& actor.getTarget() == target && target.getInstanceId() == actor.getInstanceId() && generation(target) == spawn
				&& actor.getAutoSoulShot().size() == active && PlayerNativeEvidence.directShotFlags(paid.context().weapon())
					== (PhantomReserveShots055.flag(used, expected) | PhantomReserveShots055.flag(other, unaffected))
				&& PhantomReserveShots055.matches(actor, used, expected) && PhantomReserveShots055.matches(actor, other, unaffected);
		}

		void launched() { launched = matches(launch); }
		boolean skillImpact() { return launched && matches(impact); }
		void finishedSkill(Skill skill, PlayerNativeEvidence.CastIdentity cast, boolean witnessedImpact, boolean timed)
		{
			final var owner = paid.context().reserve().owner();
			final var damage = owner.evidence().lastDamage();
			if (damage == null || damage.sequence() <= priorDamage || damage.hp() <= 0 || damage.actorObjectId() != actor.getObjectId()
				|| damage.epoch() != owner.epoch() || !damage.target().equals(target.getNativeEvidenceTarget())) { return; }
			final var hitSkill = damage.skill();
			if (hitSkill == null || hitSkill.cast() != cast || hitSkill.skillId() != skill.getId() || hitSkill.skillLevel() != skill.getLevel()
				|| hitSkill.classId() != actor.getActiveClass() || hitSkill.classIndex() != actor.getClassIndex()
				|| hitSkill.weaponObjectId() != paid.context().weapon().getObjectId()) { return; }
			if (!witnessedImpact || hitSkill.actualShot() != shot) { paid.advisor().record(Event.RECEIPT_MISMATCH); return; }
			run();
			finished(timed);
		}
		@Override public void run() { hit = true; }

		void finished(boolean timed)
		{
			if (!hit) { return; }
			final var after = impact == null ? null : match.opening().id() == 0 ? impact.afterBasic(true) : impact.afterSkillImpact().finishSkill(timed);
			if (!launched || !matches(after)) { paid.advisor().record(Event.RECEIPT_MISMATCH); return; }
			if (match.applied().compareAndSet(false, true))
			{
				paid.advisor().appliedReserve(paid.source(), shot, used.itemId(), used.state(), impact, after);
			}
		}
	}
	private static final ThreadLocal<Choice> MATCHED_DISPATCH = new ThreadLocal<>();

	private static final class ShotImpactAdmission
	{
		volatile boolean nativeEvidence;
		volatile boolean paidSimEvidence;
	}

	private static final class AdvisorPlan
	{
		final PhantomNativeCombatAdvisor advisor;
		final long deadline;
		final List<DecisionForecast> forecasts = new ArrayList<>(MAX_ADVISOR_QUERIES);
		int attempts;

		AdvisorPlan(PhantomNativeCombatAdvisor advisor, long deadline)
		{
			this.advisor = advisor;
			this.deadline = deadline;
		}

		boolean admit()
		{
			if (attempts >= MAX_ADVISOR_QUERIES || deadline - System.nanoTime() < ADVISOR_RESERVE_NANOS)
			{
				advisor.deadline();
				return false;
			}
			attempts++;
			return true;
		}
	}

	public record Choice(Skill skill, int classId, int classIndex, PlayerNativeWork.Owner owner,
		int instance, int targetObjectId, long spawnGeneration, PhantomTacticalCombat.Decision decision, long elapsedNanos,
		TacticalPotion potion, TacticalWalk walk, ExperienceTrial experience, boolean experimental, boolean nativeAdvised,
		List<DecisionForecast> nativeForecasts, MatchedChoice matched, PhantomUtilityAdvisor058.Advice utility,
		PhantomOrdinaryActionForecast.Projection ordinaryAction,
		List<PhantomOrdinaryActionForecast.Projection> comparedActions, AcademyTactics.Projection academy,
		AcademyKnowledge academyPublication, boolean privateTraining, AcademyTactics.Comparison academyComparison, AcademyFollowup academyFollowup)
	{
		public boolean ordinaryCompared() { return !comparedActions.isEmpty(); }

		public boolean attack() { return decision.first().id() == 0; }
		public boolean waiting() { return decision.first().id() == WAIT_FOR_REUSE; }
		public boolean resting() { return decision.first().id() == QUIET_REST; }
		public boolean matchedAdvised() { return matched != null; }
		public boolean soloUtilityAdvised() { return utility != null; }
		public boolean openingAdvised() { return utility != null && utility.verified060() != null; }

		/** Called only by a receipt from the scoped native effect and its actual resource debit. */
		public Runnable soloUtilityEffectReceipt()
		{
			if (utility == null || !openingAdvised() && !utility.owner().is059(utility)
				|| utility.opening().kind() != PhantomSoloUtility058.Support.DEFENSE)
			{ return null; }
			final var received = new java.util.concurrent.atomic.AtomicBoolean();
			return () ->
			{
				if (utility.current() && received.compareAndSet(false, true))
				{ utility.owner().event(openingAdvised() ? PhantomUtilityAdvisor058.Event.NATIVE_060 : PhantomUtilityAdvisor058.Event.NATIVE_EFFECT); }
			};
		}

		public boolean soloUtilityCurrentAfterLaunch(Player player, Creature target)
		{
			return currentWithoutMatched(player, target) && (utility == null || utility.current());
		}
		public boolean dispatchMatched(java.util.function.BooleanSupplier dispatch, boolean skipped)
		{
			if (matched == null && !openingAdvised() && ordinaryAction == null && (academyComparison == null
				|| academyComparison.product() == AcademyKnowledge.Product.CHOICE || !attack() || privateTraining)) { return dispatch.getAsBoolean(); }
			final java.util.function.BooleanSupplier scopedDispatch = () ->
			{
				final var previous = MATCHED_DISPATCH.get();
				MATCHED_DISPATCH.set(this);
				try { return dispatch.getAsBoolean(); }
				finally
				{
					if (previous == null) { MATCHED_DISPATCH.remove(); }
					else { MATCHED_DISPATCH.set(previous); }
				}
			};
			if (matched == null && !openingAdvised()) { return scopedDispatch.getAsBoolean(); }
			if (matched == null) { return PhantomSimCompatibility052.dispatch(scopedDispatch, skipped); }
			return matched.paid() == null ? matched.advisor().dispatchMatched(matched.publication(), scopedDispatch, skipped)
				: matched.paid().advisor().dispatch(matched.paid().generation(), scopedDispatch, skipped);
		}

		public boolean current(Player player, Creature target)
		{
			return currentWithoutMatched(player, target) && (matched == null || currentMatched(matched, player, target))
				&& (utility == null || target instanceof Monster monster && currentUtility(player, monster, owner, utility));
		}

		private boolean currentWithoutMatched(Player player, Creature target)
		{
			return owner != null && owner.player() == player && owner.isCurrent() && !owner.sealed()
				&& (academyPublication == null || privateTraining || academyPublication == AcademyTactics.live())
				&& (academy == null || (potion != null ? academy.componentContext().equals(AcademyTactics.itemComponentKey(player, player, potion.effectSkill(), potion.itemId()))
					: academy.current(player, target, target.isPlayable(), skill)))
				&& (academyComparison == null || academyComparison.current(player, target))
				&& (academyFollowup == null || academyFollowup.current(player, target, academyPublication))
				&& player.getNativeWorkOwner() == owner && player.getActiveClass() == classId && player.getClassIndex() == classIndex
				&& !player.isAlikeDead() && !player.isTeleporting() && !player.hasPendingOwnedStore()
				&& instance == player.getInstanceId() && instance == target.getInstanceId()
				&& targetObjectId == target.getObjectId() && World.getInstance().findObject(targetObjectId) == target
				&& !target.isAlikeDead() && target.isTargetable() && !target.isInvul() && spawnGeneration == generation(target)
				&& (skill == null || (privateTraining ? AcademyTactics.trainingSkill(player, skill.getId()) : player.getKnownSkill(skill.getId())) == skill)
				&& (ordinaryAction == null || matched != null || utility != null
					|| target instanceof Monster monster && ordinaryAction.dispatchCurrent(player, monster))
				&& (comparedActions.isEmpty() || target instanceof Monster monster
					&& comparedActions.stream().allMatch(projection -> projection.comparisonCurrent(player, monster)))
				&& currentForecasts(player, target, owner, nativeForecasts)
				&& (walk == null || L2jCombatBackend.tacticalWalkAnchored(player, target, walk))
				&& resourceChoiceCurrent(player)
				&& (!waiting() || quietForRest(player, target))
				&& (!resting() || canSit(player) && quietForRest(player, target));
		}

		private boolean resourceChoiceCurrent(Player player)
		{
			final Action action = decision.first();
			if (!action.resourceFirst()) { return true; }
			final int maximumSouls = action.effects().stream().anyMatch(effect -> effect.kind() == Kind.SOUL)
				? (int) player.calcStat(Stat.MAX_SOULS, 0, null, null) : Integer.MAX_VALUE;
			return action.usefulAtResources(player.getCharges(), player.getChargedSouls(), maximumSouls);
		}
	}

	private PhantomTacticalDecision() { }

	public static Choice choose(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		LongFunction<TacticalPotion> healingPotion, boolean allowRest, boolean allowWalk)
	{
		return choose(player, target, pvp, normalAttack, admitted, healingPotion, allowRest, allowWalk, 0, false);
	}

	public static Choice choose(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		LongFunction<TacticalPotion> healingPotion, boolean allowRest, boolean allowWalk, long profile, boolean ordinary)
	{
		return choose(player, target, pvp, normalAttack, admitted, healingPotion, allowRest, allowWalk, profile, ordinary, null, null, false);
	}

	/** Training sees the same candidates and beam as live. Only the standalone owner's roster authorizes team PvP. */
	public static Choice chooseTraining(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		AcademyKnowledge knowledge, Predicate<Creature> owned)
	{
		return chooseTraining(player, target, pvp, normalAttack, admitted, knowledge, owned, false);
	}

	public static Choice chooseTrainingOpening(Player player, Creature target, boolean normalAttack, Predicate<Skill> admitted,
		AcademyKnowledge knowledge, Predicate<Creature> owned)
	{
		return chooseTraining(player, target, target.isPlayer(), normalAttack, admitted, knowledge, owned, true);
	}

	public record TrainingFrame(Scene scene, List<Action> actions)
	{
		public TrainingFrame { actions = List.copyOf(actions); }
	}

	/** Read the same legal opening projections from a private training scene without acting on the result. */
	public static TrainingFrame captureTrainingOpening(Player player, Creature target, boolean normalAttack, Predicate<Skill> admitted,
		Predicate<Creature> owned)
	{
		final TrainingFrame[] capture = new TrainingFrame[1];
		chooseTraining(player, target, target.isPlayer(), normalAttack, admitted, AcademyKnowledge.empty(), owned, true,
			frame -> capture[0] = frame);
		return capture[0];
	}

	/** Separate diagnostic scenario: actual roster members are assumed to engage, using their current stock threat facts. */
	public static List<Source> captureTrainingPressure(Player player, Creature target, List<? extends Creature> opponents,
		Predicate<Creature> owned)
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || org.l2jmobius.commons.database.DatabaseFactory.isInitialized()
			|| !owned.test(player) || !player.hasHeadlessOutboundSession() || player.getInstanceId() <= 0
			|| opponents.size() < 2 || opponents.size() > PhantomTacticalCombat.MAX_SOURCES || !opponents.contains(target)) { return List.of(); }
		final long deadline = System.nanoTime() + TRAINING_PLAN_NANOS;
		final var sources = new ArrayList<Source>(opponents.size());
		final var seen = new HashSet<Integer>();
		for (Creature opponent : opponents)
		{
			if (System.nanoTime() - deadline >= 0 || !owned.test(opponent) || !validSource(player, opponent)
				|| !seen.add(opponent.getObjectId())) { return List.of(); }
			sources.add(source(player, opponent, observedPlayer(player, opponent), true, opponent == target, null, deadline));
		}
		return System.nanoTime() - deadline >= 0 ? List.of() : List.copyOf(sources);
	}

	private static Choice chooseTraining(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		AcademyKnowledge knowledge, Predicate<Creature> owned, boolean opening)
	{
		return chooseTraining(player, target, pvp, normalAttack, admitted, knowledge, owned, opening, null);
	}

	private static Choice chooseTraining(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		AcademyKnowledge knowledge, Predicate<Creature> owned, boolean opening, java.util.function.Consumer<TrainingFrame> capture)
	{
		if (!Boolean.getBoolean("phantom.academy.standalone") || org.l2jmobius.commons.database.DatabaseFactory.isInitialized()
			|| !owned.test(player) || !owned.test(target) || !player.hasHeadlessOutboundSession()
			|| player.getInstanceId() <= 0 || player.isInParty() && !player.getParty().getMembers().stream().allMatch(owned)) { return null; }
		final var weapon = player.getActiveWeaponItem();
		final boolean payable = weapon == null || !weapon.isRange() || PhantomDirectCombat057.ammo(player, weapon).refusal() == null
			&& player.getCurrentMp() >= PhantomDirectCombat057.rangedMp(player, weapon);
		final var form = player.getTransformation();
		return choose(player, target, pvp, normalAttack && payable && !player.isAttackDisabled() && (form == null || form.canAttack()), admitted,
			opening ? _ -> null : deadline -> L2jCombatBackend.tacticalHealingPotion(player, 0, deadline),
			false, !opening, 0, false, null, knowledge, true, capture);
	}

	static double npcNormalDamage(Player player, Monster target, double attack, double defence)
	{
		return 70 * attack / defence * Formulas.calcAttackTraitBonus(player, target) * Formulas.calcAttributeBonus(player, target, null);
	}

	static Choice chooseRaid(Player player, Monster target, PhantomRaidCombatRequest request, boolean normalAttack,
		Predicate<Skill> admitted, LongFunction<TacticalPotion> healingPotion)
	{
		return choose(player, target, false, normalAttack, admitted, healingPotion, false, false, request.profileId(), false, request, null, false);
	}

	private static Choice choose(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		LongFunction<TacticalPotion> healingPotion, boolean allowRest, boolean allowWalk, long profile, boolean ordinary, PhantomRaidCombatRequest raid,
		AcademyKnowledge staged, boolean privateTraining)
	{
		return choose(player, target, pvp, normalAttack, admitted, healingPotion, allowRest, allowWalk, profile, ordinary, raid,
			staged, privateTraining, null);
	}

	private static Choice choose(Player player, Creature target, boolean pvp, boolean normalAttack, Predicate<Skill> admitted,
		LongFunction<TacticalPotion> healingPotion, boolean allowRest, boolean allowWalk, long profile, boolean ordinary, PhantomRaidCombatRequest raid,
		AcademyKnowledge staged, boolean privateTraining, java.util.function.Consumer<TrainingFrame> capture)
	{
		final var owner = player.getNativeWorkOwner();
		if (owner == null || !owner.isCurrent() || owner.sealed() || owner.player() != player
			|| !privateTraining && player.isInParty() && (ordinary || pvp)
			|| player.isAllSkillsDisabled() || !privateTraining && player.isTransformed() || player.isAlikeDead() || target.isAlikeDead()
			|| player.getInstanceId() != target.getInstanceId() || player.getSkills().size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS)
		{
			return null;
		}
		final long started = System.nanoTime();
		final long deadline = started + (privateTraining ? TRAINING_PLAN_NANOS : PLAN_NANOS);
		final int classId = player.getActiveClass(), classIndex = player.getClassIndex();
		final long spawn = generation(target);
		final var geo = GeoEngine.getInstance();
		final boolean visible = geo.hasGeo(player.getX(), player.getY()) && geo.hasGeo(target.getX(), target.getY()) && geo.canSeeTarget(player, target);
		if (!visible) { return null; }
		final double distance = player.calculateDistance3D(target);
		final var opponent = target.isPlayable() ? PhantomOpponentObservation.observe(player, target) : null;
		final double pDef = opponent == null ? Math.max(1, target.getPDef(player)) : opponent.physicalDefense();
		final double mDef = opponent == null ? Math.max(1, target.getMDef(player, null)) : opponent.magicalDefense();
		final double patk = player.getPAtk(opponent == null ? target : null);
		final var academy = privateTraining ? staged : AcademyTactics.live();
		final var activeWeapon = player.getActiveWeaponItem();
		final var rangedZone = normalAttack && !pvp && academy != null && academy.products() && target instanceof Monster monster
			&& activeWeapon != null && activeWeapon.isRange() && System.nanoTime() - deadline < 0
			? AcademyTactics.plainsRangedForecast(player, monster, ZoneManager.getInstance().getZones(player), academy, deadline, true) : null;
		final double hit = rangedZone != null ? rangedZone.hit()
			: target instanceof Monster monster ? npcNormalDamage(player, monster, patk, pDef) : 70 * patk / pDef;
		final var zoneTiming = academy != null && academy.products() && !pvp
			? zoneAttackTiming(player, ZoneManager.getInstance().getZones(player), academy, deadline, true) : null;
		final double normalSeconds = zoneTiming == null ? AcademyTactics.normalAttackSeconds(player.getPAtkSpd()) : zoneTiming.seconds();
		final var context = scene(player, target, owner, pvp, opponent, hit / normalSeconds, deadline, academy);
		final DamageContext damageContext;
		if (!pvp && target instanceof Monster monster && owner.nativeObservationHealthy() && owner.evidence() != null)
		{
			final var weapon = player.getActiveWeaponInstance();
			damageContext = new DamageContext(new Encounter(player.getObjectId(), owner.epoch(), classId, classIndex,
				monster.getNativeEvidenceTarget()), monster.getId(), weapon == null ? 0 : weapon.getObjectId(),
				owner.evidence().lastDamage(), started);
		}
		else
		{
			damageContext = null;
		}
		final var experience = experienceFrame(player, target, pvp ? opponent : null, owner,
			distance, profile, ordinary, damageContext, context, started, raid);
		final var advisor = advisorPlan(player, target, context, experience, deadline);
		final var actions = new ArrayList<Action>();
		final var previouslyAdjusted = academy != null && academy.products() ? new HashSet<Integer>() : null;
		final var recoveryProjections = previouslyAdjusted == null ? null : new java.util.HashMap<Integer, AcademyTactics.Projection>();
		int recoveryQueries = 0;
		final double normalRange = player.getPhysicalAttackRange() + player.getCollisionRadius() + target.getTemplate().getCollisionRadius();
		if (normalAttack && !player.isAttackDisabled() && distance <= normalRange)
		{
			actions.add(new Action(0, 0, true, true, normalSeconds, normalSeconds, 0, 0, 0, 0, 0, false,
				List.of(new Effect(Kind.PHYSICAL, hit, 0, 0.85)), 0, normalRange, 0));
		}
		final var skills = new ArrayList<>(privateTraining && player.getTransformation() != null ? AcademyTactics.trainingSkills(player) : player.getAllSkills());
		if (skills.size() > PhantomNativeCombatCapability.MAXIMUM_SKILLS) { return null; }
		skills.sort(Comparator.comparingInt(Skill::getId));
		for (Skill skill : skills)
		{
			if (System.nanoTime() - deadline >= 0) { return null; }
			final var facts = PhantomSkillInventory.composition(skill);
			final boolean recovery = recoveryQueries < 12 && AcademyTactics.selfRecoveryRank(academy, skill);
			if ((!recovery && !estimable(skill, facts)) || !admitted.test(skill)
				|| ordinary && target instanceof Monster && skill.isDamage() && skill.blockedByStockEquipment(player)) { continue; }
			final AcademyTactics.SelfRecovery forecast;
			if (recovery)
			{
				recoveryQueries++;
				forecast = AcademyTactics.selfRecovery(academy, player, skill);
				if (forecast == null || !pvp && forecast.effect().kind() == Kind.CP_RECOVERY) { continue; }
			}
			else { forecast = null; }
			// Raid forecasts use learned damage only when a cast has exact native attribution.
			final Action action = project(player, target, skill, facts, pvp, opponent, distance, patk, pDef, mDef,
				raid == null ? damageContext : null, experience, advisor, previouslyAdjusted, forecast);
			if (action != null)
			{
				actions.add(action);
				if (forecast != null) { recoveryProjections.put(skill.getId(), forecast.projection()); }
			}
		}
		final TacticalPotion potion = System.nanoTime() - deadline < 0 && context.sources().stream().anyMatch(Source::incoming)
			? healingPotion.apply(deadline) : null;
		if (potion != null)
		{
			final double reservePrice = 0.04 + 0.08 / Math.min(8, potion.stock());
			final var forecast = AcademyTactics.potionTick(player, potion, academy);
			actions.add(new Action(HEALING_POTION, HEALING_POTION, true, true, 0.15, 6, 0, 0, reservePrice, 0, 0, false,
				List.of(forecast == null ? new Effect(Kind.HEAL_OVER_TIME, potion.firstTickHp(), potion.firstTickDelay(), 1) : forecast.effect())));
			if (forecast != null) { recoveryProjections.put(HEALING_POTION, forecast.projection()); }
		}
		TacticalWalk spacing = null;
		TacticalWalk retreat = null;
		if (allowWalk && !context.truncated() && System.nanoTime() - deadline < 0
			&& context.sources().stream().anyMatch(source -> source.primary() && source.incoming()))
		{
			final var threat = PhantomTacticalCombat.threat(context);
			if (!pvp && threat.dangerSeconds() < 5 && threat.neutralizeSeconds() > threat.dangerSeconds())
			{
				retreat = L2jCombatBackend.previewTacticalWalk(player, target, false, true, 0, deadline, academy);
				if (retreat != null)
				{
					actions.add(Action.walk(COMBAT_RETREAT, Kind.RETREAT, true, retreat.seconds(), retreat.gapSeconds(), retreat.destinationRange()));
				}
			}
			if (distance < 200 && System.nanoTime() - deadline < 0)
			{
				final double reach = actions.stream().filter(action -> action.projectable() && !action.redundant() && action.engagesPrimary())
					.mapToDouble(Action::maximumRange).max().orElse(0);
				spacing = L2jCombatBackend.previewTacticalWalk(player, target, pvp, false, reach, deadline, academy);
				if (spacing != null)
				{
					actions.add(Action.walk(COMBAT_SPACING, Kind.MOVE, true, spacing.seconds(), spacing.gapSeconds(), spacing.destinationRange()));
				}
			}
		}
		if (actions.isEmpty()) { return null; }
		if (!context.truncated() && !player.isMoving() && !player.isAttackingOrCastingNow()
			&& context.sources().stream().noneMatch(Source::incoming) && !(opponent == null ? target.isCastingNow() : opponent.casting()))
		{
			final double nextReuse = actions.stream().filter(action -> action.projectable() && !action.redundant() && action.availableAfter() > 0)
				.mapToDouble(Action::availableAfter).min().orElse(0);
			final boolean rest = allowRest && !pvp && canSit(player);
			if ((nextReuse > 0 || rest) && System.nanoTime() - deadline < 0 && quiet(player, target, deadline))
			{
				if (nextReuse > 0)
				{
					actions.add(new Action(WAIT_FOR_REUSE, WAIT_FOR_REUSE, true, false, nextReuse, nextReuse,
						0, 0, 0, 0, 0, false, List.of(new Effect(Kind.WAIT, 0, 0, 1))));
				}
				if (rest && System.nanoTime() - deadline < 0)
				{
					// One native regeneration interval. Credit only the improvement over standing.
					final double hp = Math.max(0, Formulas.calcHpRegen(player, true) - Formulas.calcHpRegen(player, false));
					final double mp = Math.max(0, Formulas.calcMpRegen(player, true) - Formulas.calcMpRegen(player, false));
					if (hp > 0 || mp > 0)
					{
						actions.add(new Action(QUIET_REST, QUIET_REST, true, false, 5.5, 5.5, 0, 0, 0, 0, 0, false,
							List.of(new Effect(Kind.REST, hp, 0, 1), new Effect(Kind.MP_RECOVERY, mp, 0, 1))));
					}
				}
			}
		}
		final var projections = academy != null || privateTraining ? AcademyTactics.project(player, target, pvp, actions, academy, id -> previouslyAdjusted != null && !previouslyAdjusted.contains(id))
			: java.util.Map.<Integer, AcademyTactics.Projection>of();
		if (recoveryProjections != null) { projections.putAll(recoveryProjections); }
		if (capture != null)
		{
			if (System.nanoTime() - deadline < 0) { capture.accept(new TrainingFrame(context, actions)); }
			return null;
		}
		final var baseline = PhantomTacticalCombat.choose(context, actions, System::nanoTime, deadline);
		final var exploratory = explore(ordinary, player, target, context, actions, baseline, experience, deadline);
		final var forecasts = advisor == null ? List.<DecisionForecast>of() : List.copyOf(advisor.forecasts);
		var matched = matchedChoice(player, target, context, actions, baseline, experience, deadline, exploratory != baseline, forecasts, ordinary);
		var utility = !pvp && raid == null && exploratory == baseline
			? utilityChoice(player, target, context, baseline, experience, admitted, normalAttack, ordinary, deadline) : null;
		if (utility != null && matched != null)
		{
			if (utility.mechanical() != null)
			{
				// A new equivalent fallback cannot displace an admitted historical match.
				utility = null;
			}
			else
			{
				final boolean conflict = utility.opening().kind() == PhantomSoloUtility058.Support.DIRECT_DAMAGE
					&& utility.opening().id() != matched.opening().id();
				matched = null;
				if (conflict) { utility = null; }
			}
		}
		final Action learned = utility != null ? utilityAction(utility.facts()) : matched == null ? null : matched.opening();
		final var actionForecasts = ordinary && target instanceof Monster monster && PhantomOrdinaryActionForecast.enabled()
			&& experience != null && experience.memory().nativeAdvisor() != null
			&& advisorScene(player, monster, context, true) == null
			? ordinaryForecasts(player, monster, skills, actions, deadline, experience.memory().nativeAdvisor())
			: java.util.Map.<Integer, PhantomOrdinaryActionForecast.Projection>of();
		final var compared = learned == null && exploratory == baseline && !actionForecasts.isEmpty()
			? compareOrdinaryForecasts(context, actions, baseline, actionForecasts, deadline) : exploratory;
		var decision = learned == null ? compared : new PhantomTacticalCombat.Decision(learned, baseline.threat(),
			baseline.expansions(), false, List.of(learned.id()));
		if (decision.first() == null) { return null; }
		AcademyTactics.Comparison academyComparison = null;
		AcademyFollowup followup = null;
		// Native and historical decisions retain precedence. In the remaining branch both openings must still be feasible.
		if (academy != null && learned == null && compared == baseline && actionForecasts.isEmpty() && forecasts.isEmpty()
			&& !baseline.budgetLimited() && System.nanoTime() < deadline)
		{
			final var offered = owner.evidence() == null ? null : owner.evidence().academyFollowup();
			if (offered != null && offered.current(player, target, academy))
			{
				final var next = actions.stream().filter(a -> a.id() == offered.next() && a.ready() && a.projectable()).findFirst().orElse(null);
				final double stockScore = PhantomTacticalCombat.openingUtility(context, baseline.threat(), baseline.first());
				if (next != null && PhantomTacticalCombat.openingUtility(context, baseline.threat(), next) + .10 * Math.max(1, Math.abs(stockScore)) >= stockScore)
				{
					followup = offered;
					decision = new PhantomTacticalCombat.Decision(next, baseline.threat(), baseline.expansions(), false, List.of(next.id()));
				}
			}
			academyComparison = followup != null ? null : AcademyTactics.comparison(academy, player, target, false, baseline.first().id(),
				id -> actions.stream().anyMatch(action -> action.id() == id
					&& Double.isFinite(PhantomTacticalCombat.openingUtility(context, baseline.threat(), action))));
			if (academyComparison != null && academyComparison.preference() != 0 && academyComparison.winner() != baseline.first().id())
			{
				final int winner = academyComparison.winner();
				final Action alternative = actions.stream().filter(action -> action.id() == winner).findFirst().orElseThrow();
				final double originalScore = PhantomTacticalCombat.openingUtility(context, baseline.threat(), baseline.first());
				final double alternativeScore = PhantomTacticalCombat.openingUtility(context, baseline.threat(), alternative);
				if (alternativeScore + .10 * Math.max(1, Math.abs(alternativeScore)) > originalScore)
				{
					decision = new PhantomTacticalCombat.Decision(alternative, baseline.threat(), baseline.expansions(), false, academyComparison.projectedActions(winner));
				}
			}
			else if (academyComparison != null && academyComparison.preference() != 0 && academyComparison.product() != AcademyKnowledge.Product.CHOICE)
			{
				decision = new PhantomTacticalCombat.Decision(baseline.first(), baseline.threat(), baseline.expansions(), false,
					academyComparison.projectedActions(baseline.first().id()));
			}
		}
		final int id = decision.first().id();
		final Skill skill = id <= 0 ? null : skills.stream().filter(known -> known.getId() == id).findFirst().orElse(null);
		if (id > 0 && skill == null) { return null; }
		final boolean advised = forecasts.stream().anyMatch(forecast -> forecast.skill() == skill && forecast.learned());
		final var ordinaryAction = actionForecasts.get(id);
		final var choice = new Choice(skill, classId, classIndex, owner, target.getInstanceId(), target.getObjectId(), spawn,
			decision, System.nanoTime() - started, id == HEALING_POTION ? potion : null,
			id == COMBAT_SPACING ? spacing : id == COMBAT_RETREAT ? retreat : null,
			experience == null ? null : experience.trials().get(id), exploratory != baseline, advised, forecasts, matched, utility,
			ordinaryAction, learned == null && compared != exploratory ? List.copyOf(actionForecasts.values()) : List.of(),
			learned == null && compared == baseline ? projections.get(id) : null, academy, privateTraining, academyComparison, followup);
		if (!choice.currentWithoutMatched(player, target)) { return null; }
		if (ordinaryAction != null)
		{
			if (choice.ordinaryCompared())
			{
				ordinaryAction.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.COMPARED);
				ordinaryAction.advisor().action(baseline.first().id() == id ? PhantomNativeCombatAdvisor.ActionEvent.SAME_CHOICE
					: PhantomNativeCombatAdvisor.ActionEvent.CHANGED_CHOICE);
			}
			ordinaryAction.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.SELECTED);
			if (ordinaryAction.forecast().source() == PhantomNativeCombatAdvisor.ActionSource.NATIVE_CALIBRATED)
			{ ordinaryAction.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.CALIBRATED_SELECTED); }
		}
		if (advised) { advisor.advisor.selected(); }
		if (choice.experience() != null && choice.experience().shot() != null) { advisor.advisor.shot(ShotEvent.SELECTED); }
		if (matched != null) { matched.record(MatchedDecision.SELECTED, MatchedDecision.EXACT_SELECTED, MatchedDecision.COMPATIBLE_SELECTED); }
		if (utility != null) { utility.owner().event(PhantomUtilityAdvisor058.Event.SELECTED); }
		return choice;
	}

	private static java.util.Map<Integer, PhantomOrdinaryActionForecast.Projection> ordinaryForecasts(Player player, Monster target,
		List<Skill> skills, List<Action> actions, long deadline, PhantomNativeCombatAdvisor advisor)
	{
		final var result = new java.util.HashMap<Integer, PhantomOrdinaryActionForecast.Projection>();
		int attempts = 0;
		for (var action : actions)
		{
			if (System.nanoTime() - deadline >= 0 || attempts == MAX_ADVISOR_QUERIES) { break; }
			if (!matchedDirect(action)) { continue; }
			final var skill = action.id() == 0 ? null : skills.stream().filter(known -> known.getId() == action.id()).findFirst().orElse(null);
			if (action.id() != 0 && skill == null) { continue; }
			long definition = 0;
			if (skill != null)
			{
				final var facts = PhantomSkillInventory.composition(skill);
				if (facts.components().size() != 1 || !advisorSkill(target, skill, facts, action.effects().getFirst().amount())) { continue; }
				definition = directCastDefinition(skill, facts, false);
			}
			attempts++;
			try
			{
				final var forecast = PhantomOrdinaryActionForecast.capture(player, target, skill, definition, deadline, advisor);
				if (forecast != null) { result.put(action.id(), forecast); }
			}
			catch (RuntimeException unsupported) { advisor.action(PhantomNativeCombatAdvisor.ActionEvent.REFUSED); }
		}
		return result;
	}

	private static PhantomTacticalCombat.Decision compareOrdinaryForecasts(Scene context, List<Action> actions,
		PhantomTacticalCombat.Decision fallback, java.util.Map<Integer, PhantomOrdinaryActionForecast.Projection> forecasts, long deadline)
	{
		final var stock = fallback.first();
		if (System.nanoTime() - deadline >= 0 || stock == null || fallback.budgetLimited() || forecasts.size() < 2
			|| !forecasts.containsKey(stock.id()) || forecasts.values().stream().noneMatch(forecast ->
				forecast.forecast().source() == PhantomNativeCombatAdvisor.ActionSource.NATIVE_CALIBRATED))
		{ return fallback; }
		final var candidates = new ArrayList<Action>(actions.size());
		for (var action : actions)
		{
			if (System.nanoTime() - deadline >= 0) { return fallback; }
			final var forecast = forecasts.get(action.id());
			if (forecast == null)
			{
				if (action.ready() && matchedDirect(action)) { return fallback; }
				candidates.add(action);
				continue;
			}
			final var effect = action.effects().getFirst();
			candidates.add(new Action(action.id(), action.reuseGroup(), action.ready(), action.projectable(),
				forecast.castSeconds(), forecast.reuseSeconds(), forecast.mpCost(), action.hp(), action.itemPrice() + forecast.itemPrice(),
				action.charges(), action.souls(), action.redundant(),
				List.of(new Effect(effect.kind(), forecast.expectedEffect(), effect.seconds(), forecast.hitChance())),
				action.availableAfter(), action.maximumRange(), action.walkDestinationRange()));
		}
		final var decision = PhantomTacticalCombat.choose(context, candidates, System::nanoTime, deadline);
		if (decision.first() == null || decision.budgetLimited() || !forecasts.containsKey(decision.first().id())) { return fallback; }
		return decision;
	}

	public static boolean ordinaryAmmunition(Player actor, Monster target, Item ammunition, long before)
	{
		final var choice = MATCHED_DISPATCH.get();
		final var forecast = choice == null ? null : choice.ordinaryAction();
		return forecast != null && choice.attack() && forecast.identity(actor, target)
			&& forecast.ammunition().stack() == ammunition && forecast.ammunition().count() == before;
	}

	static PhantomOrdinaryActionForecast.Projection ordinaryBasicLaunch(Player player, Monster target, boolean charged, Item ammo)
	{
		final var choice = MATCHED_DISPATCH.get();
		final var forecast = choice == null ? null : choice.ordinaryAction();
		if (forecast == null || !choice.attack()) { return null; }
		if (!forecast.launch(player, target, charged, ammo))
		{
			forecast.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.LAUNCH_CHANGED);
			return null;
		}
		forecast.advisor().action(PhantomNativeCombatAdvisor.ActionEvent.DISPATCHED);
		return forecast;
	}

	public static void ordinaryBasicUnobserved(Player player, Monster target, boolean shield)
	{
		final var choice = MATCHED_DISPATCH.get();
		final var forecast = choice == null ? null : choice.ordinaryAction();
		if (forecast != null && choice.attack() && forecast.identity(player, target))
		{
			forecast.advisor().action(shield ? PhantomNativeCombatAdvisor.ActionEvent.SHIELD
				: PhantomNativeCombatAdvisor.ActionEvent.NO_BASIC_WITNESS);
		}
	}

	private static PhantomUtilityAdvisor058.Advice utilityChoice(Player player, Creature target, Scene scene,
		PhantomTacticalCombat.Decision baseline, ExperienceFrame frame, Predicate<Skill> admitted, boolean normalAttack, boolean ordinary, long deadline)
	{
		final var advisor = frame == null ? null : frame.memory().nativeAdvisor();
		if (advisor == null) { return null; }
		final var utility = advisor.utilitySim();
		if (player.isInParty() || player.getInstanceId() != 0 || !(target instanceof Monster monster) || scene.truncated()
			|| baseline.first() == null || baseline.first().id() < 0)
		{ utility.event(PhantomUtilityAdvisor058.Event.SCENE); return null; }
		if (System.nanoTime() - deadline >= 0) { utility.event(PhantomUtilityAdvisor058.Event.DEADLINE); return null; }
		final var opening060 = ordinary && scene.sources().stream().allMatch(pressure -> pressure.primary())
			? utility.openingAdvice(player, monster, admitted, normalAttack, deadline) : null;
		final boolean legacyScene = scene.sources().size() == 1 && scene.sources().getFirst().primary() && scene.sources().getFirst().incoming();
		if (opening060 == null && !legacyScene) { utility.event(PhantomUtilityAdvisor058.Event.SCENE); return null; }
		final var choice = opening060 != null ? opening060 : utility.advice(player, monster, deadline);
		if (choice == null) { return null; }
		final int opening = choice.opening().id();
		if ((choice.opening().kind() == PhantomSoloUtility058.Support.DIRECT_DAMAGE && opening != baseline.first().id())
			|| (opening != 0 && !utilityAdmitted(player, admitted, opening, choice.opening().rank()))
			|| (utility.is059(choice) && choice.fixture().actions().stream().anyMatch(action ->
				action.id() == 0 ? !normalAttack : !utilityAdmitted(player, admitted, action.id(), action.rank()))))
		{ utility.event(PhantomUtilityAdvisor058.Event.POLICY); return null; }
		if (opening == baseline.first().id()) { utility.event(PhantomUtilityAdvisor058.Event.SAME_CHOICE); }
		utility.event(PhantomUtilityAdvisor058.Event.PROPOSED);
		return choice;
	}

	private static boolean utilityAdmitted(Player player, Predicate<Skill> admitted, int id, int rank)
	{
		final Skill exact = player.getKnownSkill(id);
		return exact != null && exact.getLevel() == rank && admitted.test(exact);
	}

	private static boolean currentUtility(Player player, Monster target, PlayerNativeWork.Owner owner, PhantomUtilityAdvisor058.Advice advice)
	{
		final long deadline = System.nanoTime() + PLAN_NANOS;
		final var pressure = scene(player, target, owner, false, null, 0, deadline, AcademyTactics.live());
		return !pressure.truncated() && (advice.verified060() != null ? pressure.sources().stream().allMatch(source -> source.primary())
			: pressure.sources().size() == 1 && pressure.sources().getFirst().incoming())
			&& advice.current(player, target, deadline);
	}

	public static Runnable openingBasicReceipt(Player player, Monster target)
	{
		final var choice = MATCHED_DISPATCH.get();
		if (choice != null && choice.attack() && AcademyFollowup.eligibleOpening(choice, target))
		{
			final var step = AcademyFollowup.arm(choice, player, target, null);
			if (step != null) { return step::settled; }
		}
		if (choice == null || !choice.openingAdvised() || !choice.attack() || choice.owner().player() != player
			|| choice.targetObjectId() != target.getObjectId() || choice.spawnGeneration() != target.getNativeEvidenceTarget().spawnGeneration()) { return null; }
		final var advice = choice.utility();
		return () -> { if (advice.current()) { advice.owner().event(PhantomUtilityAdvisor058.Event.NATIVE_060); } };
	}

	private static Action utilityAction(PhantomUtilityRollout058.Action action)
	{
		final var roll = action.modes().getFirst();
		final double seconds = Math.max(1, roll.cast()) / 1000d;
		final double duration = action.duration() / 1000d, chance = roll.chance() / 100;
		final List<Effect> effects = switch (action.kind())
		{
			case HEAL -> List.of(new Effect(Kind.HEAL, roll.offer(), 0, 1));
			case MANA_RECOVERY -> List.of(new Effect(Kind.MP_RECOVERY, roll.offer(), 0, 1));
			case DEFENSE -> List.of(new Effect(Kind.DEFENSE, 1 - action.incomingFactor(), duration, chance));
			case STAT_DEBUFF -> List.of(new Effect(Kind.DEBUFF, 1 - action.incomingFactor(), duration, chance));
			case STUN -> List.of(new Effect(Kind.CONTROL, 1, duration, chance));
			case ROOT -> List.of(new Effect(Kind.ROOT, 1, duration, chance));
			case DAMAGE_STUN -> List.of(new Effect(action.magic() ? Kind.MAGIC : Kind.PHYSICAL, roll.normal(), 0, 1),
				new Effect(Kind.CONTROL, 1, duration, chance));
			case DAMAGE_ROOT -> List.of(new Effect(action.magic() ? Kind.MAGIC : Kind.PHYSICAL, roll.normal(), 0, 1),
				new Effect(Kind.ROOT, 1, duration, chance));
			case DRAIN -> List.of(new Effect(Kind.DRAIN, roll.normal(), 0, 1));
			default -> List.of(new Effect(action.magic() ? Kind.MAGIC : Kind.PHYSICAL, roll.normal(), 0, 1));
		};
		return new Action(action.id(), action.group(), true, true, seconds, action.reuse() / 1000d,
			action.initialMp() + action.castMp(), action.hpCost(), 0, 0, 0, false, effects);
	}

	private static MatchedChoice matchedChoice(Player player, Creature target, Scene scene, List<Action> actions,
		PhantomTacticalCombat.Decision baseline, ExperienceFrame frame, long deadline, boolean exploring, List<DecisionForecast> forecasts, boolean ordinary)
	{
		if (frame == null || frame.context().route() != 1 || !(target instanceof Monster monster)) { return null; }
		final var advisor = frame.memory().nativeAdvisor();
		if (advisor == null) { return null; }
		final var paid = advisor.paidSim();
		final var reserve = advisor.reserveSim();
		final var course = advisor.courseSim();
		final var direct = advisor.directSim();
		final boolean reserveEnabled = ordinary && reserve.enabled();
		final boolean courseEnabled = ordinary && course.enabled();
		final boolean directEnabled = ordinary && direct.enabled();
		if (!paid.enabled() && !reserveEnabled && !courseEnabled && !directEnabled)
		{
			return legacyMatchedChoice(advisor, player, monster, scene, actions, baseline, deadline, exploring, forecasts, null);
		}
		final var preferences = new int[] { -1, -1, -1, -1, -1 };
		final var legacy = legacyMatchedChoice(advisor, player, monster, scene, actions, baseline, deadline, exploring, forecasts,
			id -> preferences[0] = id);
		final var exact = paid.enabled()
			? paidMatchedChoice(paid, player, monster, scene, actions, baseline, frame, deadline, exploring, id -> preferences[1] = id) : null;
		final var stocked = reserveEnabled
			? paidMatchedChoice(reserve, player, monster, scene, actions, baseline, frame, deadline, exploring, id -> preferences[2] = id) : null;
		final var trained = courseEnabled
			? paidMatchedChoice(course, player, monster, scene, actions, baseline, frame, deadline, exploring, id -> preferences[3] = id) : null;
		final var newlyTrained = directEnabled
			? paidMatchedChoice(direct, player, monster, scene, actions, baseline, frame, deadline, exploring, id -> preferences[4] = id) : null;
		if (preferences[4] == -2 || preferences[4] >= 0 && java.util.Arrays.stream(preferences, 0, 4)
			.anyMatch(prior -> prior == -2 || PhantomPaidSimAdvisor.conflicts(prior, preferences[4])))
		{
			direct.record(Event.CONFLICT);
			return null;
		}
		if (preferences[3] == -2 || preferences[3] >= 0 && (preferences[0] == -2 || preferences[1] == -2 || preferences[2] == -2
			|| PhantomPaidSimAdvisor.conflicts(preferences[0], preferences[3]) || PhantomPaidSimAdvisor.conflicts(preferences[1], preferences[3])
			|| PhantomPaidSimAdvisor.conflicts(preferences[2], preferences[3])))
		{
			course.record(Event.CONFLICT);
			return null;
		}
		if (preferences[2] == -2 || preferences[2] >= 0 && (preferences[0] == -2 || preferences[1] == -2
			|| PhantomPaidSimAdvisor.conflicts(preferences[0], preferences[2]) || PhantomPaidSimAdvisor.conflicts(preferences[1], preferences[2])))
		{
			reserve.record(Event.CONFLICT);
			if (reserve.advises()) { return null; }
		}
		if (preferences[1] == -2 || preferences[1] >= 0
			&& (preferences[0] == -2 || PhantomPaidSimAdvisor.conflicts(preferences[0], preferences[1])))
		{
			paid.record(Event.CONFLICT);
			return paid.advises() ? null : legacy;
		}
		return legacy != null ? legacy : exact != null ? exact : stocked != null ? stocked : trained != null ? trained : newlyTrained;
	}

	private static MatchedChoice legacyMatchedChoice(PhantomNativeCombatAdvisor advisor, Player player, Monster monster, Scene scene,
		List<Action> actions, PhantomTacticalCombat.Decision baseline, long deadline, boolean exploring, List<DecisionForecast> forecasts,
		java.util.function.IntConsumer preferred)
	{
		if (!advisor.matchedEnabled()) { return null; }
		final var published = advisor.matchedPublication();
		advisor.matchedDecision(published, MatchedDecision.ORDINARY);
		if (exploring) { return matchedRefusal(advisor, published, MatchedDecision.EXPLORATION); }
		if (!matchedDirect(baseline.first())) { return matchedRefusal(advisor, published, MatchedDecision.INELIGIBLE_OPENING); }
		if (published == null) { return matchedRefusal(advisor, null, MatchedDecision.UNAVAILABLE); }
		final Instant now = Instant.now();
		final var freshness = PhantomNativeCombatAdvisor.freshness(published, now);
		if (freshness != null) { return matchedRefusal(advisor, published, freshness); }
		if (!(scene.maximumHp() > 0) || !(scene.hp() >= 0 && scene.hp() <= scene.maximumHp())
			|| !(scene.mp() >= 0 && scene.mp() <= scene.maximumMp()) || !Double.isFinite(scene.maximumHp() + scene.maximumMp()))
		{ return matchedRefusal(advisor, published, MatchedDecision.OUTSIDE_SCENE); }
		final var bands = PhantomSimTactics.ResourceBands.of(scene.hp(), scene.maximumHp(), scene.mp(), scene.maximumMp());
		final var weapon = player.getActiveWeaponItem();
		final int item = weapon == null ? 0 : weapon.getId();
		final var prefix = published.snapshot().prefix(player.getActiveClass(), player.getLevel(), item, monster.getId(), bands);
		if (prefix != PhantomSimTactics.MatchedSnapshot.Prefix.MATCH)
		{
			advisor.matchedDecision(published, switch (prefix)
			{
				case CLASS -> MatchedDecision.CLASS_MISS;
				case LEVEL -> MatchedDecision.LEVEL_MISS;
				case GEAR -> MatchedDecision.GEAR_MISS;
				case TARGET -> MatchedDecision.TARGET_MISS;
				case BAND -> MatchedDecision.PREFIX_BAND_MISS;
				case MATCH -> throw new IllegalStateException("Present SIM prefix");
			});
			if (published.counters().sampleDemand())
			{
				sampleMatchedMiss(published, player, monster, scene, baseline, forecasts, item, bands, prefix, deadline);
			}
			return matchedRefusal(advisor, published, MatchedDecision.PREFILTER_MISS);
		}
		advisor.matchedDecision(published, MatchedDecision.PREFILTER_MATCH);
		if (baseline.budgetLimited() || deadline - System.nanoTime() < ADVISOR_RESERVE_NANOS)
		{ return matchedRefusal(advisor, published, MatchedDecision.DEADLINE); }
		if (advisorScene(player, monster, scene) != null || forecasts.stream().anyMatch(forecast ->
			forecast.shot() != null && forecast.shot().state().mode() != DirectShot.NONE))
		{ return matchedRefusal(advisor, published, MatchedDecision.RISK); }
		final var exact = matchedProjection(published, player, monster, deadline);
		if (exact == null)
		{
			return matchedRefusal(advisor, published, System.nanoTime() - deadline >= 0 ? MatchedDecision.DEADLINE : MatchedDecision.CONTEXT_MISMATCH);
		}
		if (!PhantomPaidCombatProjection.legacyUncharged(player, exact.actions()))
		{ return matchedRefusal(advisor, published, MatchedDecision.RISK); }
		final var nativeOpening = exact.actions().stream().filter(action -> action.id() == baseline.first().id()).findFirst().orElse(null);
		if (nativeOpening == null) { return matchedRefusal(advisor, published, MatchedDecision.STOCK_CHOICE_ABSENT); }
		if (!PhantomCombatMatchedProjection.ready(player, monster, nativeOpening.id()))
		{ return matchedRefusal(advisor, published, MatchedDecision.NATIVE_LEGALITY); }
		advisor.matchedDecision(published, MatchedDecision.EXACT_QUERY);
		final var lookup = published.snapshot().lookup(exact.scene(), exact.bands(), exact.actions(), nativeOpening, now);
		final var advice = lookup.preference();
		if (preferred != null)
		{
			if (advice != null) { preferred.accept(advice.id()); }
			else if (lookup.state() == PhantomSimTactics.MatchedSnapshot.LookupState.SAME_CHOICE) { preferred.accept(nativeOpening.id()); }
			else if (lookup.state() == PhantomSimTactics.MatchedSnapshot.LookupState.AMBIGUOUS) { preferred.accept(-2); }
		}
		if (advice != null || lookup.state() == PhantomSimTactics.MatchedSnapshot.LookupState.SAME_CHOICE)
		{
			advisor.matchedDecision(published, lookup.compatible() ? MatchedDecision.COMPATIBLE_HIT : MatchedDecision.EXACT_HIT);
			if (lookup.compatible()) { published.counters().compatibleSource(lookup.sourceDistance(), lookup.sourceProof()); }
		}
		if (advice == null)
		{
			if (lookup.state() == PhantomSimTactics.MatchedSnapshot.LookupState.SAME_CHOICE)
			{
				advisor.matchedDecision(published, lookup.compatible() ? MatchedDecision.COMPATIBLE_SAME_CHOICE : MatchedDecision.EXACT_SAME_CHOICE);
			}
			else if (lookup.state() != PhantomSimTactics.MatchedSnapshot.LookupState.AGE_EXPIRED && published.counters().sampleDemand())
			{
				final var key = exact.scene();
				published.counters().recordDemand(new PhantomNativeCombatAdvisor.MatchedCounters.Demand(key.classId(), key.level(),
					key.gear().itemId(), key.target().npcId(), exact.bands(), PhantomSimTactics.MatchedSnapshot.Prefix.MATCH,
					lookup.state().name(), matchedSceneDigest(exact)));
			}
			return matchedRefusal(advisor, published, switch (lookup.state())
			{
				case AGE_EXPIRED -> MatchedDecision.AGE_EXPIRED;
				case CONTEXT_MISMATCH -> MatchedDecision.CONTEXT_MISMATCH;
				case BAND_MISMATCH -> MatchedDecision.BAND_MISMATCH;
				case ACTION_POLICY_MISMATCH -> MatchedDecision.ACTION_POLICY_MISMATCH;
				case STOCK_CHOICE_ABSENT -> MatchedDecision.STOCK_CHOICE_ABSENT;
				case AMBIGUOUS -> MatchedDecision.AMBIGUOUS;
				case SAME_CHOICE -> MatchedDecision.SAME_CHOICE;
				case PREFERENCE -> throw new IllegalStateException("SIM preference without an action");
			});
		}
		advisor.matchedDecision(published, MatchedDecision.QUALIFIED);
		advisor.matchedDecision(published, lookup.compatible() ? MatchedDecision.COMPATIBLE_QUALIFIED : MatchedDecision.EXACT_QUALIFIED);
		final var alternative = matchedOpening(scene, baseline.threat(), baseline.first(), actions, advice.id());
		if (alternative == null) { return matchedRefusal(advisor, published, MatchedDecision.UTILITY_GAP); }
		if (!PhantomCombatMatchedProjection.ready(player, monster, advice.id()))
		{ return matchedRefusal(advisor, published, MatchedDecision.NATIVE_LEGALITY); }
		if (System.nanoTime() - deadline >= 0) { return matchedRefusal(advisor, published, MatchedDecision.DEADLINE); }
		advisor.matchedDecision(published, MatchedDecision.PROPOSED);
		return advisor.matchedAdvises() ? new MatchedChoice(advisor, published, exact, alternative, lookup.compatible(),
			new java.util.concurrent.atomic.AtomicBoolean(), null) : null;
	}

	private static MatchedChoice paidMatchedChoice(PhantomPaidSimAdvisor advisor, Player player, Monster monster, Scene scene,
		List<Action> actions, PhantomTacticalCombat.Decision baseline, ExperienceFrame frame, long deadline, boolean exploring,
		java.util.function.IntConsumer preferred)
	{
		advisor.record(Event.ORDINARY);
		final var generation = advisor.current();
		if (generation == null)
		{
			if (!exploring && matchedDirect(baseline.first()))
			{ advisor.sampleCourseDemand(player, monster, scene.hp(), scene.maximumHp(), scene.mp(), scene.maximumMp(), Event.UNAVAILABLE); }
			return paidRefusal(advisor, Event.UNAVAILABLE);
		}
		if (exploring) { return paidRefusal(advisor, Event.EXPLORATION); }
		if (!matchedDirect(baseline.first())) { return paidRefusal(advisor, Event.INELIGIBLE_OPENING); }
		if (baseline.budgetLimited() || deadline - System.nanoTime() < ADVISOR_RESERVE_NANOS)
		{ return paidRefusal(advisor, Event.BUDGET); }
		final var bands = PhantomShotSimIndex.bands(scene.hp(), scene.maximumHp(), scene.mp(), scene.maximumMp());
		if (bands == null) { return paidRefusal(advisor, Event.BAND_MISS); }
		final var weapon = player.getActiveWeaponItem();
		if (weapon == null || !generation.index().prefix(player.getActiveClass(), player.getLevel(), weapon.getId(), monster.getId(), bands))
		{
			advisor.sampleCourseDemand(player, monster, scene.hp(), scene.maximumHp(), scene.mp(), scene.maximumMp(), Event.PREFIX_MISS);
			return paidRefusal(advisor, Event.PREFIX_MISS);
		}
		advisor.record(Event.PREFIX_MATCH);
		final var owner = player.getNativeWorkOwner();
		if (owner == null || !owner.nativeObservationHealthy() || owner.evidence() == null) { return paidRefusal(advisor, Event.OWNER_EVIDENCE); }
		if (advisorScene(player, monster, scene, true) != null) { return paidRefusal(advisor, Event.RISK); }
		final boolean reserveModel = advisor.reserveModel();
		final boolean direct = advisor.direct();
		final var capture = PhantomPaidCombatProjection.captureLive(generation.generator(), player, monster, deadline, reserveModel, direct);
		final var projected = capture.context();
		if (projected == null)
		{
			advisor.projectionRefused(capture.refusal());
			return null;
		}
		if (!projected.key().bands().equals(bands)) { return paidRefusal(advisor, Event.CONTEXT_CHANGED); }
		final var stock = baseline.first();
		if (projected.actions().stream().noneMatch(action -> action.id() == stock.id()))
		{ return paidRefusal(advisor, Event.STOCK_CHOICE_ABSENT); }
		final var legalIds = actions.stream().filter(PhantomTacticalDecision::matchedDirect).map(Action::id).filter(id ->
		{
			final var skill = id == 0 ? null : player.getKnownSkill(id);
			return (skill == null || !skill.blockedByStockEquipment(player))
				&& (!direct || PhantomPaidCombatProjection.ready(player, monster, id, reserveModel, true));
		}).toList();
		if (System.nanoTime() - deadline >= 0) { return paidRefusal(advisor, Event.BUDGET); }
		if (legalIds.size() != projected.actions().size() || !projected.actions().stream().allMatch(action -> legalIds.contains(action.id())))
		{ return paidRefusal(advisor, Event.POLICY_MISMATCH); }
		if (!PhantomPaidCombatProjection.ready(player, monster, stock.id(), reserveModel, direct)) { return paidRefusal(advisor, Event.LEGALITY); }
		advisor.record(Event.EXACT_QUERY);
		final var lookup = generation.index().lookup(projected.key(), projected.actions());
		if (lookup.row() == null)
		{
			if (lookup.state() == PhantomShotSimIndex.State.CONFLICT)
			{
				preferred.accept(-2);
				return null;
			}
			return paidRefusal(advisor, switch (lookup.state())
			{
				case POLICY_MISMATCH -> Event.POLICY_MISMATCH;
				default -> Event.CONTEXT_MISS;
			});
		}
		final var record = lookup.row();
		final int skill = record.preferred().id();
		preferred.accept(skill);
		advisor.record(Event.QUALIFIED);
		if (skill == stock.id())
		{
			advisor.record(Event.SAME_CHOICE);
			// Keep the selected action and carry its exact 057 generation through native attribution.
			if (!direct) { return null; }
		}
		final var alternative = actions.stream().filter(action -> action.id() == skill && matchedDirect(action)).findFirst().orElse(null);
		if (alternative == null || !PhantomPaidCombatProjection.ready(player, monster, skill, reserveModel, direct)) { return paidRefusal(advisor, Event.LEGALITY); }
		if (!survivesPaidOpening(player, scene, baseline.threat(), alternative)) { return paidRefusal(advisor, Event.RISK); }
		if (skill > 0)
		{
			final var skillTrial = frame.trials().get(skill);
			final var known = player.getKnownSkill(skill);
			if (skillTrial == null || skillTrial.kind() != TrialKind.DIRECT || frame.damage() == null || known == null
				|| known.getLevel() != record.preferred().rank()
				|| !(known.isMagic() && known.useSpiritShot() && !known.useSoulShot()
					|| known.isPhysical() && known.useSoulShot() && !known.useSpiritShot()))
			{ return paidRefusal(advisor, Event.OWNER_EVIDENCE); }
		}
		if (System.nanoTime() - deadline >= 0) { return paidRefusal(advisor, Event.BUDGET); }
		advisor.record(Event.PROPOSED);
		return advisor.advises() ? new MatchedChoice(null, null, null, alternative, false, new java.util.concurrent.atomic.AtomicBoolean(),
			new PaidChoice(advisor, generation, record, projected)) : null;
	}

	private static MatchedChoice paidRefusal(PhantomPaidSimAdvisor advisor, Event event)
	{
		advisor.record(event);
		return null;
	}

	static Runnable matchedBasicReceipt(Player actor, Monster target, int weaponObjectId, boolean soulshot)
	{
		return matchedBasicReceipt(actor, target, weaponObjectId, soulshot, null);
	}

	public static boolean directMatchedAmmunition(Player actor, Monster target, Item ammunition, long before)
	{
		final var choice = MATCHED_DISPATCH.get();
		if (choice == null || !choice.attack() || choice.owner() != actor.getNativeWorkOwner()
			|| choice.targetObjectId() != target.getObjectId() || choice.instance() != target.getInstanceId()
			|| choice.spawnGeneration() != generation(target) || choice.matched() == null || choice.matched().paid() == null
			|| ammunition == null) { return false; }
		final var paid = choice.matched().paid();
		final var expected = paid.context().ammunition();
		return paid.advisor().direct() && paid.advisor().current() == paid.generation() && expected != null
			&& expected.stack() == ammunition && expected.count() == before && expected.refusal() == null;
	}

	static Runnable matchedBasicReceipt(Player actor, Monster target, int weaponObjectId, boolean soulshot, Item ammunition)
	{
		final var choice = MATCHED_DISPATCH.get();
		if (choice == null || !choice.attack() || choice.owner() != actor.getNativeWorkOwner()
			|| choice.targetObjectId() != target.getObjectId() || choice.instance() != target.getInstanceId()
			|| choice.spawnGeneration() != generation(target) || choice.matched() == null
			|| choice.matched().weaponObjectId() != weaponObjectId) { return null; }
		final var matched = choice.matched();
		if (ammunition != null && !directMatchedAmmunition(actor, target, ammunition, ammunition.getCount() + 1)) { return null; }
		if (matched.paid() != null && matched.paid().advisor().direct()
			&& matched.paid().context().ammunition().stack() != ammunition) { return null; }
		if (matched.paid() == null) { return soulshot ? null : matched::appliedOnce; }
		if (matched.paid().context().reserve() != null)
		{
			final var receipt = new ReserveReceipt(matched, actor, target, false);
			receipt.launched();
			if (!receipt.launched || soulshot != (receipt.shot == DirectShot.SS))
			{
				matched.paid().advisor().record(Event.RECEIPT_MISMATCH);
				return null;
			}
			return receipt;
		}
		final var channel = matched.paid().context().channel(0);
		if (channel.mode() != (soulshot ? DirectShot.SS : DirectShot.NONE) || !matched.paid().witnessedDebit(actor, channel))
		{
			matched.paid().advisor().record(Event.RECEIPT_MISMATCH);
			return null;
		}
		return () ->
		{
			if (matched.paid().advisor().current() == matched.paid().generation() && matched.paid().witnessedDebit(actor, channel)
				&& PlayerNativeEvidence.directShotFlags(matched.paid().context().weapon()) == 0) { matched.appliedOnce(); }
			else { matched.paid().advisor().record(Event.RECEIPT_MISMATCH); }
		};
	}

	public static void finishMatchedBasicReceipt(Runnable receipt)
	{
		if (receipt instanceof ReserveReceipt reserve) { reserve.finished(false); }
	}

	private static boolean sameReserve(Player player, PhantomPaidCombatProjection.Channel channel, long count)
	{
		return channel.mode() == DirectShot.NONE || channel.item() != null
			&& player.getInventory().getItemByItemId(channel.item().getId()) == channel.item()
			&& channel.item().getCount() == count;
	}

	private static void sampleMatchedMiss(MatchedPublication publication, Player player, Monster target, Scene scene,
		PhantomTacticalCombat.Decision baseline, List<DecisionForecast> forecasts, int item, PhantomSimTactics.ResourceBands bands,
		PhantomSimTactics.MatchedSnapshot.Prefix prefix, long deadline)
	{
		String key = null;
		final String eligibility;
		if (baseline.budgetLimited() || deadline - System.nanoTime() < ADVISOR_RESERVE_NANOS) { eligibility = "BUDGET"; }
		else
		{
			final var refusal = advisorScene(player, target, scene);
			if (refusal != null) { eligibility = refusal.name(); }
			else if (forecasts.stream().anyMatch(forecast -> forecast.shot() != null && forecast.shot().state().mode() != DirectShot.NONE))
			{ eligibility = "NATIVE_SHOT"; }
			else
			{
				final var projected = matchedProjection(publication, player, target, deadline);
				if (System.nanoTime() - deadline >= 0) { eligibility = "BUDGET"; }
				else if (projected == null) { eligibility = "NO_SUPPORTED_PROJECTION"; }
				else if (!projected.bands().equals(bands)) { eligibility = "RESOURCE_CHANGED"; }
				else if (projected.actions().stream().noneMatch(action -> action.id() == baseline.first().id()))
				{ eligibility = "STOCK_CHOICE_ABSENT"; }
				else if (!PhantomCombatMatchedProjection.ready(player, target, baseline.first().id())) { eligibility = "NATIVE_LEGALITY"; }
				else
				{
					eligibility = "PROJECTED";
					key = matchedSceneDigest(projected);
				}
			}
		}
		publication.counters().recordDemand(new PhantomNativeCombatAdvisor.MatchedCounters.Demand(player.getActiveClass(),
			player.getLevel(), item, target.getId(), bands, prefix, eligibility, key));
	}

	private static String matchedSceneDigest(PhantomCombatMatchedProjection.Context context)
	{
		return PhantomCombatScenarioGenerator.digest(context.scene() + "\n" + context.actions());
	}

	private static MatchedChoice matchedRefusal(PhantomNativeCombatAdvisor advisor, MatchedPublication publication, MatchedDecision reason)
	{
		advisor.matchedDecision(publication, reason);
		return null;
	}

	static Action matchedOpening(Scene scene, Threat threat, Action stock, List<Action> actions, int preference)
	{
		if (!matchedDirect(stock) || stock.id() == preference) { return null; }
		final double best = PhantomTacticalCombat.openingUtility(scene, threat, stock);
		if (!(best > 0) || !Double.isFinite(best)) { return null; }
		for (Action action : actions)
		{
			if (action.id() != preference || !matchedDirect(action)) { continue; }
			final double utility = PhantomTacticalCombat.openingUtility(scene, threat, action);
			if (Double.isFinite(utility) && (best - utility) / best <= PhantomCombatExperience.MAX_EXPLORATION_GAP)
			{ return action; }
		}
		return null;
	}

	private static boolean matchedDirect(Action action)
	{
		return action != null && action.id() >= 0 && action.ready() && action.projectable() && !action.redundant()
			&& action.hp() == 0 && action.itemPrice() == 0 && action.charges() == 0 && action.souls() == 0 && action.effects().size() == 1
			&& (action.effects().getFirst().kind() == Kind.PHYSICAL || action.effects().getFirst().kind() == Kind.MAGIC);
	}

	private static boolean survivesPaidOpening(Player player, Scene scene, Threat threat, Action action)
	{
		if (action.id() == 0)
		{
			return survivesPaidOpening(scene, threat, action, player.calculateTimeBetweenAttacks() / 1000.0);
		}
		final var skill = player.getKnownSkill(action.id());
		return skill != null && survivesPaidOpening(scene, threat, action,
			Math.max(Creature.scheduledCastImpactMillis(player.calculateSkillCastTime(skill)),
				Formulas.calcAtkSpd(player, skill, skill.getHitTime())) / 1000.0 + skill.getCoolTime() / 1000.0);
	}

	static boolean survivesPaidOpening(Scene scene, Threat threat, Action action, double nativeSeconds)
	{
		if (!matchedDirect(action) || scene.mp() < action.mp() || action.availableAfter() > 0) { return false; }
		final double exposure = Math.max(action.seconds(), nativeSeconds);
		// A quiet primary can retaliate as soon as the opening engages it. Do not credit a predicted kill.
		final double retaliation = scene.sources().stream().filter(source -> source.primary() && source.reachable() && !source.incoming())
			.mapToDouble(Source::dps).sum();
		final double loss = (threat.highDps() + retaliation) * exposure + threat.pendingBurst();
		return Double.isFinite(exposure) && scene.hp() - loss > scene.maximumHp() * 0.18;
	}

	private static PhantomCombatMatchedProjection.Context matchedProjection(MatchedPublication published, Player player, Monster monster, long deadline)
	{
		try { return PhantomCombatMatchedProjection.capture(published.generator(), published.modelPin(), player, monster, deadline); }
		catch (IllegalArgumentException | ArithmeticException unsupported) { return null; }
	}

	private static boolean currentMatched(MatchedChoice match, Player player, Creature target)
	{
		if (match.paid() != null) { return currentPaid(match, player, target); }
		final long deadline = System.nanoTime() + PLAN_NANOS;
		final var memory = PhantomCombatExperience.active();
		if (memory == null || memory.nativeAdvisor() != match.advisor())
		{ match.advisor().matchedDecision(match.publication(), MatchedDecision.GENERATION_CHANGED); return false; }
		final var before = match.advisor().matchedFence(match.publication(), Instant.now());
		if (before != null) { match.advisor().matchedDecision(match.publication(), before); return false; }
		if (!(target instanceof Monster monster) || advisorEncounter(player, monster) != null
			|| !PhantomPaidCombatProjection.legacyUncharged(player, match.context().actions())
			|| !PhantomCombatMatchedProjection.ready(player, monster, match.opening().id()))
		{ match.advisor().matchedDecision(match.publication(), MatchedDecision.CHANGED); return false; }
		final var threats = localThreats(player, false, deadline);
		if (threats.truncated() || threats.sources().stream().anyMatch(source -> source.incoming() && source.creature() != target)
			|| !match.context().equals(matchedProjection(match.publication(), player, monster, deadline))
			|| System.nanoTime() - deadline >= 0)
		{ match.advisor().matchedDecision(match.publication(), MatchedDecision.CHANGED); return false; }
		final var after = match.advisor().matchedFence(match.publication(), Instant.now());
		if (after != null) { match.advisor().matchedDecision(match.publication(), after); return false; }
		return true;
	}

	private static boolean currentPaid(MatchedChoice match, Player player, Creature target)
	{
		final var paid = match.paid();
		final var memory = PhantomCombatExperience.active();
		final var advisor = memory == null ? null : memory.nativeAdvisor();
		final boolean reserveModel = paid.advisor().reserveModel();
		final boolean direct = paid.advisor().direct();
		if (advisor == null || paid.advisor() != advisor.paidSim() && paid.advisor() != advisor.reserveSim() && paid.advisor() != advisor.courseSim()
			&& paid.advisor() != advisor.directSim()
			|| paid.advisor().current() != paid.generation())
		{
			paid.advisor().record(Event.GENERATION_CHANGED);
			return false;
		}
		final long deadline = System.nanoTime() + PLAN_NANOS;
		if (target instanceof Monster monster && advisorEncounter(player, monster, true) == null
			&& PhantomPaidCombatProjection.ready(player, monster, match.opening().id(), reserveModel, direct))
		{
			// Only threat and resources are needed here. Leave the outgoing damage calibration on the chooser path.
			final var current = scene(player, monster, null, false, null, 0, deadline, AcademyTactics.live());
			if (advisorScene(player, monster, current, true) == null
				&& survivesPaidOpening(player, current, PhantomTacticalCombat.threat(current), match.opening())
				&& paid.context().equals(PhantomPaidCombatProjection.captureLive(paid.generation().generator(), player, monster, deadline, reserveModel, direct).context())
				&& System.nanoTime() - deadline < 0 && paid.advisor().current() == paid.generation()) { return true; }
		}
		paid.advisor().record(Event.CONTEXT_CHANGED);
		return false;
	}

	private static AdvisorPlan advisorPlan(Player player, Creature target, Scene scene, ExperienceFrame frame, long deadline)
	{
		if (frame == null || frame.context().route() != 1) { return null; }
		final var advisor = frame.memory().nativeAdvisor();
		if (advisor == null || !advisor.enabled() && !advisor.shotAware()) { return null; }
		if (deadline - System.nanoTime() < ADVISOR_RESERVE_NANOS)
		{
			advisor.deadline();
			return null;
		}
		final Refusal refusal = advisorScene(player, target, scene, advisor.shotAware());
		if (refusal != null)
		{
			advisor.refuse(refusal);
			return null;
		}
		return new AdvisorPlan(advisor, deadline);
	}

	private static Refusal advisorScene(Player player, Creature target, Scene scene)
	{
		return advisorScene(player, target, scene, false);
	}

	private static Refusal advisorScene(Player player, Creature target, Scene scene, boolean nativeShots)
	{
		if (!(target instanceof Monster monster)) { return Refusal.NON_MONSTER; }
		final Refusal encounter = advisorEncounter(player, monster, nativeShots);
		if (encounter != null) { return encounter; }
		if (scene.truncated()) { return Refusal.SCENE_TRUNCATED; }
		for (var source : scene.sources())
		{
			if (source.incoming() && !source.primary()) { return Refusal.OTHER_ATTACKER; }
			if (source.incoming() && source.casting()) { return Refusal.TARGET_CASTING; }
		}
		return PhantomTacticalCombat.threat(scene).dangerSeconds() < 5 ? Refusal.DANGER : null;
	}

	private static Refusal advisorEncounter(Player player, Monster monster)
	{
		return advisorEncounter(player, monster, false);
	}

	static Refusal advisorEncounter(Player player, Monster monster, boolean nativeShots)
	{
		if (monster.getNativeEvidenceTarget().spawnGeneration() <= 0
			|| monster.getTemplate() != NpcData.getInstance().getTemplate(monster.getId()))
		{ return Refusal.TARGET_PROVENANCE; }
		if (monster.isRaid() || monster.isChampion() || monster.isQuestMonster() || monster.isMinion() || monster.isRaidMinion()
			|| monster.hasMinions() || monster.getLeader() != null || monster.getTemplate().isUndying() || !monster.isMortal())
		{ return Refusal.TARGET_KIND; }
		if (!monster.isTargetable() || monster.isInvul() || World.getInstance().findObject(monster.getObjectId()) != monster)
		{ return Refusal.TARGET_STATE; }
		if (player.getInstanceId() != 0 || player.isInParty() || player.hasSummon() || !player.getCubics().isEmpty())
		{ return Refusal.ACTOR_SCOPE; }
		if (player.getKarma() != 0 || player.getPvpFlag() != 0 || player.isCursedWeaponEquipped()
			|| player.isTeleporting() || player.hasPendingOwnedStore() || player.isTransformed())
		{ return Refusal.ACTOR_STATE; }
		if (player.getCurrentHp() < 0.65 * player.getMaxHp()) { return Refusal.LOW_HP; }
		if (!nativeShots && !player.getAutoSoulShot().isEmpty()) { return Refusal.AUTO_SHOTS; }
		final var attackers = monster.getAttackByList();
		if (attackers.size() > 1 || !attackers.isEmpty() && !attackers.contains(player)) { return Refusal.OTHER_ATTACKER; }
		if (player.getEffectList().getEffects().stream().anyMatch(effect -> effect.isInUse())) { return Refusal.ACTOR_EFFECTS; }
		return monster.getEffectList().getEffects().stream().anyMatch(effect -> effect.isInUse()) ? Refusal.TARGET_EFFECTS : null;
	}

	private static boolean currentForecasts(Player player, Creature target, PlayerNativeWork.Owner owner, List<DecisionForecast> forecasts)
	{
		if (forecasts.isEmpty()) { return true; }
		final var memory = PhantomCombatExperience.active();
		final var advisor = memory == null ? null : memory.nativeAdvisor();
		if (advisor == null) { return false; }
		if (!owner.nativeObservationHealthy() || owner.evidence() == null)
		{ advisor.refuse(Refusal.OWNER_EVIDENCE); return false; }
		if (!(target instanceof Monster monster)) { advisor.refuse(Refusal.NON_MONSTER); return false; }
		if (monster.isCastingNow()) { advisor.refuse(Refusal.TARGET_CASTING); return false; }
		final Refusal refusal = advisorEncounter(player, monster, advisor.shotAware());
		if (refusal != null) { advisor.refuse(refusal); return false; }
		final int resources = (int) (3 * player.getCurrentHp() / Math.max(1, player.getMaxHp())) * 4
			+ (int) (3 * player.getCurrentMp() / Math.max(1, player.getMaxMp()));
		final var weapon = player.getActiveWeaponItem();
		final int gear = weapon == null ? 0 : weapon.getCrystalType().getLevel();
		final long now = System.nanoTime();
		if (forecasts.getFirst().shot() != null)
		{
			final var threats = localThreats(player, true, now + ADVISOR_RESERVE_NANOS);
			final var attackers = player.getAttackByList();
			if (threats.truncated() || threats.sources().stream().anyMatch(source -> source.incoming() && source.creature() != target)
				|| attackers.size() >= PhantomTacticalCombat.MAX_SOURCES || attackers.stream().anyMatch(source ->
					source != target && World.getInstance().findObject(source.getObjectId()) == source && validSource(player, source)))
			{ advisor.shot(ShotEvent.CHANGED); advisor.refuse(Refusal.OTHER_ATTACKER); return false; }
		}
		for (var forecast : forecasts)
		{
			final var query = forecast.query();
			final var original = query.context();
			if (forecast.learned() && !advisor.current(forecast.generation(), now) || gear != original.gear() || resources != original.resources()
				|| owner.evidence().lastDamage() != forecast.previousHit()
				|| (original.situation() / 4) % 4 != Math.min(3, (int) (player.calculateDistance3D(target) / 200))
				|| player.getKnownSkill(forecast.skill().getId()) != forecast.skill()
				|| forecast.stock() * 1.10 >= target.getCurrentHp()
				|| !nativeDecisionReady(player, target, forecast.skill(), forecast.shot() != null))
			{ advisor.refuse(Refusal.DECISION_CHANGED); return false; }
			if (forecast.shot() == null ? decisionShots(player) != query.decisionShots()
				: !forecast.shot().dispatchCurrent(player, target, forecast.skill()))
			{
				if (forecast.shot() != null) { advisor.shot(ShotEvent.CHANGED); }
				advisor.refuse(Refusal.DECISION_CHANGED);
				return false;
			}
			final var stock = new PhantomCombatExperience.Context(1, original.classId(), gear, original.target(), 0,
				resources, original.situation());
			final var capture = memory.shadowContext(player, forecast.skill(), stock);
			if (capture == null || !capture.after(original.previous()).equals(original))
			{ advisor.refuse(Refusal.DECISION_CHANGED); return false; }
		}
		return true;
	}

	private static ExperienceFrame experienceFrame(Player player, Creature target, PhantomOpponentObservation opponent,
		PlayerNativeWork.Owner owner, double distance, long profile, boolean ordinary, DamageContext damage, Scene scene, long now, PhantomRaidCombatRequest raid)
	{
		final var memory = PhantomCombatExperience.active();
		final boolean pvp = opponent != null && target instanceof Player;
		if (memory == null) { return null; }
		if (profile <= 0 || (damage == null && !pvp) || !owner.nativeObservationHealthy() || owner.evidence() == null)
		{
			if (ordinary) { memory.recordExploration(ExplorationEvent.NO_FRAME); }
			return null;
		}
		final var weapon = player.getActiveWeaponItem();
		final int gear = weapon == null ? 0 : weapon.getCrystalType().getLevel();
		final int ownResources = (int) (3 * scene.hp() / Math.max(1, scene.maximumHp())) * 4
			+ (int) (3 * scene.mp() / Math.max(1, scene.maximumMp()));
		final int contacts = Math.min(3, (int) scene.sources().stream().filter(Source::incoming).count());
		final int situation = contacts * 16 + Math.min(3, (int) (distance / 200)) * 4
			+ (scene.sources().stream().anyMatch(Source::casting) ? 1 : 0);
		final long millis = System.currentTimeMillis();
		memory.consumeObservedOutcomes();
		if (pvp)
		{
			final var encounter = new Encounter(player.getObjectId(), owner.epoch(), player.getActiveClass(), player.getClassIndex(),
				new Target(target.getObjectId(), target.getInstanceId(), 0));
			final var perceived = PhantomCombatExperience.Context.pvpDamage(encounter.classId(), gear, ownResources, situation, opponent);
			return new ExperienceFrame(memory, profile, perceived, encounter, null, now, millis, new java.util.HashMap<>());
		}
		memory.observe(damage.receipt(), damage.now(), millis);
		int route = raid != null ? (raid.contentKind() == ContentKind.EPIC ? EPIC_DAMAGE_ROUTE : RAID_DAMAGE_ROUTE)
			: ordinary ? 1 : player.isInParty() ? 3 : 2;
		int contextDetail = raid == null ? 0 : raid.minionParentNpcId();
		if (raid == null && target instanceof Monster monster)
		{
			final var party = player.getParty();
			final var rift = party == null ? null : party.getDimensionalRift();
			if (rift != null)
			{
				final var room = rift.currentCombatRoom(player, monster);
				if (room == null) { return null; }
				route = PhantomCombatExperience.RIFT_DAMAGE_ROUTE;
				contextDetail = 2 * room.tier() + (room.bossRoom() ? 1 : 0);
			}
			else if (player.getInstanceId() != 0)
			{
				final var world = InstanceManager.getInstance().getWorld(player.getInstanceId());
				if (world != null && world.getTemplateId() == 57 && world.isAllowed(player))
				{
					route = PhantomCombatExperience.KAMALOKA_DAMAGE_ROUTE;
					contextDetail = world.getTemplateId();
				}
			}
			else if (player.isIn7sDungeon())
			{
				route = PhantomCombatExperience.SSQ_DAMAGE_ROUTE;
				contextDetail = party == null ? 0 : 1;
			}
		}
		return new ExperienceFrame(memory, profile, new PhantomCombatExperience.Context(route,
			damage.encounter().classId(), gear, damage.npcId(), contextDetail, ownResources, situation),
			damage.encounter(), damage, now, millis, new java.util.HashMap<>());
	}

	private static boolean directDamageOnly(ExperienceFrame frame)
	{
		final int route = frame.context().route();
		// Older derived contexts pack their route into fewer bits than the dungeon routes need.
		return route >= RAID_DAMAGE_ROUTE;
	}

	private static PhantomTacticalCombat.Decision explore(boolean ordinary, Player player, Creature target, Scene scene, List<Action> actions,
		PhantomTacticalCombat.Decision baseline, ExperienceFrame frame, long deadline)
	{
		if (!ordinary || frame == null || frame.context().route() != 1) { return baseline; }
		final var memory = frame.memory();
		final var first = baseline.first();
		if (baseline.budgetLimited() || System.nanoTime() - deadline >= 0)
		{
			memory.recordExploration(ExplorationEvent.DEADLINE);
			return baseline;
		}
		if (scene.truncated() || scene.hp() < scene.maximumHp() * 0.80 || scene.mp() < scene.maximumMp() * 0.45
			|| baseline.threat().attackers() > 1 || baseline.threat().dangerSeconds() < 12
			|| scene.sources().stream().anyMatch(source -> source.incoming() && source.casting()))
		{
			memory.recordExploration(ExplorationEvent.UNSAFE);
			return baseline;
		}
		final double best = first == null || first.id() < 0 ? 0 : PhantomTacticalCombat.openingUtility(scene, baseline.threat(), first);
		if (!(best > 0))
		{
			memory.recordExploration(ExplorationEvent.NO_OPENING);
			return baseline;
		}
		ExplorationEvent rejected = ExplorationEvent.NO_ALTERNATIVE;
		final var candidates = new ArrayList<ExplorationCandidate>();
		for (var action : actions)
		{
			if (System.nanoTime() - deadline >= 0) { memory.recordExploration(ExplorationEvent.DEADLINE); return baseline; }
			final var trial = frame.trials().get(action.id());
			if (trial == null || trial.kind() != TrialKind.DIRECT || action == first || action.itemPrice() > 0 || action.effects().size() != 1) { continue; }
			final double utility = PhantomTacticalCombat.openingUtility(scene, baseline.threat(), action);
			if (!Double.isFinite(utility) || !explorationSkillReady(player, target, player.getKnownSkill(action.id())))
			{
				if (rejected == ExplorationEvent.NO_ALTERNATIVE) { rejected = ExplorationEvent.NOT_READY; }
				continue;
			}
			final double gap = Math.max(0, (best - utility) / best);
			if (gap <= PhantomCombatExperience.MAX_EXPLORATION_GAP)
			{ candidates.add(new ExplorationCandidate(action.id(), trial.rank(), trial.definition(), gap)); }
			else { rejected = ExplorationEvent.UTILITY_GAP; }
		}
		if (candidates.isEmpty())
		{
			memory.recordExploration(rejected);
			return baseline;
		}
		final int selected = memory.explore(frame.profile(), frame.context(), candidates, frame.now(), frame.millis(), deadline);
		if (selected != 0)
		{
			for (var action : actions)
			{
				if (action.id() == selected)
				{ return new PhantomTacticalCombat.Decision(action, baseline.threat(), baseline.expansions(), false, List.of(selected)); }
			}
		}
		return baseline;
	}

	private static boolean explorationSkillReady(Player player, Creature target, Skill skill)
	{
		// Condition evaluation can send native packets. Leave conditional casts to the ordinary planner.
		return skill != null && skill.isDamage() && skill.getTargetType() == TargetType.ONE
			&& !skill.hasCastPreconditions() && !skill.hasItemCastPreconditions() && !player.isMounted() && !player.isSkillDisabled(skill)
			&& (!PhantomPvpSkillSafety.requiresRear(skill) || !player.isInFrontOf(target));
	}

	private static boolean nativeDecisionReady(Player player, Creature target, Skill skill, boolean shotAware)
	{
		if (!shotAware || !skill.hasCastPreconditions()) { return explorationSkillReady(player, target, skill); }
		// The scalar model already attests literal weapon masks. Dynamic native conditions stay on the fallback path.
		return skill.isPhysical() && skill.isDamage() && skill.getTargetType() == TargetType.ONE
			&& !player.isMounted() && !player.isSkillDisabled(skill) && skill.matchesScalarWeaponConditions(player.getActiveWeaponItem())
			&& (!PhantomPvpSkillSafety.requiresRear(skill) || !player.isInFrontOf(target));
	}

	public static boolean quietForRest(Player player, Creature target)
	{
		return quiet(player, target, System.nanoTime() + 500_000L);
	}

	private static boolean canSit(Player player)
	{
		return !player.isSitting() && !player.isAttackDisabled() && !player.isOutOfControl() && !player.isImmobilized()
			&& !player.isInStoreMode() && !player.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.WATER);
	}

	private static boolean quiet(Player player, Creature target, long deadline)
	{
		if (player.isMoving() || player.isAttackingOrCastingNow() || (target.isPlayable() ? target.announcesMagicCastAt(null) : target.isCastingNow())
			|| player.isCastingSimultaneouslyNow() || player.getQueuedSkill() != null
			|| !player.recentPlayerAttackers(1).isEmpty()) { return false; }
		final var summon = player.getSummon();
		if (summon != null && !summon.isAlikeDead() && (summon.isAttackingOrCastingNow()
			|| PhantomNativeTravelActions.targetsForCombat(target, summon)
			|| summon.getAttackByList().stream().limit(PhantomTacticalCombat.MAX_SOURCES)
				.anyMatch(attacker -> !attacker.isAlikeDead() && PhantomNativeTravelActions.targetsForCombat(attacker, summon)))) { return false; }
		final var local = localThreats(player, false, deadline);
		return !local.truncated() && local.sources().isEmpty();
	}

	private static LocalThreats localThreats(Player player, boolean considerPull, long deadline)
	{
		final var region = player.getWorldRegion();
		if (region == null) { return new LocalThreats(List.of(), true); }
		final var sources = new ArrayList<LocalSource>();
		int examined = 0;
		for (var adjacent : region.getSurroundingRegions())
		{
			for (var object : adjacent.getVisibleObjects())
			{
				if (++examined > LOCAL_OBSERVATION_LIMIT || (examined & 7) == 0 && System.nanoTime() - deadline >= 0)
				{
					return new LocalThreats(sources, true);
				}
				if (!(object instanceof Creature candidate) || !validSource(player, candidate)) { continue; }
				final boolean incoming = threatens(candidate, player)
					|| candidate.isAttackable() && PhantomNativeTravelActions.targetsForCombat(candidate, player);
				if (incoming && !considerPull) { return new LocalThreats(List.of(new LocalSource(candidate, true)), false); }
				if (!incoming && !(considerPull && candidate instanceof Monster monster && monster.isAggressive()
					&& player.calculateDistance3D(candidate) <= monster.getAggroRange())) { continue; }
				if (sources.size() >= PhantomTacticalCombat.MAX_SOURCES)
				{
					return new LocalThreats(sources, true);
				}
				sources.add(new LocalSource(candidate, incoming));
			}
		}
		return new LocalThreats(sources, false);
	}

	public static boolean selfSkill(Skill skill)
	{
		if (skill == null || skill.getTargetType() != TargetType.SELF || skill.hasNegativeEffect()) { return false; }
		if (AcademyTactics.selfRecoveryRank(AcademyTactics.live(), skill)) { return true; }
		final var composition = PhantomSkillInventory.composition(skill);
		return estimable(skill, composition) && composition.components().stream().allMatch(component ->
			component.handler().equals("Heal") || component.handler().equals("HealPercent") || component.handler().equals("FocusEnergy")
				|| component.handler().equals("FocusSouls")
				|| component.handler().equals("Buff") && component.modifiers().stream().allMatch(modifier -> defensive(modifier.stat())));
	}

	static boolean soloSelfSkill(Skill skill)
	{
		return skill != null && (selfSkill(skill) || PhantomSoloUtility058.inspect(skill).self());
	}

	public static boolean mayConsiderSoloUtility(Player player, Monster npc)
	{
		final var memory = PhantomCombatExperience.active();
		final var advisor = memory == null ? null : memory.nativeAdvisor();
		if (advisor == null) { return false; }
		if (player.isInParty() || player.getInstanceId() != 0)
		{
			advisor.utilitySim().event(PhantomUtilityAdvisor058.Event.CALLER_SCOPE);
			return false;
		}
		return advisor.utilitySim().mayConsider(player, npc);
	}

	public static void observeOrdinarySoloUtility(Player player, Monster npc, boolean normalAttack, Predicate<Skill> admitted)
	{
		final var memory = PhantomCombatExperience.active();
		final var advisor = memory == null ? null : memory.nativeAdvisor();
		if (advisor != null) { advisor.utilitySim().observeOrdinary(player, npc, normalAttack, admitted); }
	}

	public enum OrdinaryBoundary { SELECTED, COMMAND, DECISION, ATTACK_READY }

	public static void observeOrdinaryOpening(Player player, Monster npc, OrdinaryBoundary boundary, boolean normalAttack,
		Predicate<Skill> admitted)
	{
		final var memory = PhantomCombatExperience.active();
		final var advisor = memory == null ? null : memory.nativeAdvisor();
		if (advisor != null) { advisor.utilitySim().observeOpening(player, npc, boundary, normalAttack, admitted); }
	}

	/** A projection still needs a current caller-owned native readiness check before submission. */
	public static boolean hasSupportedProjection(Skill skill)
	{
		return skill != null && estimable(skill, PhantomSkillInventory.composition(skill));
	}

	private static boolean estimable(Skill skill, PhantomSkillInventory.Composition facts)
	{
		return facts.interpretation() == PhantomSkillInventory.Interpretation.ESTIMATED && skill.isActive() && !facts.passive()
			&& !facts.toggle() && !facts.transformation() && facts.area() == 0 && !skill.isAOE()
			&& !skill.isChanneling() && !skill.isSimultaneousCast() && !skill.isSuicideAttack()
			&& !skill.isHeroSkill() && !skill.isGMSkill() && !skill.is7Signs() && skill.getFlyType() == null && skill.getFlyRadius() == 0
			&& (skill.getTargetType() == TargetType.ONE || skill.getTargetType() == TargetType.SELF)
			&& facts.components().stream().allMatch(PhantomTacticalDecision::supportedComponent);
	}

	private static boolean supportedComponent(PhantomSkillInventory.Component component)
	{
		if (component.scope() != EffectScope.GENERAL && component.scope() != EffectScope.SELF
			&& component.scope() != EffectScope.PVE && component.scope() != EffectScope.PVP) { return false; }
		return switch (component.kind())
		{
			case PHYSICAL -> component.handler().equals("PhysicalDamage");
			case MAGIC -> component.handler().equals("MagicalDamage");
			case DRAIN -> component.handler().equals("HpDrain");
			case PERIODIC, CONTROL, ROOT, INTERRUPT -> true;
			case HEAL -> component.handler().equals("Heal") || component.handler().equals("HealPercent");
			case DEFENSE, DEBUFF -> (component.handler().equals("Buff") || component.handler().equals("Debuff"))
				&& !component.modifiers().isEmpty() && component.modifiers().stream().allMatch(modifier -> defensive(modifier.stat()));
			case CHARGE -> component.handler().equals("FocusEnergy") && component.focusChargeParameter() > 0;
			case SOUL -> component.handler().equals("FocusSouls") && component.focusChargeParameter() > 0;
			default -> false;
		};
	}

	private static Action project(Player player, Creature enemy, Skill skill, PhantomSkillInventory.Composition facts,
		boolean pvp, PhantomOpponentObservation opponent, double distance, double patk, double pDef, double mDef,
		DamageContext damageContext, ExperienceFrame experience, AdvisorPlan advisor, Set<Integer> previouslyAdjusted, AcademyTactics.SelfRecovery recovery)
	{
		final boolean self = skill.getTargetType() == TargetType.SELF;
		final Creature receiver = self ? player : enemy;
		final double range = Math.max(40, Math.min(skill.getCastRange(), player.getMagicalAttackRange(skill)));
		if ((!self && distance > range) || skill.isMagic() && player.isMuted() || skill.isPhysical() && player.isPhysicalMuted()
			|| (self || opponent == null) && receiver.isInvulAgainst(skill.getId(), skill.getLevel())
			|| !pvp && skill.isPvPOnly()) { return null; }
		final double mp = player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill);
		if (!Double.isFinite(mp) || mp < 0 || facts.items() > 0 && (facts.itemId() <= 0
			|| player.getInventory().getInventoryItemCount(facts.itemId(), -1) < facts.items())) { return null; }
		final var effects = recovery == null ? modelEffects(player, enemy, skill, facts, pvp, opponent, patk, pDef, mDef) : List.of(recovery.effect());
		if (effects.isEmpty()) { return null; }
		final long reuse = player.getSkillRemainingReuseTime(facts.reuseGroup());
		final boolean resources = player.getCurrentHp() > facts.hp() && player.getCurrentMp() >= mp
			&& player.getCharges() >= facts.charges() && player.getChargedSouls() >= facts.souls();
		final boolean ready = reuse <= 0 && resources;
		final var direct = effects.getFirst();
		if ((damageContext != null || experience != null) && facts.components().size() == 1
			&& (direct.kind() == Kind.PHYSICAL || direct.kind() == Kind.MAGIC))
		{
			double prior = direct.amount();
			double multiplier = damageContext == null ? 1 : CALIBRATION.skillMultiplier(damageContext.encounter(),
				damageContext.npcId(), skill.getId(), skill.getLevel(), damageContext.weaponObjectId(), direct.amount(),
				damageContext.receipt(), damageContext.now());
			final String handler = facts.components().getFirst().handler();
			if (experience != null && (!pvp || handler.equals("MagicalDamage") || handler.equals("PhysicalDamage")))
			{
				// Preserve v1 entries at rest. Only receipts fenced by the native cast feed the new context key.
				final long definition = directCastDefinition(skill, facts, pvp);
				final var encounter = experience.encounter();
				int shots = -1;
				DecisionForecast shot = null;
				if (advisor != null && ready && advisor.admit() && nativeDecisionReady(player, enemy, skill, advisor.advisor.shotAware())
					&& advisorSkill(enemy, skill, facts, direct.amount()))
				{
					final var local = experience.memory().nativeCalibration(experience.profile(), encounter.actor(), encounter.epoch(),
						encounter.target(), experience.context(), skill.getId(), skill.getLevel(), definition, experience.now(), experience.millis());
					final double legacy = multiplier * local.multiplier();
					final var captured = experience.memory().shadowContext(player, skill, experience.context());
					multiplier = legacy;
					if (captured == null) { advisor.advisor.unsupported(); }
					else if (advisor.deadline - System.nanoTime() < ADVISOR_RESERVE_NANOS) { advisor.advisor.deadline(); }
					else if (advisor.advisor.shotAware())
					{
						final var projected = projectShot(player, enemy, skill, facts, direct.kind() == Kind.MAGIC, advisor.advisor);
						if (projected != null && advisor.deadline - System.nanoTime() >= ADVISOR_RESERVE_NANOS)
						{
							prior = projected.prior();
							final var query = new PhantomCombatKnowledgeStore.Query(PhantomCombatKnowledge.Source.NATIVE, 0,
								new PhantomCombatKnowledge.Skill(skill.getId(), skill.getLevel(), definition), captured.after(local.previous()),
								PhantomCombatKnowledge.normalizedShotKey(projected.state().mode()));
							final var generation = advisor.advisor.generation();
							multiplier = advisor.advisor.multiplier(query, prior, 1, experience.millis(), System.nanoTime());
							if (multiplier != 1 && !advisor.advisor.current(generation, System.nanoTime())) { multiplier = 1; }
							shot = new DecisionForecast(skill, query, generation, prior, experience.damage().receipt(), projected, multiplier != 1);
							advisor.forecasts.add(shot);
							advisor.advisor.shot(ShotEvent.ELIGIBLE);
						}
					}
					else
					{
						shots = decisionShots(player);
						final var query = new PhantomCombatKnowledgeStore.Query(PhantomCombatKnowledge.Source.NATIVE, 0,
							new PhantomCombatKnowledge.Skill(skill.getId(), skill.getLevel(), definition), captured.after(local.previous()), shots);
						final var generation = advisor.advisor.generation();
						multiplier = advisor.advisor.multiplier(query, direct.amount(), legacy, experience.millis(), System.nanoTime());
						if (multiplier != legacy)
						{
							if (advisor.advisor.current(generation, System.nanoTime()))
							{ advisor.forecasts.add(new DecisionForecast(skill, query, generation, direct.amount(), experience.damage().receipt(), null, true)); }
							else { multiplier = legacy; }
						}
					}
				}
				else
				{
					multiplier *= experience.memory().multiplier(experience.profile(), encounter.actor(), encounter.epoch(), encounter.target(),
						experience.context(), skill.getId(), skill.getLevel(), definition, experience.now(), experience.millis());
				}
				final double expected = pvp ? direct.amount() : Math.min(direct.amount(), enemy.getCurrentHp());
				experience.trials().put(skill.getId(), new ExperienceTrial(experience, definition, expected, skill.getLevel(), TrialKind.DIRECT, shots, shot));
			}
			if (prior != direct.amount() || multiplier != 1)
			{
				effects.set(0, new Effect(direct.kind(), prior * multiplier, direct.seconds(), direct.likelihood()));
			}
		}
		else if (experience != null && !directDamageOnly(experience) && direct.kind() == Kind.CONTROL && skill.getTargetType() == TargetType.ONE
			&& skill.isRemovedOnDamage() && skill.hasEffectType(EffectType.SLEEP))
		{
			final long definition = EXACT_CAST_DEFINITION | Integer.toUnsignedLong(java.util.Objects.hash(skill.getId(), skill.getLevel(),
				skill.getHitTime(), facts.duration(), facts.activationRate(), facts.components()));
			final var encounter = experience.encounter();
			final boolean predictsEscape = player.getCurrentHp() < player.getMaxHp() * 0.55 && experience.context().situation() >= 16;
			final double multiplier = experience.memory().multiplier(experience.profile(), encounter.actor(), encounter.epoch(), encounter.target(),
				experience.context().sleepSequence(predictsEscape), skill.getId(), skill.getLevel(), definition, experience.now(), experience.millis());
			experience.trials().put(skill.getId(), new ExperienceTrial(experience, definition, direct.seconds(), skill.getLevel(), TrialKind.SLEEP));
			if (multiplier != 1)
			{
				effects.set(0, new Effect(direct.kind(), direct.amount(), direct.seconds(), Math.clamp(direct.likelihood() * multiplier, 0, 1)));
			}
		}
		else if (!pvp && experience != null && !directDamageOnly(experience) && direct.kind() == Kind.PERIODIC && skill.getTargetType() == TargetType.ONE
			&& facts.components().size() == 1)
		{
			final var component = facts.components().getFirst();
			final long tickMillis = component.ticks() * PlayerConfig.EFFECT_TICK_RATIO;
			if (tickMillis > 0 && (component.handler().equals("DamOverTime") || component.handler().equals("DamOverTimePercent")))
			{
				final long definition = EXACT_CAST_DEFINITION | Integer.toUnsignedLong(java.util.Objects.hash(skill.getId(), skill.getLevel(),
					skill.getHitTime(), facts.duration(), facts.activationRate(), component, tickMillis));
				final var encounter = experience.encounter();
				final double multiplier = experience.memory().multiplier(experience.profile(), encounter.actor(), encounter.epoch(),
					encounter.target(), experience.context().periodicDamage(), skill.getId(), skill.getLevel(), definition, experience.now(), experience.millis());
				experience.trials().put(skill.getId(), new ExperienceTrial(experience, definition,
					direct.amount() * tickMillis / 1000, skill.getLevel(), TrialKind.PERIODIC));
				if (multiplier != 1)
				{
					effects.set(0, new Effect(direct.kind(), direct.amount() * multiplier, direct.seconds(), direct.likelihood()));
				}
			}
		}
		final double seconds = Math.clamp(Formulas.calcAtkSpd(player, skill, skill.getHitTime()) / 1000.0 + skill.getCoolTime() / 1000.0, 0.25, 6);
		if (previouslyAdjusted != null && effects.getFirst() != direct) { previouslyAdjusted.add(skill.getId()); }
		final boolean shortlyReady = reuse > 0 && reuse <= MAX_REUSE_WAIT_MILLIS && resources && !facts.conditional();
		final boolean redundant = !self && opponent != null ? PlayerNativeEvidence.observedOwnSleep(player, enemy, skill)
			: effects.stream().noneMatch(effect -> effect.kind() == Kind.PHYSICAL || effect.kind() == Kind.MAGIC || effect.kind() == Kind.HEAL)
			&& (receiver.isAffectedBySkill(skill.getId()) || !skill.getAbnormalType().isNone()
				&& receiver.getEffectList().getBuffInfoByAbnormalType(skill.getAbnormalType()) != null
				|| effects.getFirst().kind() == Kind.CONTROL && (receiver.isStunned() || receiver.isSleeping() || receiver.isParalyzed()));
		return new Action(skill.getId(), facts.reuseGroup(), ready, shortlyReady || reuse <= 0 && (ready || !facts.conditional() || facts.charges() > 0 || facts.souls() > 0),
			seconds, facts.reuseMillis() / 1000.0, mp, facts.hp(), Math.min(0.25, facts.items() * 0.025),
			facts.charges(), facts.souls(), redundant, effects, Math.max(0, reuse) / 1000.0, self ? Double.POSITIVE_INFINITY : range, 0);
	}

	static boolean exactCastDefinition(long definition) { return (definition >>> Integer.SIZE) == 1; }

	static long directCastDefinition(Skill skill, PhantomSkillInventory.Composition facts, boolean pvp)
	{
		return EXACT_CAST_DEFINITION | Integer.toUnsignedLong(java.util.Objects.hash(skill.getId(), skill.getLevel(),
			skill.getHitTime(), skill.getCoolTime(), skill.getPower(pvp, !pvp), facts.reuseMillis(), facts.duration(), facts.components().getFirst().handler()));
	}

	static int decisionShots(Player player)
	{
		return (player.isChargedShot(ShotType.SOULSHOTS) ? 1 : 0)
			| (player.isChargedShot(ShotType.SPIRITSHOTS) ? 2 : 0)
			| (player.isChargedShot(ShotType.BLESSED_SPIRITSHOTS) ? 4 : 0);
	}

	private static ShotFacts shotFacts(Player player, Creature enemy, Skill skill, boolean magic)
	{
		return new ShotFacts(magic, magic ? player.getMAtk(enemy, skill) : player.getPAtk(enemy),
			skill.getPower(player, enemy, false, true), Math.max(1, magic ? enemy.getMDef(player, skill) : enemy.getPDef(player)));
	}

	private static ShotForecast projectShot(Player player, Creature enemy, Skill skill, PhantomSkillInventory.Composition facts,
		boolean magic, PhantomNativeCombatAdvisor advisor)
	{
		if (!player.getAutoSoulShot().isEmpty()) { advisor.shot(ShotEvent.AUTO_ENABLED); }
		final var capture = PhantomNativeShotContext.capture(player, skill, magic);
		if (capture.state() == null)
		{
			advisor.shot(capture.status() == PhantomNativeShotContext.Status.DEPLETED ? ShotEvent.DEPLETED : ShotEvent.UNCERTAIN);
			return null;
		}
		advisor.shot(ShotEvent.KNOWN);
		final var result = new ShotForecast(capture.state(), shotFacts(player, enemy, skill, magic), facts);
		return advisorSkill(enemy, skill, facts, result.prior()) ? result : null;
	}

	private static boolean advisorSkill(Creature target, Skill skill, PhantomSkillInventory.Composition facts, double stock)
	{
		final var component = facts.components().getFirst();
		return skill.getTargetType() == TargetType.ONE && !skill.isTriggeredSkill() && !skill.isDebuff()
			&& facts.affectScope().equals("ONE") && (component.scope() == EffectScope.GENERAL || component.scope() == EffectScope.PVE)
			&& component.instant() && !component.conditional() && component.drainRatio() == 0
			&& (component.handler().equals("MagicalDamage") || component.handler().equals("PhysicalDamage"))
			&& stock > 0 && Double.isFinite(stock) && stock * 1.10 < target.getCurrentHp()
			&& target.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, target, skill) == 0
			&& target.calcStat(Stat.REFLECT_SKILL_MAGIC, 0, target, skill) == 0
			&& target.calcStat(Stat.REFLECT_SKILL_PHYSIC, 0, target, skill) == 0
			&& target.calcStat(Stat.VENGEANCE_SKILL_MAGIC_DAMAGE, 0, target, skill) == 0
			&& target.calcStat(Stat.VENGEANCE_SKILL_PHYSICAL_DAMAGE, 0, target, skill) == 0;
	}

	private static List<Effect> modelEffects(Player player, Creature enemy, Skill skill, PhantomSkillInventory.Composition facts,
		boolean pvp, PhantomOpponentObservation opponent, double patk, double pDef, double mDef)
	{
		final var effects = new ArrayList<Effect>(facts.components().size() + 1);
		final double duration = Math.clamp(facts.duration(), 0, 6);
		final double power = Math.max(0, skill.getPower(pvp, !pvp));
		final double magic = plainDirectDamage(true, player.getMAtk(opponent == null ? enemy : null, skill), power, mDef);
		final double physical = plainDirectDamage(false, patk, power, pDef);
		final boolean self = skill.getTargetType() == TargetType.SELF;
		final double magicAdmission = !self && !pvp ? 1 - Formulas.magicSkillEvasionChance(enemy, skill) / 100 : 1;
		for (var component : facts.components())
		{
			if (component.scope() == EffectScope.PVE && pvp || component.scope() == EffectScope.PVP && !pvp) { continue; }
			final boolean selfEffect = self || component.scope() == EffectScope.SELF;
			final double hostileAdmission = selfEffect ? 1 : magicAdmission;
			final double likelihood = (component.conditional() ? 0.35 : 0.8) * hostileAdmission;
			switch (component.kind())
			{
				case PHYSICAL -> { if (!selfEffect) { effects.add(new Effect(Kind.PHYSICAL, physical, 0, likelihood)); } }
				case MAGIC -> { if (!selfEffect && power > 0) { effects.add(new Effect(Kind.MAGIC, magic, 0, likelihood)); } }
				case DRAIN ->
				{
					if (!selfEffect && power > 0)
					{
						effects.add(new Effect(Kind.MAGIC, magic, 0, likelihood));
						effects.add(new Effect(Kind.DRAIN, component.drainRatio(), 0, 1));
					}
				}
				case PERIODIC ->
				{
					if (!selfEffect && duration > 0)
					{
						// Handler-local tick power can be unavailable through native introspection. Keep a low prior.
						final double pool = opponent == null ? enemy.getMaxHp() : opponent.effectivePool();
						effects.add(new Effect(Kind.PERIODIC, power > 0 ? power / Math.max(1, duration) : pool * 0.025, duration, 0.45 * hostileAdmission));
					}
				}
				case HEAL ->
				{
					if (selfEffect && player.getCurrentHp() < player.getMaxHp() * 0.85)
					{
						double healing = component.handler().equals("HealPercent") && power > 0 ? player.getMaxHp() * Math.min(100, power) / 100
							: power > 0 ? power : player.getMaxHp() * 0.15;
						if (!skill.isStatic() && component.handler().equals("Heal") && Formulas.hasHealEffectModifier(player))
						{
							final double base = skill.getEffects(component.scope()).stream().filter(effect -> effect.getName().equals("Heal"))
								.mapToDouble(effect -> effect.getBaseInstantHeal(player.getMaxHp())).findFirst().orElse(healing);
							healing = PhantomSupportEffectAuthority.projectedHealNormal(player, player, skill, base)
								* (1 + 2 * Formulas.healCriticalChance(player, player, skill));
						}
						if (healing > 0 && Double.isFinite(healing)) { effects.add(new Effect(Kind.HEAL, healing, 0, likelihood)); }
					}
				}
				case CONTROL, ROOT, INTERRUPT ->
				{
					if (!selfEffect && (opponent != null || !enemy.isRaid() && !enemy.isStunned() && !enemy.isParalyzed() && !enemy.isSleeping()))
					{
						final double chance = stockControlChance(facts.activationRate());
						effects.add(new Effect(component.kind(), 1, Math.max(0.5, duration), chance * likelihood));
					}
				}
				case DEFENSE, DEBUFF ->
				{
					if (duration > 0 && component.modifiers().stream().anyMatch(modifier -> defensive(modifier.stat())))
					{
						effects.add(new Effect(selfEffect ? Kind.DEFENSE : Kind.DEBUFF, 0.15, duration, likelihood));
					}
				}
				case CHARGE ->
				{
					if (selfEffect && !component.conditional())
					{
						effects.add(new Effect(Kind.CHARGE, 1, 0, 1, component.focusChargeParameter()));
					}
				}
				case SOUL ->
				{
					if (selfEffect && !component.conditional())
					{
						final int maximumSouls = (int) player.calcStat(Stat.MAX_SOULS, 0, null, null);
						if (maximumSouls > 0)
						{
							effects.add(new Effect(Kind.SOUL, component.focusChargeParameter(), 0, 1, maximumSouls));
						}
					}
				}
				default -> { }
			}
		}
		return effects;
	}

	static double plainDirectDamage(boolean magic, double offense, double power, double defense)
	{
		return magic ? 91 * Math.sqrt(Math.max(0, offense)) * power / defense : 70 * (offense + power) / defense;
	}

	private static boolean defensive(String stat) { return "POWER_DEFENCE".equals(stat) || "MAGIC_DEFENCE".equals(stat); }

	private static Scene scene(Player player, Creature target, PlayerNativeWork.Owner owner, boolean pvp,
		PhantomOpponentObservation opponent, double priorDps, long deadline, AcademyKnowledge academy)
	{
		final List<Source> sources = new ArrayList<>();
		final var seen = new HashSet<Integer>();
		final var attackers = player.getAttackByList();
		final var recent = player.recentPlayerAttackers(PhantomTacticalCombat.MAX_SOURCES);
		final boolean fighting = threatens(target, player) || attackers.contains(target)
			|| target.isAttackable() && PhantomNativeTravelActions.targetsForCombat(target, player)
			|| recent.contains(target.getObjectId()) || target.isAttackingNow() && target.getTarget() == player;
		sources.add(source(player, target, opponent, fighting, true, academy, deadline));
		seen.add(target.getObjectId());
		int examined = 0;
		for (Creature attacker : attackers)
		{
			if (++examined >= PhantomTacticalCombat.MAX_SOURCES || sources.size() >= PhantomTacticalCombat.MAX_SOURCES) { break; }
			if (validSource(player, attacker) && seen.add(attacker.getObjectId()))
			{ sources.add(source(player, attacker, observedPlayer(player, attacker), true, false, academy, deadline)); }
		}
		for (int objectId : recent)
		{
			if (sources.size() >= PhantomTacticalCombat.MAX_SOURCES) { break; }
			if (World.getInstance().findObject(objectId) instanceof Creature attacker && validSource(player, attacker) && seen.add(objectId))
			{
				sources.add(source(player, attacker, observedPlayer(player, attacker), true, false, academy, deadline));
			}
		}
		final LocalThreats local = localThreats(player, true, deadline);
		boolean truncated = local.truncated() || attackers.size() + recent.size() >= PhantomTacticalCombat.MAX_SOURCES;
		for (LocalSource contact : local.sources())
		{
			if (seen.contains(contact.creature().getObjectId())) { continue; }
			if (sources.size() >= PhantomTacticalCombat.MAX_SOURCES || System.nanoTime() - deadline >= 0)
			{
				truncated = true;
				break;
			}
			seen.add(contact.creature().getObjectId());
			sources.add(source(player, contact.creature(), observedPlayer(player, contact.creature()), contact.incoming(), false, academy, deadline));
		}
		if (sources.size() < PhantomTacticalCombat.MAX_SOURCES)
		{
			truncated |= addZoneSources(sources, worldZonePressure(player, academy, deadline), deadline);
		}
		final double targetPool = opponent == null ? target.getCurrentHp() : opponent.effectivePool();
		final double maximumPool = opponent == null ? target.getMaxHp() : opponent.effectivePool();
		final double regen = target.isNpc() ? Formulas.calcHpRegen(target) / 3 : maximumPool * 0.008;
		double outgoing = priorDps;
		if (!pvp && target instanceof Monster monster && owner != null && owner.nativeObservationHealthy() && owner.evidence() != null)
		{
			final var identity = new Encounter(player.getObjectId(), owner.epoch(), player.getActiveClass(), player.getClassIndex(), monster.getNativeEvidenceTarget());
			outgoing = CALIBRATION.estimate(identity, owner.evidence().lastDamage(), priorDps, System.nanoTime());
		}
		return new Scene(player.getCurrentHp(), player.getMaxHp(), player.getCurrentCp(), player.getCurrentMp(), player.getMaxMp(),
			player.getCharges(), player.getChargedSouls(), targetPool, maximumPool, Math.max(0, regen), outgoing, pvp, truncated, sources,
			player.getMaxRecoverableHp());
	}

	private static boolean validSource(Player actor, Creature source)
	{
		return source != actor && !source.isInvisible() && !source.isAlikeDead() && source.getInstanceId() == actor.getInstanceId()
			&& actor.calculateDistance3D(source) <= 1400;
	}

	private static boolean threatens(Creature source, Player actor)
	{
		if (source.isPlayable())
		{
			return source.isAttackingNow() && source.getTarget() == actor || source.announcesMagicCastAt(actor)
				|| actor.recentPlayerAttackNanos(source.getObjectId()) > 0;
		}
		return source.announcesMagicCastAt(actor)
			|| source.hasAI() && (source.getAI().getAttackTarget() == actor || source.isCastingNow() && source.getAI().getCastTarget() == actor)
			|| source instanceof Monster monster && monster.getMostHated() == actor;
	}

	private static PhantomOpponentObservation observedPlayer(Player actor, Creature enemy)
	{
		return enemy.isPlayable() ? PhantomOpponentObservation.observe(actor, enemy) : null;
	}

	/** Bounded support estimate for a visible ally using the same incoming damage model. */
	public static OptionalInt supportDangerMillis(Player recipient, List<Integer> observedAttackers, long deadline)
	{
		return supportDangerMillis(recipient, observedAttackers, deadline, AcademyTactics.live());
	}

	static OptionalInt supportDangerMillis(Player recipient, List<Integer> observedAttackers, long deadline, AcademyKnowledge academy)
	{
		return supportDangerMillis(recipient, observedAttackers, deadline, academy, worldZonePressure(recipient, academy, deadline));
	}

	/** The same danger calculation with a guarded private zone projection supplied by a native observation. */
	public static OptionalInt supportZoneDangerMillis(Player recipient, AcademyTactics.ZoneDamage exposure, long deadline)
	{
		return supportDangerMillis(recipient, List.of(), deadline, null, exposure == null ? List.of() : List.of(exposure));
	}

	/** Private scenes use the same stacking and incoming threat model as world support. */
	public static OptionalInt supportZoneDangerMillis(Player recipient, List<Integer> observedAttackers, List<EffectZone> zones,
		AcademyKnowledge academy, long deadline)
	{
		if (!AcademyEffectTrace.privateOwner(recipient)) { return OptionalInt.empty(); }
		return supportDangerMillis(recipient, observedAttackers, deadline, academy, zonePressure(recipient, zones, academy, deadline, false));
	}

	private static List<AcademyTactics.ZoneDamage> worldZonePressure(Player recipient, AcademyKnowledge academy, long deadline)
	{
		if (academy == null || !academy.products() || recipient.isAlikeDead() || recipient.isInOlympiadMode()) { return List.of(); }
		return zonePressure(recipient, ZoneManager.getInstance().getZones(recipient), academy, deadline, true);
	}

	static AcademyTactics.ZoneAttackTiming zoneAttackTiming(Player actor, Iterable<? extends ZoneType> zones,
		AcademyKnowledge academy, long deadline, boolean learnedOnly)
	{
		AcademyTactics.ZoneAttackTiming slowest = null;
		for (var source : zones)
		{
			if (System.nanoTime() - deadline >= 0) { break; }
			if (!(source instanceof EffectZone zone) || !zone.isEnabled()) { continue; }
			for (var rank : zone.configuredRanks().entrySet())
			{
				if (System.nanoTime() - deadline >= 0) { break; }
				if (learnedOnly && !academy.hasComponentRank(rank.getKey(), rank.getValue())) { continue; }
				final var skill = SkillData.getInstance().getExactSkill(rank.getKey(), rank.getValue());
				final var timing = AcademyTactics.projectedZoneAttackTiming(actor, zone, skill, academy);
				if (timing != null && (!learnedOnly || timing.estimate() != null)
					&& (slowest == null || timing.seconds() > slowest.seconds())) { slowest = timing; }
			}
		}
		return slowest;
	}

	private record ZonePressure(int level, AcademyTactics.ZoneDamage damage)
	{
		boolean takesPriorityOver(ZonePressure other)
		{
			if (damage.active() != other.damage.active()) { return damage.active(); }
			return level > other.level || level == other.level && damage.dps() > other.damage.dps();
		}
	}

	private static List<AcademyTactics.ZoneDamage> zonePressure(Player recipient, Iterable<? extends ZoneType> zones,
		AcademyKnowledge academy, long deadline, boolean learnedOnly)
	{
		final var slots = new java.util.TreeMap<Integer, ZonePressure>();
		for (var source : zones)
		{
			if (System.nanoTime() - deadline >= 0) { break; }
			if (!(source instanceof EffectZone zone) || !zone.isEnabled()) { continue; }
			for (var rank : zone.configuredRanks().entrySet())
			{
				if (System.nanoTime() - deadline >= 0) { break; }
				final var skill = SkillData.getInstance().getExactSkill(rank.getKey(), rank.getValue());
				final var pressure = AcademyTactics.projectedZoneDamage(recipient, zone, skill, academy);
				if (pressure == null || learnedOnly && pressure.estimates().isEmpty() && !pressure.active()) { continue; }
				final int key = skill.getAbnormalType().isNone() ? -skill.getId() : skill.getAbnormalType().ordinal();
				final var candidate = new ZonePressure(skill.getAbnormalLevel(), pressure);
				slots.merge(key, candidate, (prior, added) -> added.takesPriorityOver(prior) ? added : prior);
			}
		}
		return slots.values().stream().map(ZonePressure::damage).toList();
	}

	private static OptionalInt supportDangerMillis(Player recipient, List<Integer> observedAttackers, long deadline, AcademyKnowledge academy,
		List<AcademyTactics.ZoneDamage> exposure)
	{
		if (recipient.isAlikeDead() || System.nanoTime() - deadline >= 0) { return OptionalInt.empty(); }
		final int limit = PhantomTacticalCombat.MAX_SOURCES;
		final var attackers = new java.util.LinkedHashSet<>(recipient.recentPlayerAttackers(limit));
		attackers.addAll(observedAttackers.stream().limit(limit).toList());
		final var sources = new ArrayList<Source>();
		for (int id : attackers)
		{
			if (sources.size() >= limit || System.nanoTime() - deadline >= 0) { break; }
			if (World.getInstance().findObject(id) instanceof Creature enemy && validSource(recipient, enemy))
			{
				final boolean incoming = threatens(enemy, recipient);
				if (!incoming && (!(enemy instanceof Monster) || !enemy.isCastingNow())) { continue; }
				final var projection = source(recipient, enemy, observedPlayer(recipient, enemy), incoming, false, academy, deadline);
				if (projection.incoming()) { sources.add(projection); }
			}
		}
		final boolean zoneTruncated = addZoneSources(sources, exposure, deadline);
		if (sources.isEmpty()) { return OptionalInt.empty(); }
		final double hp = recipient.getCurrentHp();
		final double cp = recipient.getCurrentCp();
		final var scene = new Scene(hp, recipient.getMaxHp(), cp, 0, 0, 0, 0, 0, 0, 0,
			sources.stream().anyMatch(Source::cpEligible), zoneTruncated || attackers.size() > limit || System.nanoTime() - deadline >= 0, sources);
		final var threat = PhantomTacticalCombat.threat(scene);
		if (threat.pendingHpBurst() >= hp || threat.pendingBurst() >= hp + cp) { return OptionalInt.of(0); }
		if (Double.isFinite(threat.dangerSeconds()))
		{ return OptionalInt.of((int) Math.min(Integer.MAX_VALUE, 1000 * threat.dangerSeconds())); }
		final double arrival = sources.stream().filter(Source::incoming).filter(Source::reachable)
			.mapToDouble(Source::arrivalSeconds).min().orElse(Double.POSITIVE_INFINITY);
		return Double.isFinite(arrival) ? OptionalInt.of((int) Math.min(Integer.MAX_VALUE, 1000 * arrival)) : OptionalInt.empty();
	}

	private static boolean addZoneSources(List<Source> sources, List<AcademyTactics.ZoneDamage> exposure, long deadline)
	{
		for (var zone : exposure)
		{
			if (sources.size() >= PhantomTacticalCombat.MAX_SOURCES || System.nanoTime() - deadline >= 0) { return true; }
			sources.add(new Source(zone.dps(), 0, true, true, false, false, 0, .8, false, false));
		}
		return false;
	}

	private static Source source(Player actor, Creature enemy, PhantomOpponentObservation opponent, boolean incoming, boolean primary,
		AcademyKnowledge academy, long deadline)
	{
		final double distance = actor.calculateDistance3D(enemy);
		final var geo = GeoEngine.getInstance();
		final boolean line = distance <= 1200 && geo.canSeeTarget(enemy, actor);
		if (opponent != null)
		{
			final boolean casting = opponent.casting() && enemy.announcesMagicCastAt(actor);
			final double arrival = Math.max(0, distance - opponent.reach()) / 120;
			return new Source(opponent.damagePerSecond(), casting ? opponent.burst() : 0, incoming, line, casting,
				primary, arrival, opponent.confidence(), enemy.isPlayer(), primary && opponent.footAttack());
		}
		final long quietCastMillis = line && enemy instanceof Monster monster ? observedQuietNpcCastMillis(monster) : 0;
		final var castProjection = quietCastMillis == 0 && line && enemy instanceof Monster monster
			? AcademyTactics.announcedNpcBurst(actor, monster, academy, true) : null;
		final boolean casting = quietCastMillis == 0 && (castProjection != null || enemy.announcesMagicCastAt(actor)
			|| enemy.isCastingNow() && (incoming || enemy.getTarget() == actor));
		final double range = casting ? 600 : Math.max(40, enemy.getPhysicalAttackRange());
		final boolean within = distance <= range + actor.getCollisionRadius() + enemy.getTemplate().getCollisionRadius();
		final boolean reachable = line && (within || !enemy.isMovementDisabled());
		final double arrival = within ? 0 : Math.max(0, distance - range) / Math.max(1, enemy.getRunSpeed());
		double dps = 70 * enemy.getPAtk(actor) / Math.max(1, actor.getPDef(enemy)) * Math.clamp(enemy.getPAtkSpd() / 500, 0.4, 3);
		if (incoming && line && academy != null && academy.products() && enemy instanceof Monster monster
			&& EffectZone.SWAMP_MONSTERS.contains(monster.getId()) && System.nanoTime() - deadline < 0)
		{
			final var forecast = AcademyTactics.swampPressure(actor, monster, ZoneManager.getInstance().getZones(monster),
				academy, deadline, true);
			if (forecast != null) { dps *= forecast.multiplier(); }
		}
		final double defaultBurst = casting ? Math.max(dps, 91 * Math.sqrt(Math.max(0, enemy.getMAtk(actor, null))) * 8 / Math.max(1, actor.getMDef(enemy, null))) : 0;
		final double burst = castProjection == null ? defaultBurst : castProjection.estimate() == null
			? Math.max(defaultBurst, castProjection.amount()) : castProjection.amount();
		return new Source(dps, burst, incoming || castProjection != null, reachable || castProjection != null, casting, primary,
			castProjection == null ? Math.max(arrival, quietCastMillis / 1000.0) : 0, 0.8, false,
			primary && L2jCombatBackend.observedFootAttack(enemy));
	}

	static long observedQuietNpcCastMillis(Monster source)
	{
		if (!source.isCastingNow() || source.isCastingSimultaneouslyNow()) { return 0; }
		final var nativeCast = source.observeNativeMagicUse(1);
		final var task = nativeCast.primary();
		if (nativeCast.simultaneous() || task == null || task.status() != MagicUseTask.TargetStatus.READY
			|| task.disposition() != MagicUseTask.Disposition.HARMLESS || !task.targets().equals(List.of(source))
			|| task.skill() == null || task.skill().getTargetType() != TargetType.SELF || !task.skill().getAbnormalType().isNone())
		{ return 0; }
		for (var scope : EffectScope.values()) { if (task.skill().hasEffects(scope)) { return 0; } }
		final long remaining = source.getNativeCastNextPhaseRemainingMillis(false);
		return nativeCast.isCurrent() ? Math.max(0, remaining) : 0;
	}

	private static long generation(Creature target)
	{
		return target instanceof Monster monster ? monster.getNativeEvidenceTarget().spawnGeneration() : 0;
	}

	/** Observe only a native task captured while publishing this specific tactical choice. */
	public static <T> T observeCast(Player actor, Creature target, Choice choice, java.util.function.Supplier<T> nativeCast)
	{
		final long now = System.nanoTime();
		final var trial = choice.experience();
		if (actor.getNativeWorkOwner() != choice.owner()
			|| !choice.owner().nativeObservationHealthy() || !choice.owner().isCurrent() || choice.owner().sealed()
			|| choice.owner().evidence() == null)
		{
			return nativeCast.get();
		}
		if (trial == null)
		{
			if (!AcademyFollowup.eligibleOpening(choice, target)) { return nativeCast.get(); }
			final var identity = new PlayerNativeEvidence.CastIdentity(AcademyTactics.comparativeControl(choice.skill()));
			final var pending = AcademyFollowup.arm(choice, actor, target, identity);
			if (target instanceof Player opponent)
			{
				return pending == null ? nativeCast.get()
					: PlayerNativeEvidence.observePvpCastDispatch(choice.owner(), opponent, choice.skill(), identity, damage -> pending.settled(), nativeCast);
			}
			return PlayerNativeEvidence.observeCastDispatch(choice.owner(), (Monster) target, choice.skill(), identity, nativeCast);
		}
		final var frame = trial.frame();
		final var encounter = frame.encounter();
		final var memory = frame.memory();
		if (memory != PhantomCombatExperience.active()) { return nativeCast.get(); }
		final var shot = trial.shot();
		final var shotForecast = shot == null ? null : shot.shot();
		final boolean shotCurrent = shotForecast != null && shotForecast.dispatchCurrent(actor, target, choice.skill());
		final var cast = new PlayerNativeEvidence.CastIdentity(AcademyFollowup.eligibleOpening(choice, target) && AcademyTactics.comparativeControl(choice.skill()));
		final var academyStep = AcademyFollowup.arm(choice, actor, target, cast);
		if (trial.kind() == TrialKind.SLEEP)
		{
			final var skill = choice.skill();
			final var context = frame.context();
			final long profile = frame.profile(), definition = trial.definition();
			final int rank = trial.rank();
			final double expected = trial.expected();
			return PlayerNativeEvidence.observeSleepCastDispatch(choice.owner(), target, skill, cast, outcome ->
			{
				if (memory == PhantomCombatExperience.active())
				{
					final double required = outcome.escaped() ? outcome.escapeCastMillis() / 1000.0 : expected;
					memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(profile, encounter.actor(), encounter.epoch(),
						encounter.target(), context.sleepSequence(outcome.escaped()), skill.getId(), rank, definition, required, outcome.heldSeconds(),
						System.nanoTime(), System.currentTimeMillis()));
				}
			}, nativeCast);
		}
		if (trial.kind() == TrialKind.PERIODIC && target instanceof Monster monster)
		{
			final var skill = choice.skill();
			final var context = frame.context().periodicDamage();
			final long profile = frame.profile(), definition = trial.definition();
			final int rank = trial.rank();
			final double expected = trial.expected();
			return PlayerNativeEvidence.observePeriodicCastDispatch(choice.owner(), monster, skill, cast, hp ->
			{
				if (memory == PhantomCombatExperience.active())
				{
					memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(profile, encounter.actor(), encounter.epoch(),
						encounter.target(), context, skill.getId(), rank, definition, expected, hp, System.nanoTime(), System.currentTimeMillis()));
				}
			}, nativeCast);
		}
		if (target instanceof Player opponent && frame.context().route() == PhantomCombatExperience.PVP_DAMAGE_ROUTE)
		{
			final var skill = choice.skill();
			final var context = frame.context();
			final long profile = frame.profile();
			final int rank = trial.rank();
			final long definition = trial.definition();
			final double expected = trial.expected();
			return PlayerNativeEvidence.observePvpCastDispatch(choice.owner(), opponent, skill, cast, damage ->
			{
				if (academyStep != null) { academyStep.settled(); }
				final long completed = System.nanoTime();
				if (memory == PhantomCombatExperience.active() && completed - now <= PhantomCombatExperience.MAX_ACTION_NANOS)
				{
					memory.queueOutcome(new PhantomCombatExperience.ObservedOutcome(profile, encounter.actor(), encounter.epoch(),
						encounter.target(), context, skill.getId(), rank, definition, expected, damage, completed, System.currentTimeMillis()));
				}
			}, nativeCast);
		}
		final var damage = frame.damage();
		if (damage == null || !(target instanceof Monster monster)) { return nativeCast.get(); }
		final var shadow = memory.shadowContext(actor, choice.skill(), frame.context());
		final var matched = MATCHED_DISPATCH.get() == choice ? choice.matched() : null;
		final var paid = matched == null ? null : matched.paid();
		final var reserve = paid != null && paid.context().reserve() != null ? new ReserveReceipt(matched, actor, monster, choice.skill().isMagic()) : null;
		final var paidChannel = paid == null ? null : paid.context().channel(choice.skill().getId());
		final var ordinary = choice.ordinaryAction() != null && choice.ordinaryAction().dispatchCurrent(actor, monster)
			? new PhantomOrdinaryActionForecast.CastSettlement(choice.ordinaryAction(), actor, monster, cast) : null;
		final var impact = shotCurrent || paidChannel != null || ordinary != null ? new ShotImpactAdmission() : null;
		final int shots = trial.nativeShots() >= 0 && trial.nativeShots() == decisionShots(actor)
			&& advisorEncounter(actor, monster) == null && explorationSkillReady(actor, target, choice.skill())
			&& advisorSkill(target, choice.skill(), PhantomSkillInventory.composition(choice.skill()), trial.expected())
			? trial.nativeShots() : -1;
		memory.accept(frame.profile(), actor.getObjectId(), encounter.epoch(), encounter.target(), frame.context(),
			choice.skill().getId(), trial.rank(), trial.definition(), choice.classIndex(), damage.weaponObjectId(),
			trial.expected(), damage.receipt() == null ? 0 : damage.receipt().sequence(), now, cast, choice.experimental(), shadow, shots, monster.getCurrentHp(),
			shotCurrent ? new PhantomCombatExperience.ShotTrial(shotForecast.state().mode(), shot.stock(), shot.query().context(),
				() -> impact.nativeEvidence) : null,
			matched == null && !choice.openingAdvised() || reserve != null ? null : hit ->
			{
				if (choice.openingAdvised())
				{
					final var advice = choice.utility();
					if (advice.current()) { advice.owner().event(PhantomUtilityAdvisor058.Event.NATIVE_060); }
					return;
				}
				if (paid == null || impact.paidSimEvidence && hit.actualShot() == paidChannel.mode() && paid.witnessedDebit(actor, paidChannel)
					&& paid.advisor().current() == paid.generation())
				{ matched.appliedOnce(); }
				else { paid.advisor().record(Event.RECEIPT_MISMATCH); }
			}, paidChannel != null, ordinary != null);
		try
		{
			final var skill = choice.skill();
			return PlayerNativeEvidence.observeCastDispatch(choice.owner(), monster, skill, cast, impact == null ? null : () ->
			{
				if (memory != PhantomCombatExperience.active()) { return false; }
				final boolean nativeEvidence = shotCurrent && shotForecast.effectCurrent(actor, monster, skill);
				final boolean paidEvidence = reserve != null ? advisorEncounter(actor, monster, true) == null && reserve.skillImpact()
					: paidChannel != null && paid.advisor().current() == paid.generation()
					&& choice.owner() == actor.getNativeWorkOwner() && paid.context().weapon() == actor.getActiveWeaponInstance()
					&& actor.getAutoSoulShot().isEmpty() && advisorEncounter(actor, monster, true) == null && paid.witnessedDebit(actor, paidChannel);
				impact.nativeEvidence = nativeEvidence;
				impact.paidSimEvidence = paidEvidence;
				final boolean ordinaryEvidence = ordinary != null && ordinary.impact();
				return nativeEvidence || paidEvidence || ordinaryEvidence;
			}, reserve == null && ordinary == null ? null : () ->
			{
				if (reserve != null) { reserve.launched(); }
				if (ordinary != null) { ordinary.launched(); }
			}, reserve == null && ordinary == null ? null : timed ->
			{
				if (reserve != null) { reserve.finishedSkill(skill, cast, impact.paidSimEvidence, timed); }
				if (ordinary != null) { ordinary.finished(memory, timed); }
			}, ordinary != null, nativeCast);
		}
		finally
		{
			if (choice.experimental()) { memory.recordExploration(cast.bound() ? ExplorationEvent.CAST_BOUND : ExplorationEvent.CAST_UNBOUND); }
			final var advisor = memory.nativeAdvisor();
			if (shotCurrent && cast.bound() && advisor != null) { advisor.shot(ShotEvent.SUBMITTED); }
			if (choice.nativeAdvised() && cast.bound())
			{
				if (advisor != null) { advisor.submitted(); }
			}
			// An approach, rejected cast or queued intent can only learn if its own task was captured.
			if (!cast.bound()) { memory.discard(actor.getObjectId(), cast); }
		}
	}

	public static void submitted(String route, long profile, Player actor, Creature target, Choice choice)
	{
		if (choice.academyFollowup() != null) { choice.academyFollowup().consumed(actor); }
		if (choice.utility() != null) { choice.utility().owner().submitted(choice.utility()); }
		if (choice.matched() != null)
		{
			choice.matched().record(MatchedDecision.SUBMITTED, MatchedDecision.EXACT_SUBMITTED, MatchedDecision.COMPATIBLE_SUBMITTED);
		}
		final long now = System.nanoTime();
		if (!traceDue(now)) { return; }
		final var plan = choice.decision();
		final var sensor = choice.owner().nativeObservationHealthy() ? choice.owner().evidence() : null;
		final var receipt = sensor == null ? null : sensor.lastDamage();
		final String nativeDamage = receipt == null || receipt.skill() == null || receipt.actorObjectId() != actor.getObjectId()
			|| receipt.epoch() != choice.owner().epoch() || receipt.target().objectId() != target.getObjectId()
			|| receipt.target().instanceId() != target.getInstanceId() || receipt.target().spawnGeneration() != choice.spawnGeneration()
			|| now - receipt.observedNanos() < 0 || now - receipt.observedNanos() > 3_000_000_000L ? ""
			: " priorHitSkill=" + receipt.skill().skillId() + ":" + receipt.skill().skillLevel()
				+ " priorHitHp=" + receipt.hp() + " priorHitSequence=" + receipt.sequence();
		LOGGER.info(() -> "Tactical023 native submission route=" + route + " profile=" + profile + " actor=" + actor.getObjectId()
			+ " epoch=" + choice.owner().epoch() + " target=" + target.getObjectId() + " spawn=" + choice.spawnGeneration()
			+ " action=" + (choice.attack() ? "ATTACK" : choice.resting() ? "REST"
				: choice.walk() != null ? (choice.walk().retreat() ? "RETREAT:" : "MOVE:") + choice.walk().destination()
				: choice.potion() != null ? "ITEM:" + choice.potion().itemId()
				+ ":" + choice.potion().objectId() + ":" + choice.potion().effectSkill().getId() + ":" + choice.potion().effectSkill().getLevel()
				: choice.skill().getId() + ":" + choice.skill().getLevel())
			+ " threats=" + plan.threat().attackers() + " expansions=" + plan.expansions() + " limited=" + plan.budgetLimited()
			+ " nanos=" + choice.elapsedNanos() + " exp=" + actor.getExp() + " sp=" + actor.getSp() + nativeDamage);
	}

	static void unattestedPotionDebit(Player actor, TacticalPotion potion)
	{
		if (!traceDue(System.nanoTime())) { return; }
		LOGGER.info(() -> "Tactical023 item debit without cast witness actor=" + actor.getObjectId()
			+ " item=" + potion.itemId() + " object=" + potion.objectId() + " consumed=1");
	}

	private static boolean traceDue(long now)
	{
		final long next = NEXT_TRACE.get();
		return now - next >= 0 && NEXT_TRACE.compareAndSet(next, now + 20_000_000_000L);
	}
}
