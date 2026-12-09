/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.raid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Attackable;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.GrandBoss;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.creature.OnCreatureDeath;
import org.l2jmobius.gameserver.model.events.holders.actor.npc.attackable.OnAttackableKill;
import org.l2jmobius.gameserver.model.events.listeners.AbstractEventListener;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.groups.CommandChannel;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.zone.ZoneId;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatRequest;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatResult;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionLease;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionRequest;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.StartResult;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.StartStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape;
import org.l2jmobius.gameserver.phantoms.combat.PhantomRaidCombatRequest;
import org.l2jmobius.gameserver.phantoms.combat.PhantomRaidCombatRequest.DeathStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.PartySnapshot;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator.AttemptStatus;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator.RouteAttempt;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyTactics;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.DirectiveKind;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberKind;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.RouteManifest;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.RouteStatus;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.TacticalDirective;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAssemblyService.PartySlot;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidScriptAdapter.CandleEvidence;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidScriptAdapter.CandleInteraction;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidScriptAdapter.TargetEvidence;

/**
 * Shared-service implementation of raid actions. All maps are bounded by the
 * AttemptService live-attempt cap and are advanced only by the caller.
 */
public final class L2jPhantomRaidAttemptRuntime implements PhantomRaidAttemptRuntime
{
	private static final int MAXIMUM_MECHANIC_ATTACKERS = 8;
	private static final long COMBAT_TIMEOUT_MILLIS = 60_000;
	private static final long SUPPORT_PREPARATION_NANOS = java.util.concurrent.TimeUnit.MINUTES.toNanos(2);
	private static final long RETREAT_FORECAST_NANOS = TimeUnit.MILLISECONDS.toNanos(2);
	private static final Set<String> SUPPORT_CAPABILITIES = Set.of("combat.heal", "combat.resurrection", "combat.recharge", "combat.buff", "combat.song", "combat.dance");
	private static final Set<String> MAINTENANCE_CAPABILITIES = Set.of("combat.buff", "combat.song", "combat.dance");

	private final PhantomCombatService _combat;
	private final PhantomPartyTactics _tactics;
	private final PhantomPartyRouteCoordinator _routes;
	private final Supplier<String> _topologyHash;
	private final LongSupplier _logicalClock;
	private final PhantomPartyBackend _party;
	private final Map<String, RuntimeAttempt> _attempts = new LinkedHashMap<>();
	private boolean _stopping;

	public L2jPhantomRaidAttemptRuntime(PhantomCombatService combat, PhantomPartyTactics tactics, PhantomPartyRouteCoordinator routes, Supplier<String> topologyHash, LongSupplier logicalClock)
	{
		this(combat, tactics, routes, topologyHash, logicalClock, null);
	}

	public L2jPhantomRaidAttemptRuntime(PhantomCombatService combat, PhantomPartyTactics tactics, PhantomPartyRouteCoordinator routes, Supplier<String> topologyHash, LongSupplier logicalClock, PhantomPartyBackend party)
	{
		_combat = Objects.requireNonNull(combat);
		_tactics = Objects.requireNonNull(tactics);
		_routes = Objects.requireNonNull(routes);
		_topologyHash = Objects.requireNonNull(topologyHash);
		_logicalClock = Objects.requireNonNull(logicalClock);
		_party = party;
	}

	@Override
	public synchronized MechanicAdvance advanceMechanic(MechanicContext context, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		if (_stopping || context.token().isCancelled())
		{
			return new MechanicAdvance(RuntimeStatus.INVALID, null, "raid.mechanic.cancelled");
		}
		final RuntimeAttempt state = state(context.attemptAuthorityHash());
		if (state._cancelled) { return new MechanicAdvance(RuntimeStatus.INVALID, null, "raid.mechanic.cancelled"); }
		if (playerInterference(force)) { return new MechanicAdvance(RuntimeStatus.INVALID, null, "raid.mechanic.player_interference"); }
		final RuntimeStatus providers = reserveProviders(state, context.profile(), force);
		if (providers != RuntimeStatus.INTERMEDIATE)
		{
			return new MechanicAdvance(providers, null, "raid.mechanic.required_provider_unavailable");
		}
		final RuntimeStatus support = advanceSupport(state, context.profile(), force, context.logicalDeadlineNanos(), context.token());
		if (support != RuntimeStatus.INTERMEDIATE)
		{
			return new MechanicAdvance(support, null, "raid.mechanic.party_support_evidence_invalid");
		}
		final List<Integer> attackers = force.members().stream().flatMap(member -> member.attackerObjectIds().stream()).filter(id -> id > 0).distinct().sorted().limit(MAXIMUM_MECHANIC_ATTACKERS).toList();
		final boolean mechanicBusy = pollMechanicSessions(state, context.token());
		if (!attackers.isEmpty() || mechanicBusy)
		{
			final RuntimeStatus clear = advanceMechanicCombat(state, context, force, attackers);
			return new MechanicAdvance(clear, null, clear == RuntimeStatus.INTERMEDIATE ? "raid.mechanic.clearing_attackers" : "raid.mechanic.no_controllable_offense");
		}

		final Optional<TargetEvidence> revealed = context.registration().adapter().revealedTarget(state._instanceId == 0 ? force.members().stream().filter(member -> member.ref().equals(force.actor())).mapToInt(MemberSnapshot::instanceId).findFirst().orElse(0) : state._instanceId);
		if (revealed.isPresent())
		{
			final TargetEvidence target = revealed.orElseThrow();
			return new MechanicAdvance(RuntimeStatus.TARGET_REVEALED, new PhantomRaidTargetEvidence(context.profile().contentKind(), context.profile().npcKind(), target.objectId(), target.npcId(), target.instanceId(), false), "raid.mechanic.target_revealed");
		}
		if (state._instanceId == 0)
		{
			state._instanceId = force.members().stream().filter(member -> member.ref().equals(force.actor())).mapToInt(MemberSnapshot::instanceId).findFirst().orElse(0);
		}
		if (state._instanceId <= 0)
		{
			return new MechanicAdvance(RuntimeStatus.INVALID, null, "raid.mechanic.instance_missing");
		}
		final MemberSnapshot scout = scout(state, force);
		if (scout == null)
		{
			return new MechanicAdvance(force.members().stream().filter(member -> member.ref().kind() == MemberKind.PHANTOM).allMatch(MemberSnapshot::dead) ? RuntimeStatus.WIPED : RuntimeStatus.NO_CONTROLLABLE_OFFENSE, null, "raid.mechanic.scout_unavailable");
		}
		final CandleEvidence candle = context.registration().adapter().candles(state._instanceId).stream().filter(value -> !value.used()).sorted(Comparator.comparingInt(CandleEvidence::objectId)).findFirst().orElse(null);
		if (candle == null)
		{
			return new MechanicAdvance(RuntimeStatus.INVALID, null, "raid.mechanic.unused_candle_missing");
		}
		final RuntimeStatus routed = routeScout(state, context, force, scout, candle);
		if (routed != RuntimeStatus.COMPLETE)
		{
			return new MechanicAdvance(routed, null, routed == RuntimeStatus.INTERMEDIATE ? "raid.mechanic.scout_routing" : "raid.mechanic.scout_route_failed");
		}
		final CandleInteraction interaction = context.registration().adapter().interactCandle(state._instanceId, scout.ref().characterObjectId(), candle.objectId());
		if ((interaction == CandleInteraction.INTERACTED) || (interaction == CandleInteraction.ALREADY_USED))
		{
			resetMechanicRoute(state);
			return new MechanicAdvance(RuntimeStatus.INTERMEDIATE, null, "raid.mechanic.candle_interacted");
		}
		if (interaction == CandleInteraction.OUT_OF_RANGE)
		{
			resetMechanicRoute(state);
			state._interactionRetries++;
			return new MechanicAdvance(state._interactionRetries <= 2 ? RuntimeStatus.INTERMEDIATE : RuntimeStatus.INVALID, null, "raid.mechanic.candle_out_of_range");
		}
		return new MechanicAdvance(RuntimeStatus.INVALID, null, "raid.mechanic.candle_invalid");
	}

