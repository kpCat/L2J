/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.party;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPartySupportAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionLease;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionRequest;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.PvpProtection;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.DirectiveKind;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberKind;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.TacticalDirective;

/**
 * Bounded priority planner. Every issued mutation crosses combat ownership.
 */
public final class PhantomPartyTactics
{
	private static final long PVP_FOCUS_HOLD_NANOS = 2_000_000_000L;
	private static final int PVP_FOCUS_SWITCH_MARGIN = 20;
	private static final long SUPPORT_FORECAST_NANOS = 2_000_000L;
	private static final int CRITICAL_HEAL_MILLIS = 2500;
	private static final String HEAL_DANGER = "member.hp.danger";
	private static final Comparator<PvpProtection> PVP_THREAT_ORDER = Comparator.comparingInt(PvpProtection::priority).reversed()
		.thenComparingInt(PvpProtection::attackerObjectId).thenComparing(value -> value.protectedMember().stableKey());

	public record PvpFrame(String rosterAuthority, int focusObjectId, long focusSinceNanos, List<Integer> secondaryObjectIds)
	{
		public PvpFrame
		{
			secondaryObjectIds = List.copyOf(secondaryObjectIds);
		}
	}

	private final PhantomCombatService _combat;
	private final PhantomPartyBackend _backend;
	private final PhantomPartySupportPolicy _policy;
	private final org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3 _learning;

	public PhantomPartyTactics(PhantomCombatService combat)
	{
		this(combat, null, PhantomPartySupportPolicy.defaults());
	}

	public PhantomPartyTactics(PhantomCombatService combat, PhantomPartyBackend backend)
	{
		this(combat, backend, PhantomPartySupportPolicy.defaults());
	}

	public PhantomPartyTactics(PhantomCombatService combat, PhantomPartyBackend backend, PhantomPartySupportPolicy policy)
	{
		this(combat, backend, policy, org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3.OFF);
	}

	public PhantomPartyTactics(PhantomCombatService combat, PhantomPartyBackend backend, PhantomPartySupportPolicy policy,
		org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3 learning)
	{
		_combat = combat;
		_backend = backend;
		_policy = java.util.Objects.requireNonNull(policy);
		_learning = java.util.Objects.requireNonNull(learning);
	}

	public List<TacticalDirective> plan(MemberRef leader, List<MemberRef> roster, Map<MemberRef, MemberSnapshot> snapshots)
	{
		return plan(leader, roster, snapshots, _ -> true);
	}

	public List<TacticalDirective> plan(MemberRef leader, List<MemberRef> roster, Map<MemberRef, MemberSnapshot> snapshots, java.util.function.Predicate<TacticalDirective> permitted)
	{
		return plan(leader, roster, snapshots, permitted, false);
	}

