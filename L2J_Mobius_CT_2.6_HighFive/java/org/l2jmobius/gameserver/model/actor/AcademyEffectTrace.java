/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.model.actor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.BiPredicate;

import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.instance.Trap;
import org.l2jmobius.gameserver.model.actor.instance.Cubic;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.BuffInfo;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.combat.AcademyImpactNumericForecast072;

/** Bounded observation of one real Academy cast and its own continuous effect instances. */
public final class AcademyEffectTrace implements AutoCloseable
{
	public static final int LIMIT = 1024;
	private static final boolean ENABLED = Boolean.getBoolean("phantom.academy.standalone");
	public static boolean privateOwner(Player player)
	{
		return ENABLED && player != null && player.isNativeWorkManaged() && player.hasHeadlessOutboundSession()
			&& player.getNativeWorkOwner() != null && org.l2jmobius.commons.database.DatabaseFactory.isDisabledForProcess();
	}
	private static final ThreadLocal<AcademyEffectTrace> CAST = new ThreadLocal<>();
	private static final ThreadLocal<Frame> FRAME = new ThreadLocal<>();
	private static final ThreadLocal<Redirect> REDIRECT = new ThreadLocal<>();
	private static final ThreadLocal<AbsorbWrite> ABSORB = new ThreadLocal<>();
	private static final ThreadLocal<EffectPoint> EFFECT_POINT = new ThreadLocal<>();
	private static final ThreadLocal<Cubic> CUBIC = new ThreadLocal<>();
	private static final ThreadLocal<CubicWrite> CUBIC_WRITE = new ThreadLocal<>();
	private static final ThreadLocal<CubicCure> CUBIC_CURE = new ThreadLocal<>();
	private static final ThreadLocal<BuffInfo> EXPIRING = new ThreadLocal<>();
	private static final ThreadLocal<AcademyEffectTrace> POLE_SWING = new ThreadLocal<>();
	private static final ThreadLocal<PoleHit> POLE_HIT = new ThreadLocal<>();
	private static final ThreadLocal<EquipmentChild> EQUIPMENT = new ThreadLocal<>();
	private static final ThreadLocal<ChannelChild> CHANNEL = new ThreadLocal<>();
	private static final ThreadLocal<AcademyEffectTrace> ZONE_CAST = new ThreadLocal<>();
	private static volatile AcademyEffectTrace active;

	public record Atom(int ownerId, long ownerEpoch, int sourceId, int targetId, int instanceId, int skillId, int rank,
		int ordinal, String scope, String handler, String phase, String operation, double before, double after)
	{
		public Atom
		{
			if (ownerId <= 0 || ownerEpoch <= 0 || sourceId <= 0 || targetId <= 0 || instanceId <= 0 || skillId < 0 || rank < 0
				|| (skillId == 0) != (rank == 0) || ordinal < -1 || !scope.matches("[A-Z_]{1,32}")
				|| !handler.matches("[A-Za-z][A-Za-z0-9_]{0,79}") || !phase.matches("[A-Z_]{1,32}") || !operation.matches("[A-Z0-9_]{1,48}")
				|| !Double.isFinite(before) || !Double.isFinite(after)) { throw new IllegalArgumentException("ACADEMY_COMPONENT_ATOM"); }
		}
	}

	private record Binding(int ordinal, String scope, String handler, String child) { }
	private final Map<BuffInfo, Map<AbstractEffect, Binding>> continuous = new IdentityHashMap<>();
	private final Map<BuffInfo, Binding> intrinsicStatuses = new IdentityHashMap<>();
	private final Set<BuffInfo> pendingEnd = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Map<BuffInfo, EquipmentChild> pendingEquipmentEnd = new IdentityHashMap<>();
	private final Map<BuffInfo, Binding> pendingLinkedEnd = new IdentityHashMap<>();
	private final Map<Object, Binding> links = new IdentityHashMap<>();
	private final List<Atom> atoms = new ArrayList<>();
	private final Map<String, Double> buffStatForecasts = new java.util.TreeMap<>();
	private final Set<String> ambiguousBuffStats = new java.util.HashSet<>();
	private double primaryContinuousGate = Double.NaN;
	private AcademyImpactNumericForecast072.Forecast numericImpact;
	private boolean numericImpactSeen;
	private final Set<Creature> roster;
	private final PlayerNativeWork.Owner owner;
	private final Creature source;
	private final Skill skill;
	private final int instance;
	private final AcademyImpact impact;
	private final BiPredicate<Creature, Location> path;
	private volatile boolean closed, overflow, primaryCastFinished;
	private BeastFeed beastFeed;
	private volatile long castBoundAt;
	static final int INLINE_CAST_STAGE = -1;
	private static final int UNOBSERVED_CAST_STAGE = -2;
	private volatile int castLaunchDelayMillis = UNOBSERVED_CAST_STAGE;
	private volatile int castImpactDelayMillis = UNOBSERVED_CAST_STAGE;
	private volatile long equipmentEndDeadline;
	private volatile int trapSourceId;
	private int channelTickCutoff;
	private boolean poleUsed;
	private boolean basicRollRecorded;
	private boolean soulShotRecorded;
	private int pendingPole;
	private final Creature primary;
	private DeathResurrection deathResurrection;

	private record DeathResurrection(BuffInfo info, AbstractEffect effect, Binding binding, long corpseGeneration) { }

	public static synchronized AcademyEffectTrace open(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill,
		Set<Creature> roster, BiPredicate<Creature, Location> path)
	{
		return open(owner, source, target, skill, roster, path, false, null);
	}

	public static synchronized AcademyEffectTrace openOpponent(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill,
		Set<Creature> roster, BiPredicate<Creature, Location> path)
	{
		return openOpponent(owner, source, target, skill, roster, path, null);
	}

	public static synchronized AcademyEffectTrace openOpponent(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill,
		Set<Creature> roster, BiPredicate<Creature, Location> path, Player corpseAnchor)
	{
		if (owner == null || !roster.contains(owner.player())) { throw new IllegalStateException("ACADEMY_OPPONENT_OBSERVER"); }
		if (corpseAnchor != null && !roster.contains(corpseAnchor)) { throw new IllegalStateException("ACADEMY_OPPONENT_CORPSE_ANCHOR"); }
		return open(owner, source, target, skill, roster, path, true, corpseAnchor);
	}

	private static AcademyEffectTrace open(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill,
		Set<Creature> roster, BiPredicate<Creature, Location> path, boolean opponent, Player corpseAnchor)
	{
		if (!ENABLED || active != null || !roster.contains(source) || !roster.contains(target)
			|| roster.size() > 40 || roster.stream().anyMatch(c -> c.getInstanceId() != source.getInstanceId() ||
				World.getInstance().findObject(c.getObjectId()) != c)) { throw new IllegalStateException("ACADEMY_COMPONENT_SCOPE"); }
		final var trace = new AcademyEffectTrace(owner, source, target, skill, Set.copyOf(roster), java.util.Objects.requireNonNull(path), opponent, corpseAnchor);
		active = trace;
		return trace;
	}

	private AcademyEffectTrace(PlayerNativeWork.Owner owner, Creature source, Creature target, Skill skill, Set<Creature> roster,
		BiPredicate<Creature, Location> path, boolean opponent, Player corpseAnchor)
	{
		this.owner = owner; this.source = source; this.skill = skill; this.roster = roster;
		primary = target;
		this.path = path;
		instance = source.getInstanceId();
		impact = opponent ? AcademyImpact.openOpponent(owner, source, target, skill, corpseAnchor) : AcademyImpact.open(owner, source, target, skill);
	}

	static void cast(AcademyImpact impact, Runnable action)
	{
		final var trace = active;
		if (trace == null || trace.impact != impact) { action.run(); return; }
		final var previous = CAST.get();
		CAST.set(trace);
		try
		{
			if (trace.castBoundAt != 0)
			{
				trace.intrinsic("CLOCK", "CAST_TO_IMPACT_MS", 0, (System.nanoTime() - trace.castBoundAt) / 1_000_000d);
			}
			action.run();
		}
		finally
		{
			if (previous == null)
			{
				CAST.remove();
				trace.primaryCastFinished = true;
			}
			else { CAST.set(previous); }
		}
	}

	public void reacquirePassive(Player actor, Skill rank)
	{
		if (active != this || closed || actor != source || actor != primary || !owner.isCurrent() || owner.sealed()
			|| skill != rank || !rank.isPassive() || actor.getKnownSkill(rank.getId()) != null)
		{ throw new IllegalStateException("ACADEMY_PASSIVE_ACQUISITION"); }
		cast(impact, () -> actor.addSkill(rank, false));
	}