	@Override
	public synchronized EngagementAdvance advanceEngagement(EngagementContext context, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		if (_stopping || context.token().isCancelled())
		{
			return new EngagementAdvance(RuntimeStatus.INVALID, false, false, "raid.engagement.cancelled");
		}
		final RuntimeAttempt state = state(context.attemptAuthorityHash());
		if (state._cancelled) { return new EngagementAdvance(RuntimeStatus.INVALID, false, false, "raid.engagement.cancelled"); }
		state._targetObjectId = context.target().objectId();
		state._targetNpcId = context.target().npcId();
		state._targetInstanceId = context.target().instanceId();
		if (state._death == null && force != null)
		{
			state._death = NativeRaidDeath.observe(context.target(), force.parties());
		}
		final boolean targetLost = pollRaidSessions(state, context);
		final DeathStatus death = state._deathAuthority.get();
		if (death == DeathStatus.REJECTED)
		{
			return new EngagementAdvance(RuntimeStatus.TARGET_LOST, false, false, "raid.engagement.death_attribution_rejected");
		}
		if (death == DeathStatus.CONFIRMED)
		{
			final boolean mechanicsClear = releaseMechanicClaims(state);
			final boolean supportClear = settleSupport(state);
			final boolean lootComplete = nativeLootComplete(state);
			if (state._raidClaims.isEmpty() && !lootComplete)
			{
				return new EngagementAdvance(RuntimeStatus.INVALID, true, false, "raid.engagement.native_loot_unconfirmed");
			}
			final boolean complete = lootComplete && mechanicsClear && supportClear;
			return new EngagementAdvance(RuntimeStatus.INTERMEDIATE, true, complete, complete ? "raid.engagement.native_loot_complete" : "raid.engagement.native_loot_pending");
		}
		if (targetLost || force == null)
		{
			return new EngagementAdvance(RuntimeStatus.TARGET_LOST, false, false, "raid.engagement.target_lost");
		}
		if (playerInterference(force))
		{
			return new EngagementAdvance(RuntimeStatus.INVALID, false, false, "raid.engagement.player_interference");
		}
		final RuntimeStatus providers = reserveProviders(state, context.profile(), force);
		if (providers != RuntimeStatus.INTERMEDIATE)
		{
			return new EngagementAdvance(providers, false, false, "raid.engagement.required_provider_unavailable");
		}
		for (RaidClaim claim : new ArrayList<>(state._raidClaims.values()))
		{
			if (state._providers.values().stream().anyMatch(providersForRole -> providersForRole.contains(claim.profileId())))
			{
				releaseRaidClaim(state, claim);
			}
		}
		final RuntimeStatus support = advanceSupport(state, context.profile(), force, context.logicalDeadlineNanos(), context.token());
		if (support != RuntimeStatus.INTERMEDIATE)
		{
			return new EngagementAdvance(support, false, false, "raid.engagement.party_support_evidence_invalid");
		}
		if (!state._engagementStarted)
		{
			final long now = _logicalClock.getAsLong();
			if (state._supportPreparationStarted == 0) { state._supportPreparationStarted = now; }
			final boolean incoming = force.members().stream().anyMatch(member -> !member.attackerObjectIds().isEmpty());
			if (!incoming && (state._maintenancePending || (state._preparingMaintenance && !state._supportLeases.isEmpty())))
			{
				final boolean expired = now - state._supportPreparationStarted >= SUPPORT_PREPARATION_NANOS;
				return new EngagementAdvance(expired ? RuntimeStatus.PROVIDER_UNAVAILABLE : RuntimeStatus.INTERMEDIATE, false, false, expired ? "raid.engagement.support_preparation_expired" : "raid.engagement.preparing_support");
			}
			state._engagementStarted = true;
		}
		final List<MemberSnapshot> offense = offenseMembers(state, force).stream().sorted(Comparator.comparingInt(L2jPhantomRaidAttemptRuntime::collectorOrder).thenComparing(member -> member.ref().stableKey())).toList();
		if (offense.isEmpty())
		{
			final boolean wiped = force.members().stream().filter(member -> member.ref().kind() == MemberKind.PHANTOM).allMatch(MemberSnapshot::dead);
			return new EngagementAdvance(wiped ? RuntimeStatus.WIPED : RuntimeStatus.NO_CONTROLLABLE_OFFENSE, false, false, wiped ? "raid.engagement.wiped" : "raid.engagement.no_controllable_offense");
		}
		final var nearby = force.members().stream().filter(member -> !member.dead() && member.instanceId() == context.target().instanceId()).toList();
		final int boss = context.target().objectId();
		final List<Integer> attackers = context.profile().contentKind() == ContentKind.RAID
			? PhantomRaidThreatFocus.attackers(nearby.stream().map(member -> new PhantomRaidThreatFocus.Victim(member.ref().stableKey(),
				member.hpPercent(), member.ref().profileId() == state._collectorProfileId, member.attackerObjectIds())).toList(), boss, MAXIMUM_MECHANIC_ATTACKERS)
			: nearby.stream().sorted(Comparator.comparingInt(MemberSnapshot::hpPercent).thenComparing(member -> member.ref().stableKey()))
				.flatMap(member -> member.attackerObjectIds().stream()).filter(id -> id > 0 && id != boss).distinct().limit(MAXIMUM_MECHANIC_ATTACKERS).toList();
		final boolean clearing = pollMechanicSessions(state, context.token());
		if (!attackers.isEmpty() || clearing)
		{
			if (state._collectorProfileId == 0)
			{
				final MemberSnapshot keeper = offense.stream().filter(member -> !state._mechanicClaims.containsKey(member.ref().profileId()) && !_combat.hasClaim(member.ref().profileId())).findFirst().orElse(null);
				if (keeper == null || !startRaidClaim(state, context, keeper, true).accepted()) { return new EngagementAdvance(RuntimeStatus.NO_CONTROLLABLE_OFFENSE, false, false, "raid.engagement.collector_unavailable"); }
			}
			for (RaidClaim claim : new ArrayList<>(state._raidClaims.values()))
			{
				if (claim.collector()) { continue; }
				releaseRaidClaim(state, claim);
			}
			if (state._raidClaims.values().stream().anyMatch(claim -> !claim.collector())) { return new EngagementAdvance(RuntimeStatus.INTERMEDIATE, false, false, "raid.engagement.defense_transition"); }
			final RuntimeStatus pressure = advanceThreatCombat(state, context.token(), force, attackers, context);
			return new EngagementAdvance(pressure, false, false, pressure == RuntimeStatus.INTERMEDIATE ? "raid.engagement.clearing_attackers" : "raid.engagement.no_controllable_defense");
		}
		boolean capacityLimited = false;
		for (MemberSnapshot member : offense)
		{
			if (state._raidClaims.containsKey(member.ref().profileId()))
			{
				continue;
			}
			final PhantomCombatMode mode = supportedMode(member);
			if (mode == null)
			{
				continue;
			}
			final boolean collector = state._collectorProfileId == 0;
			final StartResult started = startRaidClaim(state, context, member, collector);
			if (started.status() == StartStatus.REJECTED_CAPACITY)
			{
				capacityLimited = true;
			}
		}
		if (state._raidClaims.isEmpty())
		{
			return new EngagementAdvance(capacityLimited ? RuntimeStatus.INTERMEDIATE : RuntimeStatus.NO_CONTROLLABLE_OFFENSE, false, false, capacityLimited ? "raid.engagement.combat_capacity" : "raid.engagement.no_supported_session");
		}
		return new EngagementAdvance(RuntimeStatus.INTERMEDIATE, false, false, "raid.engagement.fighting");
	}