	public List<TacticalDirective> plan(MemberRef leader, List<MemberRef> roster, Map<MemberRef, MemberSnapshot> snapshots, java.util.function.Predicate<TacticalDirective> permitted, boolean exactFarmHeal)
	{
		if ((roster == null) || (roster.size() > 9) || (snapshots == null) || (snapshots.size() > 9) || (permitted == null))
		{
			throw new IllegalArgumentException("Party tactics input is outside bounds.");
		}
		final MemberSnapshot leaderSnapshot = snapshots.get(leader);
		final List<TacticalDirective> candidates = new ArrayList<>();
		final var dangers = new HashMap<MemberRef, Integer>();
		if (_backend != null)
		{
			final var wounded = roster.stream().map(snapshots::get).filter(java.util.Objects::nonNull)
				.filter(member -> !member.dead() && member.hpPercent() <= 75)
				.sorted(Comparator.comparingInt(MemberSnapshot::hpPercent).thenComparing(member -> member.ref().stableKey())).toList();
			final long deadline = System.nanoTime() + SUPPORT_FORECAST_NANOS;
			for (var recipient : wounded)
			{
				if (System.nanoTime() - deadline >= 0) { break; }
				_backend.supportDangerMillis(recipient, deadline).ifPresent(millis -> dangers.put(recipient.ref(), millis));
			}
		}
		for (MemberRef actor : roster.stream().filter(member -> member.kind() == MemberKind.PHANTOM).sorted(Comparator.comparing(MemberRef::stableKey)).toList())
		{
			final MemberSnapshot actorSnapshot = snapshots.get(actor);
			if ((actorSnapshot == null) || actorSnapshot.dead())
			{
				continue;
			}
			for (MemberRef target : roster)
			{
				final MemberSnapshot targetSnapshot = snapshots.get(target);
				if (targetSnapshot == null)
				{
					continue;
				}
				final List<MemberCapability> exactCapabilities = _backend == null ? actorSnapshot.capabilities() : _backend.capabilities(actor, target.characterObjectId(), exactFarmHeal);
				if (targetSnapshot.dead())
				{
					addSupport(candidates, DirectiveKind.RESURRECT_MEMBER, actorSnapshot, targetSnapshot, exactCapabilities, "combat.resurrection", "member.dead", 9500, -1);
				}
				else
				{
					final int danger = dangers.getOrDefault(target, -1);
					final boolean critical = danger >= 0 && danger <= CRITICAL_HEAL_MILLIS;
					final int healThreshold = healThreshold(targetSnapshot, danger);
					if (targetSnapshot.hpPercent() <= healThreshold)
					{
						final int priority = critical ? Math.max(healPriority(targetSnapshot), 9900 - danger / 10) : healPriority(targetSnapshot);
						addSupport(candidates, DirectiveKind.HEAL_MEMBER, actorSnapshot, targetSnapshot, exactCapabilities,
							"combat.heal", critical ? HEAL_DANGER : "member.hp.low", priority, danger);
					}
					if (_backend != null)
					{
						addSupport(candidates, DirectiveKind.CLEANSE_MEMBER, actorSnapshot, targetSnapshot, exactCapabilities, "combat.cleanse", "member.debuff.removable", 7600, -1);
					}
					if (targetSnapshot.mpPercent() <= 35)
					{
						addSupport(candidates, DirectiveKind.RECHARGE_MEMBER, actorSnapshot, targetSnapshot, exactCapabilities, "combat.recharge", "member.mp.low", 7000 + (35 - targetSnapshot.mpPercent()), -1);
					}
				}
				if (!actor.equals(target) && !targetSnapshot.attackerObjectIds().isEmpty())
				{
					candidates.add(new TacticalDirective(DirectiveKind.PROTECT_MEMBER, actor, target, targetSnapshot.attackerObjectIds().getFirst(), "", "", "", 0, 0, "member.attacked", 8500));
				}
				if (!targetSnapshot.dead() && (_backend != null))
				{
					final boolean combat = actorSnapshot.attacking() || targetSnapshot.attacking() || !actorSnapshot.attackerObjectIds().isEmpty() || !targetSnapshot.attackerObjectIds().isEmpty();
					addMaintenance(candidates, actorSnapshot, targetSnapshot, exactCapabilities, combat);
				}
			}
			if ((leaderSnapshot != null) && (leaderSnapshot.targetObjectId() > 0) && (leaderSnapshot.instanceId() == actorSnapshot.instanceId()))
			{
				candidates.add(new TacticalDirective(DirectiveKind.ASSIST_TARGET, actor, leader, leaderSnapshot.targetObjectId(), "", "", "", 0, 0, "leader.target", 6000));
			}
		}
		final List<TacticalDirective> ordered = candidates.stream().filter(permitted).sorted(Comparator.comparingInt(TacticalDirective::priority).reversed().thenComparing(value -> value.actor().stableKey()).thenComparing(value -> value.kind().name()).thenComparingInt(value -> value.kind() == DirectiveKind.PARTY_SUPPORT && value.reasonKey().endsWith(".protection.idle") ? 0 : 1).thenComparingInt(value -> value.kind() == DirectiveKind.PARTY_SUPPORT && value.reasonKey().endsWith(".idle") && value.actor().equals(value.targetMember()) ? 1 : 0).thenComparingInt(TacticalDirective::targetObjectId).thenComparingInt(TacticalDirective::actionSkillId)).toList();
		final List<TacticalDirective> result = new ArrayList<>();
		final Set<String> maintenance = new java.util.HashSet<>();
		int maintenanceCount = 0;
		int combatMaintenanceCount = 0;
		for (TacticalDirective directive : _backend == null ? ordered : _backend.rankedMaintenance(ordered))
		{
			if (directive.kind() != DirectiveKind.PARTY_SUPPORT)
			{
				result.add(directive);
				continue;
			}
			final boolean combat = directive.reasonKey().equals("support.effect.missing.combat") || directive.reasonKey().equals("support.effect.expiring.combat");
			final String identity = directive.actor().stableKey() + '|' + directive.targetObjectId() + '|' + directive.actionSkillId();
			if ((maintenanceCount >= _policy.maximumMaintenanceDirectives()) || (combat && (combatMaintenanceCount >= _policy.maximumCombatMaintenanceDirectives())) || !maintenance.add(identity))
			{
				continue;
			}
			result.add(directive);
			maintenanceCount++;
			if (combat)
			{
				combatMaintenanceCount++;
			}
		}
		return _learning.rank(List.copyOf(result), snapshots);
	}