	static void inventoryRecovery(Player actor, Skill rank, AbstractEffect effect, int itemId, long before, long after)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.closed || trace.skill != rank || trace.source != actor || trace.primary != actor
			|| trace.owner != actor.getNativeWorkOwner() || !privateOwner(actor) || !trace.owner.isCurrent()
			|| trace.owner.sealed() || PlayerNativeWork.current(trace.owner) == null)
		{
			effect.onStart(actor, actor, rank);
			return;
		}
		trace.add(new Atom(actor.getObjectId(), trace.owner.epoch(), actor.getObjectId(), actor.getObjectId(), trace.instance,
			rank.getId(), rank.getLevel(), -1, "INTRINSIC", "ItemUse", "DEBIT", "ITEM_" + itemId + "_COST", before, after));
		cast(trace.impact, () ->
		{
			try (var frame = enter(new BuffInfo(actor, actor, rank), effect, EffectScope.PASSIVE, "TRIGGER"))
			{
				effect.onStart(actor, actor, rank);
			}
		});
	}

	static void legendOrcFocus(Npc source, Skill rank, java.util.List<Player> recipients, Runnable apply)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.closed || trace.skill != rank || trace.source != source || !recipients.contains(trace.primary)
			|| !trace.owner.isCurrent() || trace.owner.sealed() || PlayerNativeWork.current(trace.owner) == null
			|| !LegendOrcFocus.supplies(source, rank) || recipients.stream().anyMatch(actor -> !trace.admitted(actor)
				|| actor.getInstanceId() != trace.instance))
		{
			apply.run();
			return;
		}
		cast(trace.impact, apply);
	}

	public static void zonePulse(org.l2jmobius.gameserver.model.zone.type.EffectZone zone, Player observer, Creature recipient, Skill rank, boolean traceAdmission)
	{
		if (!zone.academyRecipient(recipient, rank) || PlayerNativeWork.current(observer.getNativeWorkOwner()) == null) { return; }
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.closed || trace.skill != rank || trace.source != recipient || trace.primary != recipient
			|| trace.owner != observer.getNativeWorkOwner() || !trace.admitted(recipient))
		{
			rank.applyEffects(recipient, recipient);
			return;
		}
		if (!traceAdmission)
		{
			cast(trace.impact, () -> rank.applyEffects(recipient, recipient));
			return;
		}
		final var previous = ZONE_CAST.get();
		ZONE_CAST.set(trace);
		try { cast(trace.impact, () -> rank.applyEffects(recipient, recipient)); }
		finally
		{
			if (previous == null) { ZONE_CAST.remove(); }
			else { ZONE_CAST.set(previous); }
		}
	}

	public static void zoneTrial(org.l2jmobius.gameserver.model.zone.type.EffectZone zone, Player observer, Creature recipient, Skill rank, boolean passed)
	{
		zoneObservation(zone, observer, recipient, rank, "TRIAL", "ZONE_PULSE", passed);
	}

	public static void zoneConditionRefused(org.l2jmobius.gameserver.model.zone.type.EffectZone zone, Player observer, Creature recipient, Skill rank)
	{
		zoneObservation(zone, observer, recipient, rank, "ADMISSION", "ZONE_CONDITION", true);
	}

	private static void zoneObservation(org.l2jmobius.gameserver.model.zone.type.EffectZone zone, Player observer, Creature recipient, Skill rank,
		String phase, String operation, boolean observed)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.closed || trace.skill != rank || trace.source != recipient || trace.primary != recipient
			|| trace.owner != observer.getNativeWorkOwner() || PlayerNativeWork.current(trace.owner) == null
			|| !trace.admitted(recipient) || !zone.academyRecipient(recipient, rank)) { return; }
		trace.add(new Atom(observer.getObjectId(), trace.owner.epoch(), recipient.getObjectId(), recipient.getObjectId(),
			trace.instance, rank.getId(), rank.getLevel(), -1, "INTRINSIC", "EffectZone", phase, operation, 0, observed ? 1 : 0));
	}

	public void rebindOpponentPassive(org.l2jmobius.gameserver.model.actor.instance.Monster npc, Skill rank)
	{
		if (active != this || closed || npc != source || primary != owner.player() || !owner.isCurrent() || owner.sealed()
			|| PlayerNativeWork.current(owner) == null || !privateOwner(owner.player()) || !admitted(npc)
			|| skill != rank || !rank.isPassive() || npc.getKnownSkill(rank.getId()) != rank
			|| npc.getTemplate().getSkills().get(rank.getId()) != rank
			|| npc.getEffectList().getPassives().stream().noneMatch(info -> info.getSkill() == rank && info.isInUse()))
		{ throw new IllegalStateException("ACADEMY_OPPONENT_PASSIVE_SCOPE"); }
		cast(impact, () -> npc.addSkill(rank));
	}

	/** Observe the synchronous application used by the stock spoil-and-kill script. */
	public int observeDragonValleyMorale(Attackable corpse)
	{
		if (active != this || closed || source != primary || owner.player() != source || owner.sealed() || !owner.isCurrent()
			|| !privateOwner(owner.player()) || PlayerNativeWork.current(owner) == null || !admitted(corpse)
			|| !corpse.isDead() || corpse.getSpoilerObjectId() != source.getObjectId()
			|| !DragonValleyMorale.eligible(corpse.getId()) || !DragonValleyMorale.supplies(skill))
		{ throw new IllegalStateException("ACADEMY_MORALE_SCOPE"); }
		final int[] awarded = { 0 };
		cast(impact, () -> awarded[0] = DragonValleyMorale.afterKill(owner.player(), corpse));
		return awarded[0];
	}

	private boolean current(BuffInfo info)
	{
		return !closed && owner.isCurrent() && !owner.sealed() && owner.player().getNativeWorkOwner() == owner
			&& admitted(info.getEffector()) && admitted(info.getEffected())
			&& info.getEffector().getInstanceId() == instance && info.getEffected().getInstanceId() == instance;
	}

	private synchronized boolean admitted(Creature creature)
	{
		return roster.contains(creature) || creature instanceof Trap trap && links.containsKey(trap) && trap.getOwner() != null
			&& roster.contains(trap.getOwner()) && trap.getOwner().getTrap() == trap;
	}

	private boolean owns(BuffInfo info)
	{
		return current(info) && skill == info.getSkill() && (info.getEffector() == source || info.getEffected() == source);
	}

	private Binding binding(BuffInfo info, EffectScope scope, AbstractEffect effect)
	{
		final int ordinal = org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics.ordinalOf(info.getSkill(), scope, effect);
		if (ordinal < 0) { throw new IllegalStateException("ACADEMY_UNKNOWN_NATIVE_COMPONENT"); }
		if (scope == EffectScope.END && EXPIRING.get() == info && tracksEnd(info))
		{
			final EquipmentChild equipmentEnd;
			final Binding linkedEnd;
			synchronized (this)
			{
				equipmentEnd = pendingEquipmentEnd.get(info);
				linkedEnd = pendingLinkedEnd.get(info);
			}
			if (linkedEnd != null)
			{
				return new Binding(linkedEnd.ordinal, linkedEnd.scope, linkedEnd.handler,
					"_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_" + ordinal);
			}
			return equipmentEnd == null ? new Binding(ordinal, scope.name(), effect.getClass().getSimpleName(), "")
				: new Binding(-1, "EQUIPMENT", equipmentEnd.handler, "_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_" + ordinal);
		}
		final Frame parent = FRAME.get();
		final EquipmentChild equipment = EQUIPMENT.get();
		if (equipment != null && equipment.trace == this && equipment.skill == info.getSkill() && source == info.getEffector())
		{
			return new Binding(-1, "EQUIPMENT", equipment.handler, "_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_" + ordinal);
		}
		final var channel = CHANNEL.get();
		if (channel != null && channel.trace == this && channel.skill == info.getSkill() && source == info.getEffector()
			&& channel.target == info.getEffected())
		{
			return skill == info.getSkill() ? new Binding(ordinal, scope.name(), effect.getClass().getSimpleName(), "")
				: new Binding(-1, "INTRINSIC", "ChannelSkill", "_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_" + ordinal);
		}
		final Binding linked;
		synchronized (this)
		{
			final Cubic cubic = CUBIC.get();
			if (info.getEffector() instanceof Trap trap && trap.isTriggered() && trap.getSkill() == info.getSkill()) { linked = links.get(trap); }
			else if (cubic != null && cubic.getOwner() == info.getEffector() && cubic.getSkills().contains(info.getSkill())) { linked = links.get(cubic); }
			else { linked = null; }
		}
		if (linked != null)
		{
			return new Binding(linked.ordinal, linked.scope, linked.handler, "_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_" + ordinal);
		}
		if (parent != null && parent.trace == this && parent.ownsChild(info))
		{
			return new Binding(parent.binding.ordinal, parent.binding.scope, parent.binding.handler,
				"_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_" + ordinal);
		}
		return owns(info) && CAST.get() == this ? new Binding(ordinal, scope.name(), effect.getClass().getSimpleName(), "") : null;
	}

	public static void bind(BuffInfo info, AbstractEffect effect, EffectScope scope)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || !trace.current(info)) { return; }
		final var binding = trace.binding(info, scope, effect);
		if (binding == null) { return; }
		synchronized (trace)
		{
			if (trace.continuous.size() >= LIMIT && !trace.continuous.containsKey(info)) { trace.overflow = true; return; }
			trace.continuous.computeIfAbsent(info, ignored -> new IdentityHashMap<>()).put(effect, binding);
		}
	}

	/** Nested foreign handlers mask the enclosing frame. Periodic work must carry the original BuffInfo identity. */
	public static Frame enter(BuffInfo info, AbstractEffect effect, EffectScope scope, String phase)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null) { return null; }
		Binding binding = null;
		if (trace.current(info))
		{
			if (scope != null) { binding = trace.binding(info, scope, effect); }
			else if (scope == null)
			{
				synchronized (trace)
				{
					final var bindings = trace.continuous.get(info);
					if (bindings != null) { binding = bindings.get(effect); }
				}
			}
		}
		final var previous = FRAME.get();
		if (binding == null && previous == null) { return null; }
		final var frame = new Frame(trace, info, effect, binding, phase, previous);
		FRAME.set(frame);
		if (binding != null && phase.equals("INSTANT") && Boolean.getBoolean("phantom.academy.impactNumericForecast"))
		{ trace.captureNumericImpact(info, binding); }
		return frame;
	}

	private synchronized void captureNumericImpact(BuffInfo info, Binding binding)
	{
		if (binding.ordinal != 0 || !binding.scope.equals("GENERAL") || !binding.child.isEmpty()
			|| info.getSkill() != skill || info.getEffector() != source || info.getEffected() != primary
			|| !privateOwner(owner.player()) || source != owner.player() || !AcademyImpact.executing(impact)) { return; }
		if (numericImpactSeen) { numericImpact = null; }
		else
		{
			numericImpactSeen = true;
			numericImpact = AcademyImpactNumericForecast072.capture(source, primary, skill, binding.handler);
		}
	}

	/** Native receipt provenance is carried by the ordinary observation. This adds only the model comparison inputs. */
	public synchronized Map<String, Double> numericImpactMetrics(AcademyImpact.Settlement settlement)
	{
		return numericImpact == null || settlement == null ? Map.of() : numericImpact.metrics(settlement.submitted());
	}

	public static final class Frame implements AutoCloseable
	{
		private final AcademyEffectTrace trace;
		private final BuffInfo info;
		private final AbstractEffect effect;
		private final Binding binding;
		private final String phase;
		private final Frame previous;
		private BuffInfo lastRemoval;
		private int removedCount;
		private int stolenCount;
		private Creature procRecipient;
		private int procRoll;

		private Frame(AcademyEffectTrace trace, BuffInfo info, AbstractEffect effect, Binding binding, String phase, Frame previous)
		{
			this.trace = trace; this.info = info; this.effect = effect; this.binding = binding; this.phase = phase; this.previous = previous;
		}

		public void completed()
		{
			if (binding != null && (phase.equals("ATTACH") || phase.equals("EXIT")))
			{
				write(info.getEffected(), "STATUS", phase.equals("EXIT") ? 1 : 0, phase.equals("EXIT") ? 0 : 1);
				if (phase.equals("ATTACH") && info.getAbnormalTime() > 0) { write(info.getEffected(), "DURATION_SECONDS", 0, info.getAbnormalTime()); }
				if (phase.equals("EXIT") && info.isRemoved()) { write(info.getEffected(), "STATUS_DISPELLED", 1, 0); }
			}
		}

		public void instantRoll(boolean resisted)
		{
			if (binding == null || !binding.child.isEmpty() || trace.skill != info.getSkill() || trace.source != info.getEffector()
				|| !trace.current(info) || !AcademyImpact.executing(trace.impact) && ZONE_CAST.get() != trace) { return; }
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trace.source.getObjectId(), info.getEffected().getObjectId(),
				trace.instance, trace.skill.getId(), trace.skill.getLevel(), binding.ordinal, binding.scope, binding.handler, "TRIAL", "INSTANT_RESIST", 0, resisted ? 1 : 0));
			if (!resisted && effect.getStatusSelection() != null)
			{
				trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trace.source.getObjectId(), info.getEffected().getObjectId(),
					trace.instance, trace.skill.getId(), trace.skill.getLevel(), binding.ordinal, binding.scope, binding.handler, phase, "STATUS_REMOVAL_COUNT", 0, removedCount));
				if (effect.getEffectType() == org.l2jmobius.gameserver.model.effects.EffectType.STEAL_ABNORMAL)
				{
					trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trace.source.getObjectId(), info.getEffector().getObjectId(),
						trace.instance, trace.skill.getId(), trace.skill.getLevel(), binding.ordinal, binding.scope, binding.handler, phase, "STATUS_TRANSFER_COUNT", 0, stolenCount));
				}
			}
		}

		@Override public void close()
		{
			if (procRecipient != null && trace.current(info))
			{
				trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trace.source.getObjectId(),
					procRecipient.getObjectId(), trace.instance, trace.skill.getId(), trace.skill.getLevel(),
					binding.ordinal, binding.scope, binding.handler, "TRIAL", "PROC_ROLL" + binding.child, 0, procRoll));
			}
			if (previous == null) { FRAME.remove(); } else { FRAME.set(previous); }
		}

		private boolean ownsChild(BuffInfo child)
		{
			return binding != null && (binding.child.isEmpty() || extendsReceivedChain(child)
				|| naturallyLinkedEnd(child)
				|| binding.scope.equals("EQUIPMENT") && EXPIRING.get() == info && effect.getName().equals("CallSkill"))
				&& (info.getEffected() == child.getEffector() || info.getEffector() == child.getEffector())
				&& effect.getReferencedSkills().stream().anyMatch(holder ->
					holder.getSkillId() == child.getSkill().getId() && holder.getSkillLevel() == child.getSkill().getLevel());
		}

		private boolean naturallyLinkedEnd(BuffInfo child)
		{
			return binding != null && binding.scope.equals(EffectScope.END.name()) && EXPIRING.get() == info
				&& effect.getName().equals("CallSkill") && effect.requiresNaturalEnd()
				&& child.getEffector() == info.getEffector() && child.getEffected() == info.getEffected()
				&& child.getSkill().getAbnormalType() == info.getSkill().getAbnormalType();
		}

		private boolean extendsReceivedChain(BuffInfo child)
		{
			final var trigger = effect.getDamageReceivedTrigger();
			return binding.handler.equals("TriggerSkillByDamageReceived") && trigger != null
				&& trigger.targetType() == org.l2jmobius.gameserver.model.skill.targets.TargetType.SELF
				&& info.getEffected() == child.getEffected() && info.getSkill().getAbnormalType() == child.getSkill().getAbnormalType()
				&& info.getSkill().getAbnormalLevel() < child.getSkill().getAbnormalLevel();
		}
	}

	public static void refusal(BuffInfo info, AbstractEffect effect, EffectScope scope, String reason)
	{
		if (!ENABLED || active == null) { return; }
		try (var frame = enter(info, effect, scope, "ADMISSION"))
		{
			if (frame != null)
			{
				write(info.getEffected(), reason, 0, 1);
				if (reason.equals("EFFECT_RESIST")) { frame.instantRoll(true); }
			}
		}
	}

	public static void continuousResisted(BuffInfo info, EffectScope scope)
	{
		if (!ENABLED || active == null || scope == null || !info.getSkill().hasEffects(scope)) { return; }
		for (AbstractEffect effect : info.getSkill().getEffects(scope))
		{ if (!effect.isInstant()) { refusal(info, effect, scope, "CONTINUOUS_RESIST"); } }
	}

	/** Observe the resolved stock admission roll itself, before separate per-handler canStart and attachment rules. */
	/** Records one primary decision before handlers can change the state used by the gate. */
	public static void continuousGate(Creature source, Creature target, Skill skill, int resistance)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.source != source || trace.primary != target || trace.skill != skill
			|| !AcademyImpact.executing(trace.impact)) { return; }
		synchronized (trace)
		{
			trace.primaryContinuousGate = Double.isNaN(trace.primaryContinuousGate) ? resistance : -1;
		}
	}

	public synchronized void copyContinuousGate(Map<String, Double> metrics)
	{
		if (!closed && !overflow && primaryContinuousGate >= 0 && metrics.size() < 64)
		{
			metrics.put("primitiveFixedContinuousGate", primaryContinuousGate);
		}
	}

	public static void continuousRoll(BuffInfo info, EffectScope domain, boolean resisted)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.skill != info.getSkill() || trace.source != info.getEffector()
			|| !trace.current(info) || !AcademyImpact.executing(trace.impact) && ZONE_CAST.get() != trace) { return; }
		if (domain == EffectScope.SELF) { trace.continuousRollForScope(info, EffectScope.SELF, resisted); return; }
		trace.continuousRollForScope(info, EffectScope.GENERAL, resisted);
		trace.continuousRollForScope(info, domain, resisted);
		trace.continuousRollForScope(info, EffectScope.CHANNELING, resisted);
		if (org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics.nativeAbnormalState(info.getSkill()))
		{
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trace.source.getObjectId(),
				info.getEffected().getObjectId(), trace.instance, trace.skill.getId(), trace.skill.getLevel(),
				-1, "INTRINSIC", "AbnormalState", "TRIAL", "RESIST", 0, resisted ? 1 : 0));
		}
	}

	private void continuousRollForScope(BuffInfo info, EffectScope scope, boolean resisted)
	{
		if (scope == null || !skill.hasEffects(scope)) { return; }
		for (var effect : info.getSkill().getEffects(scope))
		{
			if (effect.isInstant()) { continue; }
			final var binding = binding(info, scope, effect);
			if (binding == null || !binding.child.isEmpty()) { continue; }
			add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), info.getEffected().getObjectId(),
				instance, skill.getId(), skill.getLevel(), binding.ordinal, binding.scope, binding.handler, "TRIAL", "RESIST", 0, resisted ? 1 : 0));
		}
	}

	public static void transition(BuffInfo info, String operation)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || !trace.current(info)) { return; }
		if (org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics.nativeAbnormalState(info.getSkill()))
		{ trace.intrinsicStatus(info, operation); }
		for (var effect : info.getEffects())
		{
			try (var frame = enter(info, effect, null, "STATUS"))
			{ if (frame != null) { write(info.getEffected(), operation, 0, 1); } }
		}
	}

	/** Observe the exact instance after native admission, before any of its end callbacks can be credited. */
	public static void installed(BuffInfo info)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || !trace.current(info) || !info.isInUse() || info.getTime() <= 0) { return; }
		if (CAST.get() == trace && trace.skill == info.getSkill() && trace.source == info.getEffector()
			&& info.getMirrorSource() == null && info.getSkill().hasEffects(EffectScope.END))
		{ trace.trackEnd(info); }
		final var equipment = EQUIPMENT.get();
		if (equipment != null && equipment.trace == trace && equipment.skill == info.getSkill()
			&& trace.source == info.getEffector() && info.getMirrorSource() == null && info.getSkill().hasEffects(EffectScope.END)
			&& System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(info.getTime() + 1L) < trace.equipmentEndDeadline)
		{
			synchronized (trace)
			{
				trace.trackEnd(info);
				if (trace.tracksEnd(info)) { trace.pendingEquipmentEnd.put(info, equipment); }
			}
		}
		final Frame parent = FRAME.get();
		if (parent != null && parent.trace == trace && parent.naturallyLinkedEnd(info) && parent.ownsChild(info)
			&& info.getMirrorSource() == null && info.getSkill().hasEffects(EffectScope.END))
		{
			synchronized (trace)
			{
				trace.trackEnd(info);
				if (trace.tracksEnd(info)) { trace.pendingLinkedEnd.put(info, parent.binding); }
			}
		}
		if (org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics.nativeAbnormalState(info.getSkill())
			&& info.getEffected().getEffectList().getBuffInfoByAbnormalType(info.getSkill().getAbnormalType()) == info)
		{ trace.intrinsicStatus(info, "STATUS_INSTALLED"); }
	}

	private synchronized void trackEnd(BuffInfo info)
	{
		if (closed) { return; }
		if (pendingEnd.size() >= LIMIT && !pendingEnd.contains(info)) { overflow = true; return; }
		pendingEnd.add(info);
	}

	private synchronized boolean tracksEnd(BuffInfo info) { return pendingEnd.contains(info); }
	private synchronized void retireEnd(BuffInfo info)
	{
		pendingEnd.remove(info);
		pendingEquipmentEnd.remove(info);
		pendingLinkedEnd.remove(info);
	}
	public synchronized boolean endPending() { return !pendingEnd.isEmpty(); }
	public synchronized boolean equipmentEndPending() { return !pendingEquipmentEnd.isEmpty(); }
	public void observeEquipmentEndsUntil(long deadline) { equipmentEndDeadline = deadline; }
	public boolean primaryCastFinished() { return primaryCastFinished; }

	public record BeastFeed(Npc replacement, Item returnedSpice) { }

	public synchronized BeastFeed beastFeed() { return beastFeed; }

	/** Lease the native skill-see callback to the exact paid cast that is measuring its response. */
	public static void beastFeeding(Player actor, Npc beast, Skill rank, java.util.function.Supplier<BeastFeed> feed)
	{
		if (!privateOwner(actor)) { feed.get(); return; }
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.source != actor || trace.primary != beast || trace.skill != rank
			|| trace.owner != actor.getNativeWorkOwner() || !BeastFarmSpice.accepts(beast, rank)) { return; }
		synchronized (trace)
		{
			if (trace.closed || trace.beastFeed != null || !trace.owner.isCurrent() || trace.owner.sealed()
				|| PlayerNativeWork.current(trace.owner) == null || !trace.admitted(beast)) { return; }
			final int stage = BeastFarmSpice.stage(beast.getId());
			final boolean owned = stage != 1 && stage != 2 || BeastFarmSpice.fedBy(beast, actor);
			final BeastFeed response = feed.get();
			trace.beastFeed = response == null ? new BeastFeed(null, null) : response;
			final Npc replacement = trace.beastFeed.replacement();
			if (stage == 3)
			{
				final Item returned = trace.beastFeed.returnedSpice();
				if (returned != null && returned.isSpawned() && returned.getInstanceId() == trace.instance
					&& returned.getId() == rank.getItemConsumeId() && returned.getCount() == 1)
				{
					trace.add(new Atom(actor.getObjectId(), trace.owner.epoch(), actor.getObjectId(), beast.getObjectId(), trace.instance,
						rank.getId(), rank.getLevel(), -1, "INTRINSIC", "BeastFarm", "GROUND", "BEAST_SPICE_RETURN", 0, 1));
				}
				return;
			}
			if (!owned)
			{
				trace.add(new Atom(actor.getObjectId(), trace.owner.epoch(), actor.getObjectId(), beast.getObjectId(), trace.instance,
					rank.getId(), rank.getLevel(), -1, "INTRINSIC", "BeastFarm", "ADMISSION", "BEAST_OWNER_REFUSAL", 0, replacement == null ? 1 : 0));
				return;
			}
			final boolean tamed = replacement instanceof org.l2jmobius.gameserver.model.actor.instance.TamedBeast;
			trace.beastFeedRoll(actor, beast, "BEAST_GROWTH", replacement != null && !tamed);
			trace.beastFeedRoll(actor, beast, "BEAST_TAMED", tamed);
		}
	}

	private void beastFeedRoll(Player actor, Npc beast, String operation, boolean success)
	{
		add(new Atom(actor.getObjectId(), owner.epoch(), actor.getObjectId(), beast.getObjectId(), instance, skill.getId(),
			skill.getLevel(), -1, "INTRINSIC", "BeastFarm", "TRIAL", operation, 0, success ? 1 : 0));
	}
	public int trapSourceId() { return trapSourceId; }

	private synchronized void intrinsicStatus(BuffInfo info, String operation)
	{
		Binding binding = intrinsicStatuses.get(info);
		if (binding == null)
		{
			final var frame = FRAME.get();
			final var channel = CHANNEL.get();
			final var equipment = EQUIPMENT.get();
			if (equipment != null && equipment.trace == this && equipment.skill == info.getSkill() && source == info.getEffector())
			{
				binding = new Binding(-1, "EQUIPMENT", equipment.handler,
					"_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_INTRINSIC");
			}
			else if (channel != null && channel.trace == this && channel.skill == info.getSkill() && source == info.getEffector()
				&& channel.target == info.getEffected() && skill != info.getSkill())
			{
				binding = new Binding(-1, "INTRINSIC", "ChannelSkill", "_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_INTRINSIC");
			}
			else if (frame != null && frame.trace == this && frame.ownsChild(info))
			{
				binding = new Binding(frame.binding.ordinal, frame.binding.scope, frame.binding.handler,
					"_CHILD_" + info.getSkill().getId() + "_" + info.getSkill().getLevel() + "_INTRINSIC");
			}
			else if (owns(info) && CAST.get() == this)
			{ binding = new Binding(-1, "INTRINSIC", "AbnormalState", ""); }
			else { return; }
		}
		final boolean installed = operation.equals("STATUS_INSTALLED");
		final boolean expired = operation.equals("STATUS_EXPIRED");
		if (installed)
		{
			if (intrinsicStatuses.size() >= LIMIT && !intrinsicStatuses.containsKey(info)) { overflow = true; return; }
			intrinsicStatuses.put(info, binding);
		}
		if (expired) { intrinsicStatuses.remove(info); }
		add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), info.getEffected().getObjectId(), instance,
			skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel(), binding.ordinal, binding.scope, binding.handler,
			"STATUS", operation + binding.child, expired ? 1 : 0, expired ? 0 : 1));
		if (installed)
		{
			add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), info.getEffected().getObjectId(), instance,
				skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel(), binding.ordinal, binding.scope, binding.handler,
				"STATUS", "DURATION_SECONDS" + binding.child, 0, info.getTime()));
		}
	}

	public static boolean watchesStats(BuffInfo info, AbstractEffect effect)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || effect.getFuncTemplates() == null || !trace.current(info)) { return false; }
		synchronized (trace) { final var bindings = trace.continuous.get(info); return bindings != null && bindings.containsKey(effect); }
	}

	public static void applyStats(BuffInfo info, AbstractEffect effect)
	{
		final var recipient = info.getEffected();
		final var functions = effect.getStatFuncs(info.getEffector(), recipient, info.getSkill());
		final var absent = new java.util.EnumMap<org.l2jmobius.gameserver.model.stats.Stat, Double>(org.l2jmobius.gameserver.model.stats.Stat.class);
		for (var function : functions) { absent.computeIfAbsent(function.getStat(), stat -> nativeStat(recipient, stat)); }
		final var projected = recipient instanceof Player player && info.getMirrorSource() == null && numericBuff(info.getSkill())
			? projectBuffFunctions(player, functions, absent.keySet()) : Map.<Stat, Double>of();
		recipient.addStatFuncs(functions);
		try (var frame = enter(info, effect, null, "STAT"))
		{
			if (frame == null) { return; }
			absent.forEach((stat, before) ->
			{
				final double after = nativeStat(recipient, stat);
				if (Double.isFinite(before) && Double.isFinite(after)) { write(recipient, stat.name(), before, after); }
				final Double expected = projected.get(stat);
				if (expected != null && Double.isFinite(before) && Double.isFinite(expected))
				{ frame.trace.rememberBuffStat(frame, recipient, stat, expected - before); }
			});
		}
	}

	/** One ordinary numeric Buff handler. Effect admission, eviction, uptime and subsequent callbacks stay native. */
	public static boolean numericBuff(Skill skill)
	{
		if (skill == null || !skill.isActive() || !skill.isContinuous() || skill.isSelfContinuous() || skill.isAbnormalInstant()
			|| skill.isDebuff() || skill.hasNegativeEffect() || skill.isToggle() || skill.isTriggeredSkill() || skill.isChanneling()
			|| skill.isSimultaneousCast() || skill.isGMSkill() || skill.isTransformation() || skill.getAbnormalType().isNone()
			|| skill.getStatFunctionTemplates() != null && !skill.getStatFunctionTemplates().isEmpty()
			|| !skill.hasEffects(EffectScope.GENERAL) || skill.getEffects(EffectScope.GENERAL).size() != 1) { return false; }
		for (var scope : EffectScope.values())
		{
			if (scope != EffectScope.GENERAL && skill.hasEffects(scope)) { return false; }
		}
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		return effect.getClass().getName().equals("handlers.skill.effects.Buff") && !effect.hasAttachCondition()
			&& effect.getTicks() == 0 && effect.getEffectFlags() == org.l2jmobius.gameserver.model.effects.EffectFlag.NONE.getMask()
			&& effect.getFuncTemplates() != null
			&& !effect.getFuncTemplates().isEmpty() && effect.getFuncTemplates().stream().allMatch(template ->
				template.getAttachCondition() == null && template.getApplyCondition() == null && Double.isFinite(template.getValue())
				&& switch (template.getFunctionName())
				{
					case "FuncAdd", "FuncSub", "FuncMul", "FuncSet" -> true;
					case "FuncDiv" -> template.getValue() != 0;
					default -> false;
				});
	}

	/** The calculator change if the original native handler adds its functions to this private actor state. */
	public static Map<Stat, Double> projectNumericBuff(Player effector, Player recipient, Skill skill)
	{
		if (!numericBuff(skill) || !privateOwner(effector) || !privateOwner(recipient) || effector.getInstanceId() != recipient.getInstanceId()
			|| effector.isAlikeDead() || recipient.isAlikeDead() || effector.getKnownSkill(skill.getId()) != skill
			|| recipient.getEffectList().inspectAbnormalSlot(skill)
				!= org.l2jmobius.gameserver.model.actor.holders.creature.EffectList.AbnormalSlot.FREE) { return Map.of(); }
		final var functions = skill.getEffects(EffectScope.GENERAL).getFirst().getStatFuncs(effector, recipient, skill);
		final Set<Stat> stats = java.util.EnumSet.noneOf(Stat.class);
		for (var function : functions) { stats.add(function.getStat()); }
		return projectBuffFunctions(recipient, functions, stats);
	}

	private static Map<Stat, Double> projectBuffFunctions(Player recipient,
		List<org.l2jmobius.gameserver.model.stats.functions.AbstractFunction> functions, Set<Stat> stats)
	{
		return recipient.getStat().readAcademyStatsWith(functions, () ->
		{
			final Map<Stat, Double> values = new java.util.EnumMap<>(Stat.class);
			for (Stat stat : stats)
			{
				final double value = nativeStat(recipient, stat);
				if (Double.isFinite(value)) { values.put(stat, value); }
			}
			return Map.copyOf(values);
		}).orElseGet(Map::of);
	}

	public static String buffStatMetric(int target, Stat stat) { return "stockBuff072_" + target + "_" + stat.ordinal(); }

	private synchronized void rememberBuffStat(Frame frame, Creature target, Stat stat, double delta)
	{
		if (closed || frame.previous != null || frame.info.getSkill() != skill || frame.info.getEffector() != source
			|| frame.binding.ordinal != 0 || !frame.binding.scope.equals("GENERAL") || !frame.binding.handler.equals("Buff")
			|| !frame.binding.child.isEmpty() || !Double.isFinite(delta)) { return; }
		final String key = buffStatMetric(target.getObjectId(), stat);
		if (buffStatForecasts.remove(key) != null)
		{
			ambiguousBuffStats.add(key);
		}
		else if (!ambiguousBuffStats.contains(key) && buffStatForecasts.size() + ambiguousBuffStats.size() < 32)
		{
			buffStatForecasts.put(key, delta);
		}
	}

	public synchronized void copyBuffStatForecasts(Map<String, Double> metrics)
	{
		if (metrics.size() + buffStatForecasts.size() <= 64) { metrics.putAll(buffStatForecasts); }
	}

	private static double nativeStat(Creature actor, org.l2jmobius.gameserver.model.stats.Stat stat)
	{
		return switch (stat)
		{
			case MAX_HP -> actor.getMaxHp(); case MAX_MP -> actor.getMaxMp(); case MAX_CP -> actor.getMaxCp();
			case POWER_ATTACK -> actor.getPAtk(null); case MAGIC_ATTACK -> actor.getMAtk(null, null);
			case PHYSICAL_SKILL_POWER, P_REUSE, MAGIC_REUSE_RATE, PVE_PHYSICAL_DMG, PVE_PHYS_SKILL_DMG, PVE_BOW_DMG,
				PVE_BOW_SKILL_DMG, PVE_MAGICAL_DMG -> actor.calcStat(stat, 1, null, null);
			case POWER_DEFENCE -> actor.getPDef(null); case MAGIC_DEFENCE -> actor.getMDef(null, null);
			case CANCEL_VULN -> actor.calcStat(stat, 0, actor, null);
			case MANA_CHARGE -> actor.calcStat(stat, 0, null, null);
			case HEAL_EFFECT, DEBUFF_VULN, DEFENCE_CRITICAL_RATE, PHYSICAL_MP_CONSUME_RATE, MAGICAL_MP_CONSUME_RATE, DANCE_MP_CONSUME_RATE
				-> actor.calcStat(stat, 1, null, null);
			case FIRE_RES -> actor.getDefenseElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.FIRE);
			case WATER_RES -> actor.getDefenseElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.WATER);
			case WIND_RES -> actor.getDefenseElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.WIND);
			case EARTH_RES -> actor.getDefenseElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.EARTH);
			case HOLY_RES -> actor.getDefenseElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.HOLY);
			case DARK_RES -> actor.getDefenseElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.DARK);
			case POWER_ATTACK_SPEED -> actor.getPAtkSpd(); case MAGIC_ATTACK_SPEED -> actor.getMAtkSpd();
			case HOLY_POWER -> actor.getAttackElementValue(org.l2jmobius.gameserver.model.item.holders.Elementals.HOLY);
			case MOVE_SPEED -> actor.getRunSpeed(); case ACCURACY_COMBAT -> actor.getAccuracy();
			case EVASION_RATE -> actor.getEvasionRate(null); case CRITICAL_RATE -> actor.getCriticalHit(null, null);
			case MCRITICAL_RATE -> actor.getMCriticalHit(null, null); case SHIELD_DEFENCE -> actor.getShldDef();
			case REGENERATE_HP_RATE -> org.l2jmobius.gameserver.model.stats.Formulas.calcHpRegen(actor);
			case REGENERATE_MP_RATE -> org.l2jmobius.gameserver.model.stats.Formulas.calcMpRegen(actor);
			case CRITICAL_DAMAGE, MAGIC_CRIT_DMG -> actor.calcStat(stat, 1, null, null);
			case P_SKILL_EVASION, M_SKILL_EVASION, VENGEANCE_SKILL_MAGIC_DAMAGE -> actor.calcStat(stat, 0, null, null);
			default -> Double.NaN;
		};
	}

	public static Expiry expiring(BuffInfo info)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || !trace.current(info)) { return null; }
		final var expiry = new Expiry(trace, info, EXPIRING.get());
		EXPIRING.set(info);
		return expiry;
	}

	public record Expiry(AcademyEffectTrace trace, BuffInfo info, BuffInfo previous) implements AutoCloseable
	{
		@Override public void close()
		{
			if (previous == null) { EXPIRING.remove(); } else { EXPIRING.set(previous); }
			trace.retireEnd(info);
		}
	}

	/** Capture the exact native listener installed by a specific reactive effect on a specific recipient. */
	public static <T> Consumer<T> listener(Object container, Object effect, Consumer<T> callback)
	{
		final Frame registered = ENABLED ? FRAME.get() : null;
		if (registered == null || registered.binding == null || registered.effect != effect || !registered.phase.equals("ATTACH")
			|| registered.info.getEffected() != container || registered.effect.getReferencedSkills().isEmpty()) { return callback; }
		return event ->
		{
			final var list = registered.info.getEffected().getEffectList();
			if (!registered.trace.current(registered.info) || !registered.info.isInUse()
				|| !(registered.info.getSkill().isPassive() ? list.getPassives().contains(registered.info)
					: list.getBuffInfoBySkillId(registered.info.getSkill().getId()) == registered.info))
			{ callback.accept(event); return; }
			try (var frame = new Frame(registered.trace, registered.info, registered.effect, registered.binding, "TRIGGER", FRAME.get()))
			{
				FRAME.set(frame);
				callback.accept(event);
			}
		};
	}

	public static void npcHitProcRoll(AbstractEffect effect, Creature attacker, Creature recipient, boolean passed)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame != null && frame.binding != null && frame.phase.equals("TRIGGER") && frame.effect == effect
			&& frame.info.getSkill().isPassive() && frame.info.getEffected() == attacker && frame.trace.source == attacker
			&& attacker instanceof org.l2jmobius.gameserver.model.actor.instance.Monster && frame.trace.primary == recipient
			&& privateOwner(recipient.asPlayer()) && frame.trace.current(frame.info))
		{ frame.procRecipient = recipient; frame.procRoll = passed ? 1 : 0; }
	}

	public static void receivedProcRoll(AbstractEffect effect, Creature attacker, Creature defender, boolean passed)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame != null && frame.binding != null && frame.phase.equals("TRIGGER") && frame.effect == effect
			&& frame.info.getEffected() == defender && frame.trace.current(frame.info)
			&& attacker.getInstanceId() == frame.trace.instance && frame.trace.admitted(attacker))
		{ frame.procRecipient = defender; frame.procRoll = passed ? 1 : 0; }
	}

	/** Called at a native write, on the writer's own thread, after the actual value is committed. */
	public static void removed(BuffInfo info)
	{
		final var cure = ENABLED ? CUBIC_CURE.get() : null;
		if (cure != null && cure.effect == info && !cure.trace.closed)
		{
			final var trace = cure.trace;
			final Player patient = cure.cubic.getOwner();
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), patient.getObjectId(), patient.getObjectId(),
				trace.instance, trace.skill.getId(), trace.skill.getLevel(), cure.binding.ordinal, cure.binding.scope, cure.binding.handler,
				"CUBIC", "REMOVED_CHILD_" + Cubic.SKILL_CUBIC_CURE + "_1_" + info.getSkill().getId() + "_" + info.getSkill().getLevel(), 1, 0));
		}
		if (ENABLED && EXPIRING.get() == info) { transition(info, "STATUS_EXPIRED"); }
		else if (ENABLED && info.getSkill().hasEffects(EffectScope.END))
		{
			final var trace = active;
			if (trace != null) { trace.retireEnd(info); }
		}
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame != null && frame.binding != null && frame.info != info && frame.lastRemoval != info && frame.info.getEffected() == info.getEffected()
			&& frame.phase.equals("INSTANT") && !info.getEffected().isDead()
			&& switch (frame.effect.getEffectType())
			{
				case DISPEL, DISPEL_BY_SLOT, STEAL_ABNORMAL -> true;
				default -> frame.effect.getClass().getSimpleName().equals("DispelAll");
			})
		{
			frame.lastRemoval = info;
			frame.removedCount++;
			write(info.getEffected(), "REMOVED_SKILL_" + info.getSkill().getId(), 1, 0);
			write(info.getEffected(), "REMOVED_EXACT_" + info.getSkill().getId() + "_" + info.getSkill().getLevel(), 1, 0);
		}
	}

	public static void stolen(BuffInfo removed, BuffInfo installed)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame == null || frame.binding == null || !frame.phase.equals("INSTANT")
			|| frame.effect.getEffectType() != org.l2jmobius.gameserver.model.effects.EffectType.STEAL_ABNORMAL
			|| frame.lastRemoval != removed || removed.getEffected() != frame.info.getEffected()
			|| installed.getEffected() != frame.info.getEffector() || installed.getEffector() != removed.getEffected()
			|| installed.getSkill() != removed.getSkill() || !installed.isInUse()
			|| installed.getEffected().getEffectList().getBuffInfoBySkillId(installed.getSkill().getId()) != installed)
		{ return; }
		frame.stolenCount++;
		final String rank = installed.getSkill().getId() + "_" + installed.getSkill().getLevel();
		write(installed.getEffected(), "STOLEN_SKILL_" + rank, 0, 1);
		write(installed.getEffected(), "STOLEN_SECONDS_" + rank, 0, installed.getTime());
	}

	static boolean privateReviveAnswer(Player patient, Player reviver, boolean pet)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		final Creature corpse = pet ? patient.getSummon() : patient;
		return frame != null && frame.binding != null && frame.phase.equals("INSTANT") && frame.trace.owns(frame.info)
			&& privateOwner(patient) && privateOwner(reviver) && corpse != null && corpse.isDead()
			&& (!pet || corpse.isPet() && corpse.asPet().getOwner() == patient)
			&& frame.info.getEffector() == reviver && frame.info.getEffected() == corpse
			&& (pet && patient == reviver || patient != reviver && reviver.getParty() != null && patient.getParty() == reviver.getParty())
			&& (frame.info.getSkill().hasEffectType(org.l2jmobius.gameserver.model.effects.EffectType.RESURRECTION)
				|| !pet && frame.info.getSkill().hasEffectType(org.l2jmobius.gameserver.model.effects.EffectType.RESURRECTION_SPECIAL));
	}

	static void deathResurrectionRequested(Player patient, Player reviver, boolean pet)
	{
		final var frame = ENABLED && !pet ? FRAME.get() : null;
		if (frame == null || frame.binding == null || !frame.phase.equals("EXIT")
			|| frame.effect.getEffectType() != EffectType.RESURRECTION_SPECIAL || !frame.trace.owns(frame.info)
			|| frame.info.getEffected() != patient || frame.info.getEffector() != reviver
			|| frame.trace.source != reviver || frame.trace.primary != patient || !patient.isDead()
			|| !privateOwner(patient) || !privateOwner(reviver) || PlayerNativeWork.current(frame.trace.owner) == null) { return; }
		frame.trace.deathResurrection = new DeathResurrection(frame.info, frame.effect, frame.binding, patient.nativeCorpseGeneration());
		write(patient, "REVIVE_PROPOSED", 0, 1);
	}

	/** Answer the stock dialog after doDie returns, while the same corpse and proposal are still current. */
	public boolean acceptDeathResurrection(Player patient, BuffInfo consumed)
	{
		final var proposal = deathResurrection;
		if (active != this || proposal == null || proposal.info() != consumed || primary != patient || !owns(consumed)
			|| !privateOwner(patient) || !patient.isReviveRequested() || patient.isRevivingPet() || patient.isResurrectionBlocked()
			|| proposal.corpseGeneration() <= 0 || proposal.corpseGeneration() != patient.nativeCorpseGeneration()
			|| PlayerNativeWork.current(owner) == null) { return false; }
		deathResurrection = null;
		try (var frame = new Frame(this, consumed, proposal.effect(), proposal.binding(), "REVIVE", FRAME.get()))
		{
			FRAME.set(frame);
			patient.reviveAnswer(1);
			return !patient.isDead();
		}
	}

	public static void write(Creature target, String operation, double before, double after)
	{
		if (ENABLED && absorbWritten(target, operation, before, after)) { return; }
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame != null) { write(frame, target, operation, before, after, frame.phase); }
	}

	/** Measure a stat modifier installed directly in the handler's onStart. */
	public static void applyNativeStat(Creature target, org.l2jmobius.gameserver.model.stats.Stat stat, Runnable apply)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame == null || frame.binding == null || frame.info.getEffected() != target)
		{
			apply.run();
			return;
		}
		final double before = nativeStat(target, stat);
		apply.run();
		final double after = nativeStat(target, stat);
		if (Double.isFinite(before) && Double.isFinite(after)) { write(frame, target, stat.name(), before, after, "STAT"); }
	}

	private static void write(Frame frame, Creature target, String operation, double before, double after, String phase)
	{
		if (frame.binding == null || frame.trace.closed || before == after
			|| target != frame.info.getEffected() && target != frame.info.getEffector()) { return; }
		final var trace = frame.trace;
		if (target.getInstanceId() != trace.instance) { return; }
		final var parent = frame.previous;
		final var source = operation.equals("TARGET_CLEARED") && parent != null && parent.phase.equals("TRIGGER")
			&& parent.info.getEffector() == trace.source && parent.ownsChild(frame.info) ? trace.source : frame.info.getEffector();
		trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), source.getObjectId(),
			target.getObjectId(), trace.instance, trace.skill == null ? 0 : trace.skill.getId(), trace.skill == null ? 0 : trace.skill.getLevel(), frame.binding.ordinal,
			frame.binding.scope, frame.binding.handler, phase, operation + frame.binding.child, before, after));
	}

	public static long reagentBefore(Player target, int itemId)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame == null || frame.binding == null || frame.info.getEffected() != target || !frame.phase.equals("INSTANT")) { return -1; }
		final var grant = org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics.reagentGrant(frame.info.getSkill());
		return grant != null && grant.id() == itemId ? target.getInventory().getInventoryItemCount(itemId, -1) : -1;
	}

	public static void reagentGranted(Player target, int itemId, long before)
	{
		if (before >= 0)
		{
			write(target, "REAGENT_" + itemId + "_GRANTED", before, target.getInventory().getInventoryItemCount(itemId, -1));
		}
	}

	public static void hate(org.l2jmobius.gameserver.model.actor.holders.npc.AggroInfo entry, long before, long after)
	{
		final var points = ENABLED ? EFFECT_POINT.get() : null;
		if (points != null && before != after && points.trace.source == entry.getAttacker() && points.mob.getAggroList().get(entry.getAttacker()) == entry)
		{
			final var trace = points.trace;
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trace.source.getObjectId(), points.mob.getObjectId(),
				trace.instance, trace.skill.getId(), trace.skill.getLevel(), -1, "INTRINSIC", "EffectPoint", points.seen ? "SKILL_SEEN" : "CAST_TARGET", "HATE", before, after));
			return;
		}
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame != null && frame.binding != null && frame.info.getEffected() instanceof Attackable mob
			&& mob.getAggroList().get(entry.getAttacker()) == entry && frame.trace.roster.contains(entry.getAttacker()))
		{ write(mob, "HATE", before, after); }
	}

	static EffectPoint effectPoint(AcademyImpact cast, Creature caster, Attackable mob, Skill skill, boolean seen)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.closed || trace.skill != skill || caster != trace.source || !trace.owner.isCurrent() || trace.owner.sealed()
			|| trace.owner.player().getNativeWorkOwner() != trace.owner || !trace.roster.contains(mob) || mob.getInstanceId() != trace.instance
			|| caster.getInstanceId() != trace.instance || (seen ? CAST.get() != trace || FRAME.get() != null : trace.impact != cast)
			|| EFFECT_POINT.get() != null) { return null; }
		final var points = new EffectPoint(trace, mob, seen);
		EFFECT_POINT.set(points);
		return points;
	}

	record EffectPoint(AcademyEffectTrace trace, Attackable mob, boolean seen) implements AutoCloseable
	{
		@Override public void close() { EFFECT_POINT.remove(); }
	}

	public static void link(Player recipient, Object created)
	{
		final Frame f = ENABLED ? FRAME.get() : null;
		if (f == null || f.binding == null || f.info.getEffected() != recipient || !f.trace.current(f.info) || !f.phase.equals("INSTANT")) { return; }
		if (!(created instanceof Trap t && t.getOwner() == recipient && recipient.getTrap() == t && t.getId() == f.effect.getLinkedDefinitionId())
			&& !(created instanceof Cubic c && c.getOwner() == recipient && recipient.getCubicById(c.getId()) == c && c.getId() == f.effect.getLinkedDefinitionId())) { return; }
		synchronized (f.trace)
		{
			f.trace.links.put(created, f.binding);
			if (created instanceof Trap trap) { f.trace.trapSourceId = trap.getObjectId(); }
		}
	}

	public static void trapTriggered(Trap trap, Creature recipient)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.closed || !trace.owner.isCurrent() || trace.owner.sealed() || !trace.admitted(trap)
			|| !trace.admitted(recipient) || recipient.getInstanceId() != trace.instance || trap.getInstanceId() != trace.instance
			|| trap.getOwner() != trace.source || !trap.isTriggered()) { return; }
		final Binding binding;
		synchronized (trace) { binding = trace.links.get(trap); }
		if (binding == null) { return; }
		trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), trap.getObjectId(), recipient.getObjectId(),
			trace.instance, trace.skill.getId(), trace.skill.getLevel(), binding.ordinal, binding.scope, binding.handler, "TRAP", "TRAP_TRIGGERED", 0, 1));
	}

	public static void trapDisarmed(Trap trap)
	{
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame == null || frame.binding == null || frame.trace.closed || frame.info.getEffected() != trap
			|| !frame.phase.equals("INSTANT") || !"TrapRemove".equals(frame.binding.handler)
			|| !frame.trace.roster.contains(trap) || trap.getOwner() != null || trap.isSpawned()
			|| World.getInstance().findObject(trap.getObjectId()) != null) { return; }
		final var trace = frame.trace;
		trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), frame.info.getEffector().getObjectId(), trap.getObjectId(),
			trace.instance, trace.skill.getId(), trace.skill.getLevel(), frame.binding.ordinal, frame.binding.scope, frame.binding.handler,
			"INSTANT", "TRAP_DISARMED", 1, 0));
	}

	public static void cubicAction(Cubic cubic, Runnable action)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null) { action.run(); return; }
		final boolean linked;
		synchronized (trace) { linked = trace.links.containsKey(cubic); }
		if (!linked || cubic.getOwner().getCubicById(cubic.getId()) != cubic) { action.run(); return; }
		final var previous = CUBIC.get();
		CUBIC.set(cubic);
		try { action.run(); }
		finally { if (previous == null) { CUBIC.remove(); } else { CUBIC.set(previous); } }
	}

	public synchronized List<Player> cubicOwners()
	{
		return links.keySet().stream().filter(Cubic.class::isInstance).map(Cubic.class::cast)
			.filter(cubic -> cubic.getOwner().getCubicById(cubic.getId()) == cubic).map(Cubic::getOwner).distinct()
			.sorted(java.util.Comparator.comparingInt(Player::getObjectId)).toList();
	}

	private synchronized Binding activeCubic(Cubic cubic)
	{
		final var participant = cubic.getOwner();
		if (closed || CUBIC.get() != cubic || !owner.isCurrent() || owner.sealed() || !admitted(participant)
			|| participant.getInstanceId() != instance || participant.getCubicById(cubic.getId()) != cubic) { return null; }
		return links.get(cubic);
	}

	public static boolean cubicRoll(Cubic cubic, boolean activated)
	{
		final var trace = ENABLED ? active : null;
		final var binding = trace == null ? null : trace.activeCubic(cubic);
		if (binding != null)
		{
			final int participant = cubic.getOwner().getObjectId();
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), participant, participant, trace.instance,
				trace.skill.getId(), trace.skill.getLevel(), binding.ordinal, binding.scope, binding.handler, "TRIAL",
				"CUBIC_ACTIVATION", 0, activated ? 1 : 0));
		}
		return activated;
	}

	public static CubicCure cubicCure(Cubic cubic, BuffInfo effect)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || CUBIC_CURE.get() != null || effect.getEffected() != cubic.getOwner()
			|| !effect.getSkill().isDebuff() || !effect.getSkill().canBeDispeled()) { return null; }
		final var binding = trace.activeCubic(cubic);
		if (binding == null) { return null; }
		final var cure = new CubicCure(trace, cubic, effect, binding);
		CUBIC_CURE.set(cure);
		return cure;
	}

	public static final class CubicCure implements AutoCloseable
	{
		private final AcademyEffectTrace trace;
		private final Cubic cubic;
		private final BuffInfo effect;
		private final Binding binding;

		private CubicCure(AcademyEffectTrace trace, Cubic cubic, BuffInfo effect, Binding binding)
		{ this.trace = trace; this.cubic = cubic; this.effect = effect; this.binding = binding; }

		@Override public void close() { CUBIC_CURE.remove(); }
	}

	/** Direct Cubic formulas bypass Skill.applyEffects. Attribute only a committed write from this exact call. */
	public static CubicWrite cubicWrite(Cubic cubic, Creature recipient, Skill child)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || CUBIC.get() != cubic || CUBIC_WRITE.get() != null || trace.closed || !trace.owner.isCurrent()
			|| trace.owner.sealed() || !trace.admitted(recipient) || recipient.getInstanceId() != trace.instance
			|| cubic.getOwner().getCubicById(cubic.getId()) != cubic || !cubic.getSkills().contains(child)) { return null; }
		final Binding parent;
		synchronized (trace) { parent = trace.links.get(cubic); }
		if (parent == null) { return null; }
		final var write = new CubicWrite(trace, cubic, recipient, child, parent);
		CUBIC_WRITE.set(write);
		return write;
	}

	public static final class CubicWrite implements AutoCloseable
	{
		private final AcademyEffectTrace trace;
		private final Cubic cubic;
		private final Creature recipient;
		private final Skill child;
		private final Binding parent;

		private CubicWrite(AcademyEffectTrace trace, Cubic cubic, Creature recipient, Skill child, Binding parent)
		{ this.trace = trace; this.cubic = cubic; this.recipient = recipient; this.child = child; this.parent = parent; }
		@Override public void close() { CUBIC_WRITE.remove(); }
	}

	public static void pool(Creature target, Creature writer, Skill skill, boolean regeneration, double expected,
		String operation, double before, double after)
	{
		if (ENABLED && !regeneration && absorbWritten(target, operation, before, after)) { return; }
		final var cubic = ENABLED ? CUBIC_WRITE.get() : null;
		if (cubic != null && cubic.recipient == target && !regeneration && before != after
			&& (after < before && writer == cubic.cubic.getOwner() && (skill == null || skill == cubic.child) && expected == before
				|| after > before && target == cubic.cubic.getOwner() && writer == null && skill == null && operation.equals("HP")))
		{
			final var trace = cubic.trace;
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), cubic.cubic.getOwner().getObjectId(), target.getObjectId(),
				trace.instance, trace.skill.getId(), trace.skill.getLevel(), cubic.parent.ordinal, cubic.parent.scope, cubic.parent.handler, "CUBIC",
				operation + "_CHILD_" + cubic.child.getId() + "_" + cubic.child.getLevel() + "_NATIVE", before, after));
			return;
		}
		final PoleHit pole = ENABLED ? POLE_HIT.get() : null;
		if (pole != null && !regeneration && writer == pole.trace.source && target == pole.target && skill == null && expected == before && after < before)
		{ pole.trace.basicFact(target, operation + "_LOSS", before - after); return; }
		final var redirected = ENABLED ? REDIRECT.get() : null;
		if (redirected != null && redirected.recipient == target)
		{
			if (!regeneration && !redirected.trace.closed && writer == redirected.writer && skill == null && Double.isFinite(expected)
				&& expected == before && after < before)
			{
				final var trace = redirected.trace;
				trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), redirected.defender.getObjectId(),
					target.getObjectId(), trace.instance, trace.skill.getId(), trace.skill.getLevel(), redirected.binding.ordinal,
					redirected.binding.scope, redirected.binding.handler, redirected.phase, operation, before, after));
			}
			return;
		}
		final var frame = ENABLED ? FRAME.get() : null;
		if (frame == null || frame.binding == null || regeneration || writer != null && frame.info.getEffector() != writer
			|| skill != null && frame.info.getSkill() != skill || Double.isFinite(expected) && expected != before) { return; }
		write(target, operation, before, after);
	}

	public static boolean watchesPool(Creature target, Creature writer)
	{
		if (!ENABLED) { return false; }
		final var cubic = CUBIC_WRITE.get();
		if (cubic != null && cubic.recipient == target && cubic.cubic.getOwner() == writer) { return true; }
		final var pole = POLE_HIT.get();
		if (pole != null && pole.target == target && pole.trace.source == writer) { return true; }
		final var r = REDIRECT.get();
		if (r != null) { return r.recipient == target && r.writer == writer; }
		final var f = FRAME.get();
		return f != null && f.binding != null && f.info.getEffector() == writer && f.info.getEffected() == target;
	}

	/** The native stat may aggregate multiple owners. Only an unambiguous installed effect can claim a redirected write. */
	public static Redirect redirect(Creature defender, Creature recipient, Creature writer, Stat stat)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.skill == null || trace.closed || !trace.roster.contains(defender) || !trace.roster.contains(recipient)
			|| !trace.roster.contains(writer) || defender.isTransformed() || REDIRECT.get() != null) { return null; }
		final var binding = trace.installedStat(defender, stat);
		if (binding == null) { return null; }
		final var redirect = new Redirect(trace, binding, defender, recipient, writer, stat == Stat.REFLECT_DAMAGE_PERCENT ? "REFLECT" : "TRANSFER");
		REDIRECT.set(redirect);
		return redirect;
	}

	private Binding installedStat(Creature subject, Stat stat)
	{
		final var calc = subject.getCalculators()[stat.ordinal()];
		final var functions = calc == null ? null : calc.getFunctions();
		if (functions == null || functions.length == 0 || !(functions[0].getFuncOwner() instanceof AbstractEffect effect)) { return null; }
		for (var function : functions) { if (function.getFuncOwner() != effect) { return null; } }
		final var info = skill.isPassive() ? subject.getEffectList().getPassives().stream().filter(i -> i.getSkill() == skill).findFirst().orElse(null)
			: subject.getEffectList().getBuffInfoBySkillId(skill.getId());
		if (info == null || !info.isInUse() || !owns(info)) { return null; }
		synchronized (this)
		{
			final var bindings = continuous.get(info);
			return bindings == null ? null : bindings.get(effect);
		}
	}

	public record Redirect(AcademyEffectTrace trace, Binding binding, Creature defender, Creature recipient, Creature writer,
		String phase) implements AutoCloseable
	{
		@Override public void close() { REDIRECT.remove(); }
	}

	record AbsorbWrite(AcademyEffectTrace trace, Creature recipient, Binding binding, String operation,
		double expected) implements AutoCloseable
	{
		@Override public void close() { ABSORB.remove(); }
	}

	private static AcademyEffectTrace activeAbsorb(Creature attacker, Creature victim)
	{
		final var trace = ENABLED ? active : null;
		return trace != null && trace.skill != null && !trace.closed && trace.roster.contains(attacker)
			&& trace.roster.contains(victim) && ABSORB.get() == null ? trace : null;
	}

	static AbsorbWrite absorbing(Creature attacker, Creature victim, Stat stat, double before)
	{
		final var trace = activeAbsorb(attacker, victim);
		final var binding = trace == null ? null : trace.installedStat(attacker, stat);
		if (binding == null) { return null; }
		final var scope = new AbsorbWrite(trace, attacker, binding, stat == Stat.ABSORB_DAMAGE_PERCENT ? "HP" : "MP", before);
		ABSORB.set(scope);
		return scope;
	}

	private static boolean absorbWritten(Creature target, String operation, double before, double after)
	{
		final var scope = ABSORB.get();
		if (scope == null || scope.recipient() != target || !operation.equals(scope.operation())) { return false; }
		if (!scope.trace().closed && before == scope.expected() && after > before)
		{ scope.trace().absorbAtom(target, scope.binding(), operation, before, after); }
		return true;
	}

	static void rangedAbsorbBypass(Creature attacker, Creature victim, int damage)
	{
		final var trace = activeAbsorb(attacker, victim);
		if (trace == null || attacker.isAlikeDead()) { return; }
		trace.absorbBypass(attacker, damage, Stat.ABSORB_DAMAGE_PERCENT, attacker.getMaxRecoverableHp() - attacker.getCurrentHp(), "HP_RANGED_BYPASS");
		trace.absorbBypass(attacker, damage, Stat.ABSORB_MANA_DAMAGE_PERCENT, attacker.getMaxRecoverableMp() - attacker.getCurrentMp(), "MP_RANGED_BYPASS");
	}

	private void absorbBypass(Creature attacker, int damage, Stat stat, double vacancy, String operation)
	{
		if (vacancy < 1 || attacker.getStat().calcStat(stat, 0, null, null) * damage < 100) { return; }
		final var binding = installedStat(attacker, stat);
		if (binding != null) { absorbAtom(attacker, binding, operation, 0, 1); }
	}

	private void absorbAtom(Creature attacker, Binding binding, String operation, double before, double after)
	{
		add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), attacker.getObjectId(), instance,
			skill.getId(), skill.getLevel(), binding.ordinal, binding.scope, binding.handler, "ABSORB", operation, before, after));
	}

	/** A landed hit bypasses an installed reflect source through the stock weapon or raid level gate. */
	static void reflectBypass(Creature defender, Creature attacker, String operation)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.source != defender || trace.owner.player() != attacker
			|| !AcademyImpact.observingBasic(attacker, defender) || defender.isInvul()
			|| defender.getStat().calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null) <= 0) { return; }
		try (var reflection = redirect(defender, attacker, defender, org.l2jmobius.gameserver.model.stats.Stat.REFLECT_DAMAGE_PERCENT))
		{
			if (reflection == null) { return; }
			final var binding = reflection.binding();
			trace.add(new Atom(attacker.getObjectId(), trace.owner.epoch(), defender.getObjectId(), attacker.getObjectId(),
				trace.instance, trace.skill.getId(), trace.skill.getLevel(), binding.ordinal, binding.scope, binding.handler,
				"REFLECT", operation, 0, 1));
		}
	}

	private synchronized void add(Atom atom)
	{
		if (closed) { return; }
		if (atoms.size() >= LIMIT) { overflow = true; return; }
		atoms.add(atom);
	}

	public AcademyImpact impact() { return impact; }
	static void debit(AcademyImpact impact, String operation, double before, double after)
	{
		final var trace = active;
		if (trace == null || trace.impact != impact || trace.closed) { return; }
		trace.intrinsic("DEBIT", operation, before, after);
	}

	static void attackMpRoll(AcademyImpact impact, int weapon, boolean discounted)
	{
		final var trace = active;
		if (trace != null && trace.impact == impact && !trace.closed)
		{ trace.resourceTrial("Weapon" + weapon, "ATTACK_MP_DISCOUNT", discounted); }
	}

	/** Called by the native item handler immediately before spending an exact stack. */
	public static long soulShotStock(Player player, Item shot)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || !trace.soulShotSource(player) || shot.getOwnerId() != player.getObjectId()) { return -1; }
		return player.getInventory().getInventoryItemCount(shot.getId(), -1);
	}

	public static void soulShotPayment(Player player, Item equipped, Item shot, long before, int price, boolean discounted, boolean paid)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || !trace.soulShotSource(player) || player.getActiveWeaponInstance() != equipped) { return; }
		final long after = player.getInventory().getInventoryItemCount(shot.getId(), -1);
		if (before - after != (paid ? price : 0)) { return; }
		synchronized (trace)
		{
			if (trace.soulShotRecorded || trace.closed) { return; }
			trace.soulShotRecorded = true;
			final String handler = "Weapon" + equipped.getId();
			trace.resourceTrial(handler, "SS_DISCOUNT_" + shot.getId(), discounted);
			trace.resourceTrial(handler, "SS_PAID_" + shot.getId(), paid);
			if (paid)
			{ trace.resourceAtom(handler, "DEBIT", "SS_ACTIVATION_" + shot.getId(), before, after); }
		}
	}

	private boolean soulShotSource(Player player)
	{
		return !closed && source == player && owner.player() == player && owner.isCurrent() && !owner.sealed()
			&& player.getInstanceId() == instance && PlayerNativeWork.current(owner) != null
			&& (skill == null || skill.useSoulShot());
	}

	private void resourceTrial(String handler, String operation, boolean passed)
	{
		resourceAtom(handler, "TRIAL", operation, 0, passed ? 1 : 0);
	}

	private void resourceAtom(String handler, String phase, String operation, double before, double after)
	{
		add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), source.getObjectId(), instance,
			skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel(), -1, "EQUIPMENT", handler, phase, operation, before, after));
	}

	static void talismanInsufficient(AcademyImpact impact, int item, int mana, int required)
	{
		final var trace = active;
		if (trace == null || trace.impact != impact || trace.closed) { return; }
		trace.intrinsic("CONDITION", "TALISMAN_" + item + "_MANA_INSUFFICIENT", mana, required);
	}

	private void intrinsic(String phase, String operation, double before, double after)
	{
		add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), source.getObjectId(),
			instance, skill == null ? 0 : skill.getId(), skill == null ? 0 : skill.getLevel(), -1, "INTRINSIC",
			skill == null ? "BasicAttack" : "Cast", phase, operation, before, after));
	}

	static void basicRoll(AcademyImpact impact, Creature target, boolean critical, boolean missed, byte shield, boolean shot)
	{
		final var trace = active;
		if (trace == null || trace.impact != impact || trace.closed) { return; }
		// A dual swing has dependent parts. Observe its first resolved part once per scene.
		synchronized (trace)
		{
			if (!trace.basicRollRecorded)
			{
				trace.basicRollRecorded = true;
				trace.basicTrial(target, "HIT", !missed);
				if (!missed) { trace.basicTrial(target, "CRIT_GIVEN_HIT", critical); }
			}
		}
		trace.basicFact(target, missed ? "EVADED" : critical ? "CRITICAL" : "NORMAL", 1);
		if (!missed && shield > 0) { trace.basicFact(target, "SHIELD", shield); }
		if (shot) { trace.basicFact(target, "SOULSHOT", 1); }
	}

	/** Set only after the real item option/weapon trigger has passed its native chance and conditions. */
	public static EquipmentChild equipment(Creature caster, Creature target, Skill child, String family, int definition)
	{
		final var trace = equipmentTrace(caster, target, child);
		if (trace == null) { return null; }
		final var receipt = new EquipmentChild(trace, child, family + definition);
		EQUIPMENT.set(receipt);
		return receipt;
	}

	public static void equipmentRoll(Creature caster, Creature target, Skill child, String family, int definition, String event, boolean passed)
	{
		final var trace = equipmentTrace(caster, target, child);
		if (trace == null) { return; }
		final var parent = trace.skill;
		trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), caster.getObjectId(), target.getObjectId(),
			trace.instance, parent == null ? 0 : parent.getId(), parent == null ? 0 : parent.getLevel(), -1, "EQUIPMENT", family + definition,
			"TRIAL", "PROC_" + event + "_CHILD_" + child.getId() + "_" + child.getLevel(), 0, passed ? 1 : 0));
	}

	private static AcademyEffectTrace equipmentTrace(Creature caster, Creature target, Skill child)
	{
		final var trace = ENABLED ? active : null;
		return trace != null && !trace.closed && trace.source == caster && child != null && trace.admitted(target)
			&& AcademyImpact.executing(trace.impact) && EQUIPMENT.get() == null ? trace : null;
	}

	public record EquipmentChild(AcademyEffectTrace trace, Skill skill, String handler) implements AutoCloseable
	{
		@Override public void close() { EQUIPMENT.remove(); }
	}

	private static AcademyEffectTrace channelTrace(Creature caster, Skill parent)
	{
		final var trace = ENABLED ? active : null;
		return trace != null && !trace.closed && trace.castBoundAt != 0 && trace.source == caster && trace.skill == parent
			&& trace.owner.isCurrent() && !trace.owner.sealed() && PlayerNativeWork.current(trace.owner) != null
			&& caster.getInstanceId() == trace.instance && caster.getSkillChannelizer().getSkill() == parent ? trace : null;
	}

	/** Record the debit made by the registered channel tick, excluding any rune cost paid by the opening cast. */
	public static void channelDebit(Creature caster, Skill parent, double before, double after)
	{
		final var trace = channelTrace(caster, parent);
		if (trace != null && after < before)
		{
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), caster.getObjectId(), caster.getObjectId(),
				trace.instance, parent.getId(), parent.getLevel(), -1, "INTRINSIC", "ChannelUpkeep", "DEBIT", "MP_CHANNEL_COST", before, after));
		}
	}

	/** Bind effects only while the actual channelizer applies this rank to a registered target. */
	public static ChannelChild channelChild(Creature caster, Creature target, Skill parent, Skill child)
	{
		final var trace = channelTrace(caster, parent);
		if (trace == null || CHANNEL.get() != null || parent.getChannelingSkillId() != child.getId() || !trace.admitted(target)
			|| target.getInstanceId() != trace.instance
			|| target.getSkillChannelized().getChannelizers(child.getId()).get(caster.getObjectId()) != caster)
		{ return null; }
		final var channel = new ChannelChild(trace, target, child);
		CHANNEL.set(channel);
		return channel;
	}

	public static void channelTickCompleted(Creature caster, Skill parent)
	{
		final var trace = channelTrace(caster, parent);
		if (trace != null)
		{
			synchronized (trace) { trace.channelTickCutoff = trace.atoms.size(); }
		}
	}

	public synchronized List<Atom> completedChannelAtoms()
	{
		if (overflow) { throw new IllegalStateException("ACADEMY_COMPONENT_BUDGET"); }
		return List.copyOf(atoms.subList(0, channelTickCutoff));
	}

	public record ChannelChild(AcademyEffectTrace trace, Creature target, Skill skill) implements AutoCloseable
	{
		@Override public void close() { CHANNEL.remove(); }
	}

	private void basicFact(Creature target, String operation, double amount)
	{
		add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), target.getObjectId(),
			instance, 0, 0, -1, "INTRINSIC", "BasicAttack", "HIT", operation, 0, amount));
	}

	private void basicTrial(Creature target, String operation, boolean success)
	{
		add(new Atom(owner.player().getObjectId(), owner.epoch(), source.getObjectId(), target.getObjectId(),
			instance, 0, 0, -1, "INTRINSIC", "BasicAttack", "TRIAL", operation, 0, success ? 1 : 0));
	}

	static boolean beginPole(Creature source, Creature target)
	{
		final var trace = ENABLED ? active : null;
		if (trace == null || trace.source != source || trace.primary != target || trace.skill != null || trace.closed) { return false; }
		synchronized (trace)
		{
			if (trace.poleUsed) { return false; }
			trace.poleUsed = true;
			POLE_SWING.set(trace);
			return true;
		}
	}

	static void endPole() { POLE_SWING.remove(); }

	private record PoleHit(AcademyEffectTrace trace, Creature target) { }

	static Runnable poleHit(Creature source, Creature target, Runnable nativeHit)
	{
		final var trace = ENABLED ? POLE_SWING.get() : null;
		if (trace == null || trace.source != source || target == trace.primary || !trace.roster.contains(target)) { return nativeHit; }
		synchronized (trace) { trace.pendingPole++; }
		return () ->
		{
			final var prior = POLE_HIT.get();
			try
			{
				final var earned = PlayerNativeWork.current(trace.owner);
				if (!trace.closed && earned != null && earned.semantics() == PlayerNativeWork.Semantics.EARNED && trace.owner.isCurrent()
					&& source.getInstanceId() == trace.instance && target.getInstanceId() == trace.instance)
				{ POLE_HIT.set(new PoleHit(trace, target)); }
				nativeHit.run();
			}
			finally
			{
				if (prior == null) { POLE_HIT.remove(); } else { POLE_HIT.set(prior); }
				synchronized (trace) { trace.pendingPole--; }
			}
		};
	}

	public synchronized boolean secondaryHitsPending() { return pendingPole > 0; }

	static void castBound(AcademyImpact impact)
	{
		final var trace = active;
		if (trace != null && trace.impact == impact) { trace.castBoundAt = System.nanoTime(); }
	}

	static void castLaunchScheduled(AcademyImpact impact, int requestedMillis)
	{
		final var trace = active;
		if (trace != null && trace.impact == impact && !trace.closed) { trace.castLaunchDelayMillis = requestedMillis; }
	}

	static void castImpactScheduled(AcademyImpact impact, int requestedMillis)
	{
		final var trace = active;
		if (trace != null && trace.impact == impact && !trace.closed) { trace.castImpactDelayMillis = requestedMillis; }
	}

	public record CastSchedule(int launchMillis, int impactMillis) { }

	/** Actual schedule arguments from the task that reached native impact. Millis -1 means inline execution. */
	public CastSchedule completedCastSchedule()
	{
		return primaryCastFinished && castBoundAt != 0 && castLaunchDelayMillis != UNOBSERVED_CAST_STAGE
			&& castImpactDelayMillis != UNOBSERVED_CAST_STAGE ? new CastSchedule(castLaunchDelayMillis, castImpactDelayMillis) : null;
	}

	static void reuse(AcademyImpact impact, long delay)
	{
		final var trace = active;
		if (trace != null && trace.impact == impact && trace.source.isSkillDisabled(trace.skill))
		{ trace.intrinsic("CLOCK", "REUSE_MS", 0, delay); }
	}

	static boolean observing(AcademyImpact impact) { final var trace = active; return trace != null && trace.impact == impact && !trace.closed; }
	static boolean framed(Creature creature)
	{
		final var f = ENABLED ? FRAME.get() : null;
		return f != null && f.binding != null && !f.trace.closed && (f.info.getEffector() == creature || f.info.getEffected() == creature);
	}

	static boolean motionAllowed(Creature creature, int x, int y, int z)
	{
		final var frame = FRAME.get();
		return frame.trace.path.test(creature, new Location(x, y, z));
	}

	static boolean flightAllowed(AcademyImpact impact, Creature source, Creature target)
	{
		final var trace = active;
		return trace == null || trace.impact != impact || trace.path.test(source, target.getLocation());
	}

	static void flight(AcademyImpact impact, Creature source, double distance)
	{
		final var trace = active;
		if (trace != null && trace.impact == impact && distance > 0)
		{
			trace.add(new Atom(trace.owner.player().getObjectId(), trace.owner.epoch(), source.getObjectId(), source.getObjectId(),
				trace.instance, trace.skill.getId(), trace.skill.getLevel(), -1, "INTRINSIC", "SkillFly", "FLIGHT", "DISTANCE", 0, distance));
		}
	}
	public synchronized List<Atom> atoms()
	{
		if (overflow) { throw new IllegalStateException("ACADEMY_COMPONENT_BUDGET"); }
		return List.copyOf(atoms);
	}

	@Override public void close()
	{
		synchronized (AcademyEffectTrace.class)
		{
			synchronized (this)
			{
				closed = true;
				continuous.clear();
				intrinsicStatuses.clear();
				pendingEnd.clear();
				pendingEquipmentEnd.clear();
				pendingLinkedEnd.clear();
				links.clear();
			}
			if (active == this) { active = null; }
			impact.close();
		}
	}
}