	private StartResult startRaidClaim(RuntimeAttempt state, EngagementContext context, MemberSnapshot member, boolean collector)
	{
		final var request = new PhantomRaidCombatRequest(member.ref().profileId(), context.target().objectId(), context.target().npcId(), context.target().instanceId(), context.profile().contentKind(), context.profile().npcKind(), context.attemptAuthorityHash(), supportedMode(member), true, collector, context.maximumActorLevel(), COMBAT_TIMEOUT_MILLIS, context.token(), 0, 0, state._deathAuthority);
		final StartResult started = _combat.startRaidSession(request);
		if (started.accepted() && started.session() != null)
		{
			if (collector) { state._collectorProfileId = member.ref().profileId(); }
			state._raidClaims.put(member.ref().profileId(), new RaidClaim(member.ref().profileId(), started.session().generation(), collector));
		}
		return started;
	}

	private boolean pollRaidSessions(RuntimeAttempt state, EngagementContext context)
	{
		boolean targetLost = false;
		for (RaidClaim claim : new ArrayList<>(state._raidClaims.values()))
		{
			final var terminal = _combat.consumeRaidTerminal(claim.profileId(), claim.generation(), context.target().objectId(), context.target().npcId(), context.target().instanceId(), context.attemptAuthorityHash());
			if (terminal.isPresent())
			{
				final PhantomCombatResult result = terminal.orElseThrow().result();
				targetLost |= result == PhantomCombatResult.TARGET_LOST;
				if (claim.collector() && result.victory())
				{
					state._collectorTerminal = result == PhantomCombatResult.VICTORY || result == PhantomCombatResult.VICTORY_LOOTED;
				}
				else if (claim.collector())
				{
					state._collectorProfileId = 0;
				}
			}
			else if (_combat.matchesRaidSession(claim.profileId(), claim.generation(), context.target().objectId(), context.target().npcId(), context.target().instanceId(), context.attemptAuthorityHash()))
			{
				continue;
			}
			else
			{
				targetLost = true;
			}
			state._raidClaims.remove(claim.profileId());
		}
		return targetLost;
	}

	private static int collectorOrder(MemberSnapshot member)
	{
		return usableCapability(member, "combat.tank", 1).isPresent() ? 0 : supportedMode(member) == PhantomCombatMode.RANGED_PHYSICAL ? 2 : 1;
	}

	@Override
	public synchronized RetreatAdvance advanceRetreat(RetreatContext context, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		if (_stopping) { return new RetreatAdvance(RuntimeStatus.INVALID, "raid.retreat.stopping"); }
		final RuntimeAttempt state = state(context.attemptAuthorityHash());
		if (!cancelActions(state)) { return new RetreatAdvance(RuntimeStatus.INTERMEDIATE, "raid.retreat.native_cleanup_pending"); }
		final boolean recallsSettled = settleRecalls(state);
		if (force == null || !context.ready().structuralHash().equals(PhantomRaidAssemblyService.structuralHash(force)))
		{
			return recallsSettled ? new RetreatAdvance(RuntimeStatus.INVALID, "raid.retreat.exact_force_unavailable") : new RetreatAdvance(RuntimeStatus.INTERMEDIATE, "raid.retreat.native_recall_pending");
		}
		final boolean deadlineExpired = _logicalClock.getAsLong() >= context.logicalDeadlineNanos();
		final Map<MemberRef, MemberSnapshot> snapshots = snapshots(force);
		final long forecastDeadline = System.nanoTime() + RETREAT_FORECAST_NANOS;
		boolean complete = true;
		for (PartySnapshot party : force.parties())
		{
			final String groupId = PhantomPartyModel.sha256("raid.attempt.retreat|" + context.attemptAuthorityHash() + '|' + party.leader().stableKey());
			final RouteProgress progress = state._retreatRoutes.computeIfAbsent(groupId, ignored -> new RouteProgress());
			if (progress._recall != null)
			{
				complete = false;
				continue;
			}
			final List<MemberRef> controlled = party.members().stream().filter(member -> member.kind() == MemberKind.PHANTOM).filter(member ->
			{
				final MemberSnapshot snapshot = snapshots.get(member);
				return snapshot != null && !snapshot.dead() && !progress._recalledMembers.contains(member.characterObjectId());
			}).sorted(Comparator.comparing(MemberRef::stableKey)).toList();
			if (controlled.isEmpty())
			{
				continue;
			}
			if (deadlineExpired)
			{
				return recallsSettled ? new RetreatAdvance(RuntimeStatus.INVALID, "raid.retreat.arrival_unconfirmed") : new RetreatAdvance(RuntimeStatus.INTERMEDIATE, "raid.retreat.native_recall_pending");
			}
			if (!progress._recallConsidered)
			{
				progress._recallConsidered = true;
				if (controlled.size() == party.members().size())
				{
					progress._recall = startRetreatRecall(context, party, snapshots, groupId, forecastDeadline);
					if (progress._recall != null)
					{
						complete = false;
						continue;
					}
				}
			}
			final PhantomNavigationPoint destination;
			if (context.registration() != null)
			{
				destination = context.registration().adapter().safeRetreatPoint(context.instanceId()).orElse(null);
			}
			else
			{
				destination = context.ready().slots().stream().filter(slot -> slot.partyLeader().equals(party.leader())).map(PartySlot::point).findFirst().orElse(null);
			}
			if (destination == null)
			{
				return new RetreatAdvance(RuntimeStatus.INVALID, "raid.retreat.destination_missing");
			}
			final MemberRef routeLeader = controlled.getFirst();
			final MemberSnapshot leaderSnapshot = snapshots.get(routeLeader);
			if ((leaderSnapshot == null) || controlled.stream().anyMatch(member -> snapshots.get(member).instanceId() != destination.instanceId()))
			{
				return new RetreatAdvance(RuntimeStatus.INVALID, "raid.retreat.instance_mismatch");
			}
			if (progress._complete && controlled.stream().map(snapshots::get).anyMatch(member -> !atRetreatPoint(member, progress._manifest.waypoints().getLast(), progress._manifest.regroupRadius())))
			{
				progress._requested = false;
				progress._complete = false;
				progress._manifest = null;
			}
			final RuntimeStatus route = advanceRoute(groupId, progress, routeLeader, controlled, snapshots, destination, new PhantomDomainRef("raid.retreat", context.profile().contentId()), context.logicalDeadlineNanos(), context.token());
			if (route == RuntimeStatus.INVALID)
			{
				return new RetreatAdvance(RuntimeStatus.INVALID, "raid.retreat.route_failed");
			}
			complete &= route == RuntimeStatus.COMPLETE;
		}
		return new RetreatAdvance(complete ? RuntimeStatus.COMPLETE : RuntimeStatus.INTERMEDIATE, complete ? "raid.retreat.complete" : "raid.retreat.routing");
	}