	/** The same owner already used for support and routes; no second combat executor. */
	PhantomCombatService combatOwner()
	{
		return _combat;
	}

	Optional<PhantomCombatMode> combatMode(TacticalDirective directive)
	{
		if ((_backend == null) || !Set.of(DirectiveKind.ASSIST_TARGET, DirectiveKind.PROTECT_MEMBER).contains(directive.kind()))
		{
			return Optional.empty();
		}
		return combatMode(_backend.capabilities(directive.actor(), directive.targetObjectId()));
	}

	static Optional<PhantomCombatMode> combatMode(List<MemberCapability> capabilities)
	{
		final Optional<PhantomCombatMode> offense = List.of(PhantomCombatMode.RANGED_MAGIC, PhantomCombatMode.RANGED_PHYSICAL, PhantomCombatMode.MELEE_PHYSICAL).stream().filter(mode -> capabilities.stream().anyMatch(capability -> capability.capabilityKey().equals(mode.capabilityKey()) && capability.intrinsic() && capability.learned() && (capability.rank() > 0))).findFirst();
		if (offense.isPresent())
		{
			return offense;
		}
		return capabilities.stream().anyMatch(capability -> capability.capabilityKey().equals("combat.tank") && capability.intrinsic() && capability.learned()) ? Optional.of(PhantomCombatMode.MELEE_PHYSICAL) : Optional.empty();
	}

	List<PvpProtection> observePvpPressure(MemberRef helper, List<MemberRef> roster)
	{
		if ((_backend == null) || (helper == null) || (helper.kind() != MemberKind.PHANTOM))
		{
			return List.of();
		}
		return _backend.pvpProtection(helper, 9).stream().filter(value -> roster.contains(value.protectedMember())).sorted(PVP_THREAT_ORDER).toList();
	}

	/** Bound the number of opponents while preserving the exact protected-member evidence for each. */
	public static List<PvpProtection> limitPvpOpponents(List<PvpProtection> threats, int limit)
	{
		final var selected = threats.stream().map(PvpProtection::attackerObjectId).distinct().limit(limit).collect(java.util.stream.Collectors.toUnmodifiableSet());
		return threats.stream().filter(value -> selected.contains(value.attackerObjectId())).toList();
	}

	static TacticalDirective protectFromPvp(MemberRef helper, PvpProtection evidence, int focusObjectId)
	{
		final int focusPriority = evidence.attackerObjectId() == focusObjectId ? 256 : 0;
		return new TacticalDirective(DirectiveKind.PROTECT_MEMBER_PVP, helper, evidence.protectedMember(), evidence.attackerObjectId(),
			"", "", "", 0, 0, "member.attacked.player", 9000 + focusPriority + evidence.priority());
	}

	public static PvpFrame pvpFrame(String rosterAuthority, PvpFrame previous, long now, List<PvpProtection> threats)
	{
		final List<PvpProtection> ordered = threats.stream().sorted(PVP_THREAT_ORDER).toList();
		if (ordered.isEmpty())
		{
			return new PvpFrame(rosterAuthority, 0, now, List.of());
		}
		final var strongest = ordered.getFirst();
		var focus = strongest;
		long since = now;
		if (previous != null && previous.rosterAuthority().equals(rosterAuthority) && now >= previous.focusSinceNanos()
			&& now - previous.focusSinceNanos() < PVP_FOCUS_HOLD_NANOS)
		{
			final var held = ordered.stream().filter(value -> value.attackerObjectId() == previous.focusObjectId()).findFirst().orElse(null);
			if (held != null && strongest.priority() - held.priority() < PVP_FOCUS_SWITCH_MARGIN)
			{
				focus = held;
				since = previous.focusSinceNanos();
			}
		}
		final int focusObjectId = focus.attackerObjectId();
		return new PvpFrame(rosterAuthority, focusObjectId, since, ordered.stream().map(PvpProtection::attackerObjectId)
			.filter(id -> id != focusObjectId).distinct().limit(8).toList());
	}

	/** Retain a pending native approach/cast until completion within the original action deadline. */
	public static boolean releaseFinishedAction(ExternalActionLease lease, long logicalNowNanos)
	{
		if (lease.expired(logicalNowNanos)) { lease.close(); return true; }
		final var actor = lease.actorSnapshot();
		if (actor != null && (actor.attacking() || actor.casting() || actor.moving() || "CAST".equals(actor.intention()))) { return false; }
		lease.complete();
		return true;
	}