	private RetreatRecall startRetreatRecall(RetreatContext context, PartySnapshot party, Map<MemberRef, MemberSnapshot> snapshots, String groupId, long forecastDeadline)
	{
		if (_party == null || context.registration() != null || context.instanceId() != 0 || context.token().isCancelled()
			|| party.members().size() < 2 || System.nanoTime() >= forecastDeadline)
		{
			return null;
		}
		final Map<MemberRef, Long> epochs = new LinkedHashMap<>();
		final List<MemberSnapshot> endangered = new ArrayList<>();
		int dangerMillis = (int) Math.min(5001L, TimeUnit.NANOSECONDS.toMillis(context.logicalDeadlineNanos() - _logicalClock.getAsLong()));
		for (MemberRef member : party.members())
		{
			final MemberSnapshot snapshot = snapshots.get(member);
			if (System.nanoTime() >= forecastDeadline || snapshot.instanceId() != 0 || snapshot.moving() || snapshot.casting()
				|| snapshot.attacking() || _combat.hasClaim(member.profileId())) { return null; }
			final Player player = World.getInstance().getPlayer(member.characterObjectId());
			if (player == null || player.hasPendingOwnedStore() || player.isInStoreMode() || !player.recentPlayerAttackers(1).isEmpty()) { return null; }
			final long epoch = _party.materializationEpoch(member);
			if (epoch <= 0) { return null; }
			epochs.put(member, epoch);
			if (snapshot.attackerObjectIds().isEmpty()) { continue; }
			final var horizon = _party.supportDangerMillis(snapshot, forecastDeadline);
			if (horizon.isEmpty()) { return null; }
			if (horizon.getAsInt() <= 5000)
			{
				endangered.add(snapshot);
				dangerMillis = Math.min(dangerMillis, horizon.getAsInt());
			}
		}
		if (endangered.size() < 2 || System.nanoTime() >= forecastDeadline) { return null; }
		final int recallMillis = _party.previewLearnedRecallMillis(party, forecastDeadline).orElse(Integer.MAX_VALUE);
		if (recallMillis >= dangerMillis) { return null; }
		boolean allWalkFaster = true;
		for (MemberSnapshot member : endangered)
		{
			if (System.nanoTime() >= forecastDeadline) { return null; }
			final int walkMillis = _party.previewPartyRetreatWalk(member, forecastDeadline).map(walk -> walk.settlementMillis(_combat.pulseIntervalMillis())).orElse(Integer.MAX_VALUE);
			allWalkFaster &= walkMillis <= recallMillis;
		}
		if (allWalkFaster || System.nanoTime() >= forecastDeadline) { return null; }

		final long forecastStart = forecastDeadline - RETREAT_FORECAST_NANOS;
		final long expires = _logicalClock.getAsLong() + TimeUnit.MILLISECONDS.toNanos(dangerMillis);
		final List<ExternalActionLease> actions = new ArrayList<>(party.members().size());
		boolean retained = false;
		try
		{
			for (MemberRef member : party.members())
			{
				final var lease = _combat.acquireExternalAction(new ExternalActionRequest(member.profileId(),
					ExternalActionKind.PARTY_RETREAT, "raid.retreat.recall." + groupId, expires, context.token())).lease();
				if (lease == null) { return null; }
				actions.add(lease);
				final var actor = lease.actorSnapshot();
				if (actor == null || actor.objectId() != member.characterObjectId() || actor.instanceId() != 0
					|| actor.dead() || actor.alikeDead() || actor.moving() || actor.casting() || actor.attacking()) { return null; }
			}
			final var claims = List.copyOf(actions);
			final int remaining = dangerMillis - (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - forecastStart);
			if (remaining <= recallMillis) { return null; }
			final var attempt = _party.startLearnedRecall(party, Map.copyOf(epochs), remaining,
				() -> recallAuthorityCurrent(party, claims));
			if (attempt == null) { return null; }
			retained = true;
			return new RetreatRecall(attempt, claims);
		}
		finally
		{
			if (!retained) { actions.forEach(ExternalActionLease::complete); }
		}
	}

	private boolean recallAuthorityCurrent(PartySnapshot party, List<ExternalActionLease> actions)
	{
		final long now = _logicalClock.getAsLong();
		return _party.partyDefenseRosterCurrent(party) && actions.stream().allMatch(action -> action.partyRetreatCurrent(now))
			&& party.members().stream().allMatch(member ->
			{
				final Player player = World.getInstance().getPlayer(member.characterObjectId());
				return player != null && player.getInstanceId() == 0 && !player.hasPendingOwnedStore() && !player.isInStoreMode();
			});
	}

	private static boolean settleRecalls(RuntimeAttempt state)
	{
		boolean settled = true;
		for (RouteProgress progress : state._retreatRoutes.values())
		{
			final RetreatRecall recall = progress._recall;
			if (recall == null) { continue; }
			if (recall.attempt().status() == PhantomLearnedEscape.Status.PENDING)
			{
				settled = false;
				continue;
			}
			for (var arrival : recall.attempt().receipt().arrivals())
			{
				final Player player = World.getInstance().getPlayer(arrival.objectId());
				final var owner = player == null ? null : player.getNativeWorkOwner();
				if (owner != null && owner.epoch() == arrival.epoch() && !player.isTeleporting()
					&& player.isInsideZone(ZoneId.PEACE) && arrival.after().equals(PhantomNativeTravelActions.point(player)))
				{
					progress._recalledMembers.add(arrival.objectId());
				}
			}
			recall.actions().forEach(ExternalActionLease::complete);
			progress._recall = null;
		}
		return settled;
	}

	private static boolean atRetreatPoint(MemberSnapshot member, PhantomNavigationPoint point, int radius)
	{
		return Math.hypot(Math.hypot((double) member.x() - point.x(), (double) member.y() - point.y()), (double) member.z() - point.z()) <= radius;
	}

	@Override
	public synchronized void cancel(String attemptAuthorityHash)
	{
		final RuntimeAttempt state = _attempts.get(attemptAuthorityHash);
		if (state != null)
		{
			state._cancelled = true;
			closeDeathWitness(state);
			if (closeActions(state)) { _attempts.remove(attemptAuthorityHash); }
		}
	}

	@Override
	public synchronized void complete(String attemptAuthorityHash)
	{
		cancel(attemptAuthorityHash);
	}

	@Override
	public synchronized void settleClosed()
	{
		reapCancelledAttempts();
	}

	@Override
	public synchronized boolean settlementPending(String attemptAuthorityHash)
	{
		return _attempts.containsKey(attemptAuthorityHash);
	}

	@Override
	public synchronized void beginStop()
	{
		if (_stopping) { return; }
		_stopping = true;
		for (String authority : List.copyOf(_attempts.keySet()))
		{
			cancel(authority);
		}
	}

	@Override
	public synchronized boolean finishStop()
	{
		if (!_stopping) { return false; }
		reapCancelledAttempts();
		return _attempts.isEmpty();
	}

	private RuntimeAttempt state(String authority)
	{
		reapCancelledAttempts();
		RuntimeAttempt state = _attempts.get(authority);
		if (state == null)
		{
			if (_attempts.size() >= PhantomRaidAttemptService.MAXIMUM_LIVE_ATTEMPTS)
			{
				throw new IllegalStateException("Raid attempt runtime capacity exceeded.");
			}
			state = new RuntimeAttempt();
			state._authorityHash = authority;
			_attempts.put(authority, state);
		}
		return state;
	}

	private void reapCancelledAttempts()
	{
		_attempts.values().removeIf(attempt -> attempt._cancelled && closeActions(attempt));
	}

	private boolean closeActions(RuntimeAttempt state)
	{
		final boolean actionsSettled = cancelActions(state);
		final boolean recallsSettled = settleRecalls(state);
		cancelRoutes(state);
		return actionsSettled && recallsSettled;
	}

	private RuntimeStatus reserveProviders(RuntimeAttempt state, PhantomRaidEncounterProfile profile, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		for (var requirement : profile.requiredCapabilities())
		{
			final long providers = force.members().stream().filter(member -> !member.dead()).filter(member -> usableCapability(member, requirement.capabilityKey(), requirement.minimumRank()).isPresent()).count();
			if (providers < requirement.minimumCount())
			{
				state._providers.clear();
				return RuntimeStatus.PROVIDER_UNAVAILABLE;
			}
		}
		final Map<String, Set<Long>> selected = new LinkedHashMap<>();
		for (var requirement : profile.requiredCapabilities().stream().filter(requirement -> SUPPORT_CAPABILITIES.contains(requirement.capabilityKey())).toList())
		{
			final Comparator<MemberSnapshot> currentSupport = Comparator.<MemberSnapshot, Boolean>comparing(member -> !state._supportLeases.containsKey(member.ref().profileId()))
				.thenComparing(member -> !usableCapability(member, requirement.capabilityKey(), requirement.minimumRank()).orElseThrow().readyNow())
				.thenComparing(Comparator.comparingInt(MemberSnapshot::mpPercent).reversed())
				.thenComparing(member -> member.ref().stableKey());
			final List<MemberSnapshot> candidates = force.members().stream().filter(member -> member.ref().kind() == MemberKind.PHANTOM && !member.dead())
				.filter(member -> usableCapability(member, requirement.capabilityKey(), requirement.minimumRank()).isPresent()).sorted(currentSupport).toList();
			selected.put(requirement.capabilityKey(), candidates.stream().limit(requirement.minimumCount()).map(member -> member.ref().profileId()).collect(Collectors.toCollection(LinkedHashSet::new)));
		}
		for (String capabilityKey : MAINTENANCE_CAPABILITIES.stream().sorted().toList())
		{
			final List<MemberSnapshot> candidates = force.members().stream().filter(member -> (member.ref().kind() == MemberKind.PHANTOM) && !member.dead()).filter(member -> maintenanceCoverage(member, capabilityKey) > 0).sorted(Comparator.<MemberSnapshot>comparingInt(member -> maintenanceCoverage(member, capabilityKey)).reversed().thenComparing(member -> member.ref().stableKey())).toList();
			if (!candidates.isEmpty())
			{
				selected.computeIfAbsent(capabilityKey, _ -> new LinkedHashSet<>()).add(candidates.getFirst().ref().profileId());
			}
		}
		state._providers.clear();
		state._providers.putAll(selected);
		return RuntimeStatus.INTERMEDIATE;
	}

	private RuntimeStatus advanceSupport(RuntimeAttempt state, PhantomRaidEncounterProfile profile, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force, long deadline, org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token)
	{
		state._maintenancePending = false;
		settleSupport(state);
		final long now = _logicalClock.getAsLong();
		if (now >= deadline) { return RuntimeStatus.INVALID; }
		final long supportBudget = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(COMBAT_TIMEOUT_MILLIS);
		final long supportDeadline = now > Long.MAX_VALUE - supportBudget ? Long.MAX_VALUE : now + supportBudget;
		final Map<MemberRef, MemberSnapshot> snapshots = snapshots(force);
		final Set<MemberRef> assignedMembers = new LinkedHashSet<>();
		for (PartySnapshot party : force.parties())
		{
			final Map<MemberRef, MemberSnapshot> partySnapshots = exactPartySnapshots(party, snapshots, assignedMembers);
			if (partySnapshots == null)
			{
				return RuntimeStatus.INVALID;
			}
			for (TacticalDirective directive : _tactics.plan(party.leader(), party.members(), partySnapshots, directive -> supportDirective(directive.kind()) && assignedSupport(state, directive) && !state._supportLeases.containsKey(directive.actor().profileId())))
			{
				if (!supportDirective(directive.kind()) || !assignedSupport(state, directive))
				{
					continue;
				}
				if (directive.kind() == DirectiveKind.PARTY_SUPPORT) { state._maintenancePending = true; state._preparingMaintenance = true; }
				if (state._supportLeases.containsKey(directive.actor().profileId())) { continue; }
				final String operation = "raid.support." + directive.actor().profileId() + '.' + profile.contentId();
				_tactics.dispatch(directive, operation, supportDeadline, token).ifPresent(lease -> state._supportLeases.put(directive.actor().profileId(), lease));
			}
		}
		return assignedMembers.size() == snapshots.size() ? RuntimeStatus.INTERMEDIATE : RuntimeStatus.INVALID;
	}

	private static boolean assignedSupport(RuntimeAttempt state, TacticalDirective directive)
	{
		if (state._providers.getOrDefault(directive.capabilityKey(), Set.of()).contains(directive.actor().profileId())) { return true; }
		if (MAINTENANCE_CAPABILITIES.contains(directive.capabilityKey())) { return false; }
		// Reservation excludes offense; each alternate support action is still revalidated by native tactics.
		return SUPPORT_CAPABILITIES.contains(directive.capabilityKey()) && SUPPORT_CAPABILITIES.stream().anyMatch(key -> state._providers.getOrDefault(key, Set.of()).contains(directive.actor().profileId()));
	}

	private RuntimeStatus advanceMechanicCombat(RuntimeAttempt state, MechanicContext context, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force, List<Integer> attackers)
	{
		return advanceThreatCombat(state, context.token(), force, attackers, null);
	}