	public Optional<ExternalActionLease> dispatch(TacticalDirective directive, String operationKey, long deadlineLogicalNanos, PhantomCancellationToken token)
	{
		return dispatch(directive, operationKey, deadlineLogicalNanos, token, false);
	}

	public Optional<ExternalActionLease> dispatch(TacticalDirective directive, String operationKey, long deadlineLogicalNanos, PhantomCancellationToken token, boolean stationary)
	{
		if ((directive.actor().kind() != MemberKind.PHANTOM) || (directive.kind() == DirectiveKind.PROTECT_MEMBER_PVP))
		{
			return Optional.empty();
		}
		final boolean support = switch (directive.kind())
		{
			case HEAL_MEMBER, CLEANSE_MEMBER, RECHARGE_MEMBER, RESURRECT_MEMBER, PARTY_SUPPORT -> true;
			default -> false;
		};
		final ExternalActionKind kind = support ? ExternalActionKind.PARTY_SUPPORT : ExternalActionKind.PARTY_TACTIC;
		final var request = new ExternalActionRequest(directive.actor().profileId(), kind, operationKey, deadlineLogicalNanos, token);
		return dispatch(directive, _combat.acquireExternalAction(request), stationary);
	}

	Optional<ExternalActionLease> dispatchSupportHandoff(TacticalDirective directive, ExternalActionRequest request,
		long generation, int oldTargetObjectId, boolean stationary)
	{
		return dispatch(directive, _combat.acquirePartySupportHandoff(generation, oldTargetObjectId, request), stationary);
	}

	private Optional<ExternalActionLease> dispatch(TacticalDirective directive, PhantomCombatService.ExternalActionResult acquisition, boolean stationary)
	{
		final ExternalActionLease lease = acquisition.lease();
		if (lease == null)
		{
			return Optional.empty();
		}
		boolean retained = false;
		try
		{
			final ActionOutcome outcome = lease.kind() == ExternalActionKind.PARTY_SUPPORT
				? _learning.dispatch(directive, () -> lease.castSupport(new PhantomPartySupportAction(directive.capabilityKey(), directive.variantKey(), directive.targetScope(), directive.targetObjectId(), new SelectedSkill(directive.actionSkillId(), directive.actionSkillLevel()), PhantomPartySupportAction.Audience.PARTY, _policy.rebuffRemainingSeconds(), stationary)))
				: lease.attack(directive.targetObjectId());
			retained = outcome == ActionOutcome.ISSUED || outcome == ActionOutcome.ALREADY_OWNED;
			return retained ? Optional.of(lease) : Optional.empty();
		}
		finally
		{
			if (!retained) { lease.close(); }
		}
	}

	boolean stillNeedsUrgentSupport(TacticalDirective directive, MemberSnapshot target)
	{
		return switch (directive.kind())
		{
			case HEAL_MEMBER -> !target.dead() && (target.hpPercent() <= healThreshold(target)
				|| timeCriticalHeal(directive) && target.hpPercent() <= 75 && _backend != null
					&& _backend.supportDangerMillis(target, System.nanoTime() + SUPPORT_FORECAST_NANOS).orElse(Integer.MAX_VALUE) <= CRITICAL_HEAL_MILLIS);
			case CLEANSE_MEMBER -> _backend != null && !target.dead() && _backend.capabilities(directive.actor(), target.ref().characterObjectId())
				.stream().anyMatch(value -> value.capabilityKey().equals(directive.capabilityKey()) && value.variantKey().equals(directive.variantKey())
					&& value.actionSkillId() == directive.actionSkillId() && value.actionSkillLevel() == directive.actionSkillLevel() && value.readyNow());
			case RECHARGE_MEMBER -> !target.dead() && target.mpPercent() <= 35;
			case RESURRECT_MEMBER -> target.dead();
			default -> false;
		};
	}

	static boolean timeCriticalHeal(TacticalDirective directive)
	{
		return directive.kind() == DirectiveKind.HEAL_MEMBER && HEAL_DANGER.equals(directive.reasonKey());
	}

	private static int healThreshold(MemberSnapshot target)
	{
		return target.attackerObjectIds().isEmpty() ? 55 : 75;
	}

	static int healThreshold(MemberSnapshot target, int dangerMillis)
	{
		return dangerMillis >= 0 && dangerMillis <= CRITICAL_HEAL_MILLIS ? 75 : healThreshold(target);
	}