	private RuntimeStatus advanceThreatCombat(RuntimeAttempt state, org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force, List<Integer> attackers, EngagementContext engagement)
	{
		final boolean focus = engagement != null;
		final List<MemberSnapshot> offense = offenseMembers(state, force).stream().filter(member -> !state._raidClaims.containsKey(member.ref().profileId())).toList();
		if (offense.isEmpty())
		{
			return RuntimeStatus.NO_CONTROLLABLE_OFFENSE;
		}
		boolean capacityLimited = false;
		int attackerIndex = 0;
		if (focus && engagement.profile().contentKind() == ContentKind.RAID)
		{
			state._focusedAttackerObjectId = PhantomRaidThreatFocus.focus(state._focusedAttackerObjectId, attackers);
		}
		else if (focus && !attackers.isEmpty() && !attackers.contains(state._focusedAttackerObjectId))
		{
			state._focusedAttackerObjectId = attackers.getFirst();
		}
		for (MemberSnapshot member : offense)
		{
			if (state._mechanicClaims.containsKey(member.ref().profileId()) || attackers.isEmpty() || (!focus && attackerIndex >= attackers.size()))
			{
				continue;
			}
			final PhantomCombatMode mode = supportedMode(member);
			if (mode == null)
			{
				continue;
			}
			final int targetObjectId = focus ? state._focusedAttackerObjectId : attackers.get(attackerIndex++);
			PhantomRaidCombatRequest minionRequest = focus ? new PhantomRaidCombatRequest(member.ref().profileId(), targetObjectId, 0, engagement.target().instanceId(), engagement.profile().contentKind(), org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind.MONSTER, engagement.attemptAuthorityHash(), mode, true, false, engagement.maximumActorLevel(), COMBAT_TIMEOUT_MILLIS, token, engagement.target().objectId(), engagement.target().npcId()) : null;
			StartResult started = minionRequest == null ? null : _combat.startRaidSession(minionRequest);
			if (started == null || started.status() == StartStatus.REJECTED_TARGET)
			{
				minionRequest = null;
				started = _combat.startSession(new PhantomCombatRequest(member.ref().profileId(), targetObjectId, mode, true, false, COMBAT_TIMEOUT_MILLIS, token));
			}
			if (started.accepted() && (started.session() != null))
			{
				state._mechanicClaims.put(member.ref().profileId(), new MechanicClaim(member.ref().profileId(), started.session().generation(), targetObjectId, token, minionRequest));
			}
			else if (started.status() == StartStatus.REJECTED_CAPACITY)
			{
				capacityLimited = true;
			}
		}
		return !state._mechanicClaims.isEmpty() || capacityLimited ? RuntimeStatus.INTERMEDIATE : RuntimeStatus.NO_CONTROLLABLE_OFFENSE;
	}

	private boolean pollMechanicSessions(RuntimeAttempt state, org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token)
	{
		for (MechanicClaim claim : new ArrayList<>(state._mechanicClaims.values()))
		{
			if (!claim.matches(_combat))
			{
				if (!_combat.hasClaim(claim.profileId()))
				{
					state._mechanicClaims.remove(claim.profileId());
				}
				continue;
			}
			if (_combat.consumeTerminal(claim.profileId()).isPresent())
			{
				state._mechanicClaims.remove(claim.profileId());
			}
		}
		return !state._mechanicClaims.isEmpty();
	}

	private MemberSnapshot scout(RuntimeAttempt state, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		if (state._scoutProfileId > 0)
		{
			final MemberSnapshot current = force.members().stream().filter(member -> member.ref().profileId() == state._scoutProfileId).findFirst().orElse(null);
			if ((current != null) && !current.dead())
			{
				return current;
			}
		}
		final MemberSnapshot selected = offenseMembers(state, force).stream().findFirst().orElseGet(() -> force.members().stream().filter(member -> (member.ref().kind() == MemberKind.PHANTOM) && !member.dead()).sorted(Comparator.comparing(member -> member.ref().stableKey())).findFirst().orElse(null));
		if (selected != null)
		{
			state._scoutProfileId = selected.ref().profileId();
		}
		return selected;
	}

	private RuntimeStatus routeScout(RuntimeAttempt state, MechanicContext context, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force, MemberSnapshot scout, CandleEvidence candle)
	{
		if ((state._mechanicCandleObjectId != 0) && (state._mechanicCandleObjectId != candle.objectId()))
		{
			resetMechanicRoute(state);
		}
		state._mechanicCandleObjectId = candle.objectId();
		final Map<MemberRef, MemberSnapshot> snapshots = snapshots(force);
		final String groupId = PhantomPartyModel.sha256("raid.attempt.mechanic|" + context.attemptAuthorityHash());
		state._mechanicGroupId = groupId;
		return advanceRoute(groupId, state._mechanicRoute, scout.ref(), List.of(scout.ref()), snapshots, candle.point(), new PhantomDomainRef("raid.candle", Integer.toString(candle.objectId())), context.logicalDeadlineNanos(), context.token());
	}

	private RuntimeStatus advanceRoute(String groupId, RouteProgress progress, MemberRef leader, List<MemberRef> roster, Map<MemberRef, MemberSnapshot> snapshots, PhantomNavigationPoint destination, PhantomDomainRef destinationRef, long deadline, org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token)
	{
		if (progress._complete)
		{
			return RuntimeStatus.COMPLETE;
		}
		final long now = _logicalClock.getAsLong();
		if (progress._manifest == null)
		{
			if (!progress._requested)
			{
				progress._generation++;
				final RouteAttempt requested = _routes.request(groupId, progress._generation, snapshots.get(leader), destinationRef, destination, _topologyHash.get(), now, deadline);
				progress._requested = true;
				if (requested.status() == AttemptStatus.READY)
				{
					progress._manifest = requested.route();
				}
				else if ((requested.status() != AttemptStatus.PENDING) && (requested.status() != AttemptStatus.NONE))
				{
					return RuntimeStatus.INVALID;
				}
			}
			if (progress._manifest == null)
			{
				final RouteAttempt polled = _routes.poll(groupId);
				if (polled.status() == AttemptStatus.READY)
				{
					progress._manifest = polled.route();
				}
				else if ((polled.status() != AttemptStatus.PENDING) && (polled.status() != AttemptStatus.NONE))
				{
					return RuntimeStatus.INVALID;
				}
			}
		}
		if (progress._manifest == null)
		{
			return RuntimeStatus.INTERMEDIATE;
		}
		final var advanced = _routes.advance(groupId, progress._manifest, leader, roster, snapshots, 2 + (roster.size() * 2), now, _topologyHash.get(), token);
		progress._manifest = advanced.route();
		if (progress._manifest.status() == RouteStatus.ARRIVED)
		{
			_routes.cancel(groupId);
			progress._complete = true;
			return RuntimeStatus.COMPLETE;
		}
		return progress._manifest.status() == RouteStatus.FAILED ? RuntimeStatus.INVALID : RuntimeStatus.INTERMEDIATE;
	}

	private List<MemberSnapshot> offenseMembers(RuntimeAttempt state, org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		final Set<Long> reserved = state._providers.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
		return force.members().stream().filter(member -> (member.ref().kind() == MemberKind.PHANTOM) && !member.dead() && !reserved.contains(member.ref().profileId()) && (supportedMode(member) != null)).sorted(Comparator.comparing(member -> member.ref().stableKey())).toList();
	}

	private static Optional<MemberCapability> usableCapability(MemberSnapshot member, String capabilityKey, int minimumRank)
	{
		return member.capabilities().stream().filter(capability -> capability.capabilityKey().equals(capabilityKey) && (capability.rank() >= minimumRank) && capability.intrinsic() && capability.learned() && (capability.actionSkillId() > 0) && (capability.actionSkillLevel() > 0))
			.min(Comparator.comparing(MemberCapability::readyNow).reversed().thenComparing(Comparator.comparingInt(MemberCapability::rank).reversed()).thenComparing(MemberCapability::identity));
	}

	private static int maintenanceCoverage(MemberSnapshot member, String key)
	{
		return (int) member.capabilities().stream().filter(capability -> capability.capabilityKey().equals(key) && capability.intrinsic() && capability.learned() && capability.rank() > 0 && capability.actionSkillId() > 0 && capability.actionSkillLevel() > 0 && Set.of("SINGLE_TARGET", "ALLY", "PARTY", "PARTY_MEMBER").contains(capability.targetScope())).map(MemberCapability::actionSkillId).distinct().count();
	}

	private static PhantomCombatMode supportedMode(MemberSnapshot member)
	{
		return List.of(PhantomCombatMode.RANGED_MAGIC, PhantomCombatMode.RANGED_PHYSICAL, PhantomCombatMode.MELEE_PHYSICAL).stream().filter(mode -> usableCapability(member, mode.capabilityKey(), 1).isPresent()).findFirst().orElseGet(() -> usableCapability(member, "combat.tank", 1).isPresent() ? PhantomCombatMode.MELEE_PHYSICAL : null);
	}

	private static boolean supportDirective(DirectiveKind kind)
	{
		return (kind == DirectiveKind.HEAL_MEMBER) || (kind == DirectiveKind.RESURRECT_MEMBER) || (kind == DirectiveKind.RECHARGE_MEMBER) || (kind == DirectiveKind.PARTY_SUPPORT);
	}

	private static Map<MemberRef, MemberSnapshot> snapshots(org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		return force.members().stream().collect(Collectors.toMap(MemberSnapshot::ref, value -> value));
	}

	private static Map<MemberRef, MemberSnapshot> exactPartySnapshots(PartySnapshot party, Map<MemberRef, MemberSnapshot> forceSnapshots, Set<MemberRef> assignedMembers)
	{
		if ((party.members().size() > 9) || (party.members().size() != new LinkedHashSet<>(party.members()).size()))
		{
			return null;
		}
		final Map<MemberRef, MemberSnapshot> result = new LinkedHashMap<>();
		for (MemberRef member : party.members())
		{
			final MemberSnapshot snapshot = forceSnapshots.get(member);
			if ((snapshot == null) || !snapshot.ref().equals(member) || !assignedMembers.add(member))
			{
				return null;
			}
			result.put(member, snapshot);
		}
		return result.size() == party.members().size() ? Map.copyOf(result) : null;
	}

	private static boolean nativeLootComplete(RuntimeAttempt state)
	{
		return state._raidClaims.isEmpty() && state._collectorTerminal;
	}

	private void resetMechanicRoute(RuntimeAttempt state)
	{
		if (state._mechanicGroupId != null)
		{
			_routes.cancel(state._mechanicGroupId);
		}
		state._mechanicGroupId = null;
		state._mechanicCandleObjectId = 0;
		state._mechanicRoute = new RouteProgress();
	}

	private boolean cancelActions(RuntimeAttempt state)
	{
		for (RaidClaim claim : new ArrayList<>(state._raidClaims.values()))
		{
			releaseRaidClaim(state, claim);
		}
		final boolean mechanicsClear = releaseMechanicClaims(state);
		final boolean supportClear = settleSupport(state);
		resetMechanicRoute(state);
		return state._raidClaims.isEmpty() && mechanicsClear && supportClear;
	}

	private void releaseRaidClaim(RuntimeAttempt state, RaidClaim claim)
	{
		_combat.requestRaidSessionRelease(claim.profileId(), claim.generation(), state._targetObjectId, state._targetNpcId, state._targetInstanceId, state._authorityHash);
		_combat.consumeRaidTerminal(claim.profileId(), claim.generation(), state._targetObjectId, state._targetNpcId, state._targetInstanceId, state._authorityHash);
		if (!_combat.matchesRaidSession(claim.profileId(), claim.generation(), state._targetObjectId, state._targetNpcId, state._targetInstanceId, state._authorityHash))
		{
			state._raidClaims.remove(claim.profileId());
			if (claim.collector()) { state._collectorProfileId = 0; }
		}
	}

	private boolean releaseMechanicClaims(RuntimeAttempt state)
	{
		for (MechanicClaim claim : new ArrayList<>(state._mechanicClaims.values()))
		{
			if (claim.raidRequest() != null)
			{
				_combat.requestRaidSessionRelease(claim.profileId(), claim.generation(), claim.targetObjectId(), 0, claim.raidRequest().targetInstanceId(), claim.raidRequest().attemptAuthorityHash());
				_combat.consumeRaidTerminal(claim.profileId(), claim.generation(), claim.targetObjectId(), 0, claim.raidRequest().targetInstanceId(), claim.raidRequest().attemptAuthorityHash());
			}
			else if (claim.matches(_combat))
			{
				if (!state._mechanicReleaseRequested) { _combat.cancel(claim.profileId()); }
				if (claim.matches(_combat)) { _combat.consumeTerminal(claim.profileId()); }
			}
			if (!claim.matches(_combat)) { state._mechanicClaims.remove(claim.profileId()); }
		}
		state._mechanicReleaseRequested = true;
		return state._mechanicClaims.isEmpty();
	}

	private boolean settleSupport(RuntimeAttempt state)
	{
		final long now = _logicalClock.getAsLong();
		state._supportLeases.values().removeIf(lease -> PhantomPartyTactics.releaseFinishedAction(lease, now));
		return state._supportLeases.isEmpty();
	}

	private static boolean playerInterference(org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot force)
	{
		final Set<Integer> members = force.members().stream().map(member -> member.ref().characterObjectId()).collect(Collectors.toSet());
		final World world = World.getInstance();
		for (MemberSnapshot member : force.members())
		{
			if (member.dead() || member.ref().kind() != MemberKind.PHANTOM) { continue; }
			final Player victim = world.getPlayer(member.ref().characterObjectId());
			if (victim == null || victim.getInstanceId() != member.instanceId()) { continue; }
			for (int attackerId : victim.recentPlayerAttackers(8))
			{
				if (members.contains(attackerId)) { continue; }
				final Player attacker = world.getPlayer(attackerId);
				if (attacker != null && !attacker.isDead() && attacker.getInstanceId() == victim.getInstanceId()) { return true; }
			}
		}
		return false;
	}

	private static void closeDeathWitness(RuntimeAttempt state)
	{
		if (state._death != null)
		{
			state._death.close();
			state._death = null;
		}
	}