	private static int healPriority(MemberSnapshot target)
	{
		final int attackers = Math.min(3, target.attackerObjectIds().size());
		final boolean tank = target.capabilities().stream().anyMatch(capability -> capability.learned()
			&& "combat.tank".equals(capability.capabilityKey()));
		final boolean healer = target.capabilities().stream().anyMatch(capability -> capability.learned()
			&& "combat.heal".equals(capability.capabilityKey()));
		final int role = tank ? 45 : healer ? 25 : 0;
		return target.hpPercent() <= 25 ? 9450 + (25 - target.hpPercent()) * 8 + attackers * 80 + role
			: 8000 + (75 - target.hpPercent()) * 10 + attackers * 110 + role;
	}

	private void addSupport(List<TacticalDirective> output, DirectiveKind kind, MemberSnapshot actor, MemberSnapshot target, List<MemberCapability> capabilities, String capabilityKey, String reason, int priority, int danger)
	{
		final var eligible = capabilities.stream().filter(value -> value.capabilityKey().equals(capabilityKey) && value.readyNow() && scopeAllows(value.targetScope(), actor.ref().equals(target.ref())) && (value.actionSkillId() > 0) && (value.actionSkillLevel() > 0))
			.sorted(Comparator.comparingInt(MemberCapability::contextualScore).reversed().thenComparing(MemberCapability::identity)).toList();
		MemberCapability capability = eligible.isEmpty() ? null : eligible.getFirst();
		if (capability != null && kind == DirectiveKind.HEAL_MEMBER && _backend != null
			&& (danger >= 0 || target.hpPercent() <= 25 || !target.attackerObjectIds().isEmpty()))
		{
			MemberCapability fastest = null;
			int shortest = Integer.MAX_VALUE;
			for (var alternative : eligible)
			{
				final var duration = _backend.supportCastMillis(actor.ref(), alternative);
				if (duration.isEmpty()) { continue; }
				if (danger >= 0 && duration.getAsInt() < danger)
				{
					fastest = alternative; // Utility order is already highest first.
					break;
				}
				if (duration.getAsInt() < shortest) { shortest = duration.getAsInt(); fastest = alternative; }
			}
			if (fastest != null) { capability = fastest; }
		}
		if (capability != null)
		{
			// Capability score chooses the current skill, while member urgency chooses its target.
			final int supportPriority = kind == DirectiveKind.CLEANSE_MEMBER && capability.contextualScore() >= 900 ? 8900 : priority;
			output.add(new TacticalDirective(kind, actor.ref(), target.ref(), target.ref().characterObjectId(), capability.capabilityKey(), capability.variantKey(), capability.targetScope(), capability.actionSkillId(), capability.actionSkillLevel(), reason, supportPriority));
		}
	}

	private void addMaintenance(List<TacticalDirective> output, MemberSnapshot actor, MemberSnapshot target, List<MemberCapability> capabilities, boolean combat)
	{
		// This is an expense policy, not loss of a learned native role or urgent support.
		if (actor.mpPercent() <= 35) { return; }
		for (String key : List.of("combat.buff", "combat.song", "combat.dance"))
		{
			for (MemberCapability capability : capabilities.stream().filter(value -> value.capabilityKey().equals(key) && value.readyNow() && scopeAllows(value.targetScope(), actor.ref().equals(target.ref())) && (value.actionSkillId() > 0) && (value.actionSkillLevel() > 0)).sorted(Comparator.comparingInt(MemberCapability::contextualScore).reversed().thenComparing(MemberCapability::identity)).toList())
			{
				final Status status = _backend.supportEffectStatus(actor.ref(), target.ref().characterObjectId(), capability, _policy.rebuffRemainingSeconds());
				if (status == Status.HEALTHY)
				{
					continue;
				}
				final String reason = status == Status.NEAR_EXPIRY ? "support.effect.expiring" : "support.effect.missing";
				final String phase = combat ? ".combat" : _backend.protectiveMaintenance(actor.ref(), capability) ? ".protection.idle" : ".idle";
				output.add(new TacticalDirective(DirectiveKind.PARTY_SUPPORT, actor.ref(), target.ref(), target.ref().characterObjectId(), capability.capabilityKey(), capability.variantKey(), capability.targetScope(), capability.actionSkillId(), capability.actionSkillLevel(), reason + phase, combat ? _policy.combatPriority() : _policy.idlePriority()));
			}
		}
	}

	private static boolean scopeAllows(String targetScope, boolean self)
	{
		return self ? Set.of("SELF", "SINGLE_TARGET", "PARTY", "PARTY_MEMBER", "ALLY").contains(targetScope) : Set.of("SINGLE_TARGET", "PARTY", "PARTY_MEMBER", "ALLY").contains(targetScope);
	}
}