	/** The native callback publishes immutable evidence without entering a raid or combat monitor. */
	private static final class NativeRaidDeath implements Supplier<DeathStatus>, AutoCloseable
	{
		private final Attackable _npc;
		private final PlayerNativeEvidence.Target _spawn;
		private final Map<Integer, DeathMember> _members;
		private final AbstractEventListener _deathListener;
		private final AbstractEventListener _killListener;
		private final AtomicReference<DeathStatus> _status = new AtomicReference<>(DeathStatus.PENDING);
		private volatile Player _killer;

		private NativeRaidDeath(Attackable npc, Map<Integer, DeathMember> members)
		{
			_npc = npc;
			_spawn = npc.getNativeEvidenceTarget();
			_members = Map.copyOf(members);
			synchronized (npc)
			{
				_deathListener = npc.addListener(new ConsumerEventListener(npc, EventType.ON_CREATURE_DEATH, (Consumer<OnCreatureDeath>) this::observeDeath, this));
				_killListener = npc.addListener(new ConsumerEventListener(npc, EventType.ON_ATTACKABLE_KILL, (Consumer<OnAttackableKill>) this::observeKill, this));
			}
		}

		private static NativeRaidDeath observe(PhantomRaidTargetEvidence expected, List<PartySnapshot> parties)
		{
			final World world = World.getInstance();
			if (!(world.findObject(expected.objectId()) instanceof Attackable npc) || npc.getId() != expected.npcId()
				|| npc.getInstanceId() != expected.instanceId() || npc.isDead()
				|| (expected.npcKind() == NpcKind.RAID_BOSS ? !(npc instanceof RaidBoss) : !(npc instanceof GrandBoss)))
			{
				return null;
			}
			final Map<Integer, DeathMember> members = new LinkedHashMap<>();
			for (PartySnapshot roster : parties)
			{
				for (MemberRef ref : roster.members())
				{
					final Player player = world.getPlayer(ref.characterObjectId());
					final Party party = player == null ? null : player.getParty();
					if (party != null && party.getLeaderObjectId() == roster.leader().characterObjectId())
					{
						members.put(ref.characterObjectId(), new DeathMember(player, party, party.getCommandChannel(), roster.leader().characterObjectId(), player.getNativeWorkOwner(), ref.kind() == MemberKind.PHANTOM));
					}
				}
			}
			return new NativeRaidDeath(npc, members);
		}

		private void observeDeath(OnCreatureDeath event)
		{
			if (_status.get() != DeathStatus.PENDING || event.getTarget() != _npc || !_spawn.equals(_npc.getNativeEvidenceTarget())) { return; }
			final Player killer = event.getAttacker() == null ? null : event.getAttacker().asPlayer();
			final DeathMember member = killer == null ? null : _members.get(killer.getObjectId());
			if (member != null && member.matches(killer, _spawn.instanceId()))
			{
				_killer = killer;
			}
			else
			{
				_status.compareAndSet(DeathStatus.PENDING, DeathStatus.REJECTED);
			}
		}

		private void observeKill(OnAttackableKill event)
		{
			if (_status.get() == DeathStatus.PENDING && event.getTarget() == _npc && _npc.isDead()
				&& _spawn.equals(_npc.getNativeEvidenceTarget()) && _killer != null && _killer == event.getAttacker())
			{
				_status.compareAndSet(DeathStatus.PENDING, DeathStatus.CONFIRMED);
			}
		}

		@Override
		public DeathStatus get()
		{
			return _spawn.equals(_npc.getNativeEvidenceTarget()) ? _status.get() : DeathStatus.REJECTED;
		}

		@Override
		public void close()
		{
			_status.set(DeathStatus.REJECTED);
			synchronized (_npc)
			{
				_deathListener.unregisterMe();
				_killListener.unregisterMe();
			}
		}
	}

	private record DeathMember(Player player, Party party, CommandChannel channel, int leaderObjectId, PlayerNativeWork.Owner owner, boolean managed)
	{
		private boolean matches(Player killer, int instanceId)
		{
			return killer == player && World.getInstance().getPlayer(killer.getObjectId()) == killer && killer.getInstanceId() == instanceId
				&& killer.getParty() == party && party.getMembers().contains(killer) && party.getLeaderObjectId() == leaderObjectId && party.getCommandChannel() == channel
				&& (!managed || (owner != null && killer.getNativeWorkOwner() == owner));
		}
	}

	private void cancelRoutes(RuntimeAttempt state)
	{
		for (var entry : state._retreatRoutes.entrySet())
		{
			if (entry.getValue()._requested)
			{
				_routes.cancel(entry.getKey());
				entry.getValue()._requested = false;
			}
		}
		state._retreatRoutes.values().removeIf(progress -> progress._recall == null);
	}

	private record RaidClaim(long profileId, long generation, boolean collector)
	{
	}

	private record MechanicClaim(long profileId, long generation, int targetObjectId, org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token, PhantomRaidCombatRequest raidRequest)
	{
		private boolean matches(PhantomCombatService combat)
		{
			return raidRequest == null ? combat.matchesOwnedSession(profileId, generation, targetObjectId, token) : combat.matchesRaidSession(profileId, generation, targetObjectId, 0, raidRequest.targetInstanceId(), raidRequest.attemptAuthorityHash());
		}
	}

	private static final class RouteProgress
	{
		private long _generation;
		private boolean _requested;
		private boolean _complete;
		private RouteManifest _manifest;
		private boolean _recallConsidered;
		private RetreatRecall _recall;
		private final Set<Integer> _recalledMembers = new LinkedHashSet<>();
	}

	private record RetreatRecall(PhantomLearnedEscape.Attempt attempt, List<ExternalActionLease> actions) { }

	private static final class RuntimeAttempt
	{
		private final Map<String, Set<Long>> _providers = new LinkedHashMap<>();
		private final Map<Long, ExternalActionLease> _supportLeases = new LinkedHashMap<>();
		private final Map<Long, RaidClaim> _raidClaims = new LinkedHashMap<>();
		private final Map<Long, MechanicClaim> _mechanicClaims = new LinkedHashMap<>();
		private final Map<String, RouteProgress> _retreatRoutes = new LinkedHashMap<>();
		private RouteProgress _mechanicRoute = new RouteProgress();
		private String _mechanicGroupId;
		private String _authorityHash = "";
		private long _scoutProfileId;
		private long _collectorProfileId;
		private long _supportPreparationStarted;
		private int _instanceId;
		private int _mechanicCandleObjectId;
		private int _focusedAttackerObjectId;
		private int _interactionRetries;
		private int _targetObjectId;
		private int _targetNpcId;
		private int _targetInstanceId;
		private volatile NativeRaidDeath _death;
		private final Supplier<DeathStatus> _deathAuthority = () ->
		{
			final NativeRaidDeath witness = _death;
			return witness == null ? DeathStatus.PENDING : witness.get();
		};
		private boolean _collectorTerminal;
		private boolean _cancelled;
		private boolean _mechanicReleaseRequested;
		private boolean _maintenancePending;
		private boolean _preparingMaintenance;
		private boolean _engagementStarted;
	}
}
