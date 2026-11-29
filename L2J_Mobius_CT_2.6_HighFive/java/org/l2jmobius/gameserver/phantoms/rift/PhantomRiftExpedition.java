/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.rift;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.DimensionalRiftManager;
import org.l2jmobius.gameserver.managers.ScriptManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.script.Quest;
import org.l2jmobius.gameserver.model.sevensigns.DimensionalRift.CombatRoom;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatRequest;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepContext;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult.Type;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRouteCoordinator.AttemptStatus;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberKind;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.RouteManifest;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.ActionLease;
import org.l2jmobius.gameserver.phantoms.raid.PhantomAutonomousRaid.GroupActivity;
import org.l2jmobius.gameserver.phantoms.rift.PhantomRiftModel.Status;

/** One consented native Rift session driven by the shared expedition Decision. */
public final class PhantomRiftExpedition implements GroupActivity
{
	private static final String ORACLE = "OracleTeleport";
	private static final String OWNER = "rift.expedition";
	private static final long APPROACH_NANOS = TimeUnit.SECONDS.toNanos(90);
	private record Member(MemberRef ref, Player actor, long epoch) { }
	private record Engagement(int target, long generation) { }

	private final PhantomRiftService preparation;
	private final PhantomPartyBackend party;
	private final PhantomMaterializationService materialization;
	private final PhantomPartyRouteCoordinator routes;
	private final PhantomCombatService combat;
	private final Supplier<String> topologyHash;
	private final MemberRef leader;
	private final List<Member> members;
	private final int tier;
	private final int level;
	private final Quest oracle;
	private final String identity;
	private final ReentrantLock turn = new ReentrantLock();
	private final Set<Long> sentToWaiting = new HashSet<>();
	private final Set<Long> returned = new HashSet<>();
	private final Map<Long, RouteManifest> paths = new HashMap<>();
	private final Set<Long> requestedPaths = new HashSet<>();
	private final Map<Long, Engagement> engagements = new HashMap<>();
	private volatile DimensionalRiftManager.ManagedEntry entry;
	private boolean entryAttempted;
	private volatile boolean returning;
	private volatile boolean closing;
	private volatile boolean changingRoom;
	private int wins;
	private long lastWonRoom = -1;
	private long deadline;

	private PhantomRiftExpedition(PhantomRiftService preparation, PhantomPartyBackend party, PhantomMaterializationService materialization,
		PhantomPartyRouteCoordinator routes, PhantomCombatService combat, Supplier<String> topologyHash, MemberRef leader,
		List<Member> members, int tier, int level, Quest oracle)
	{
		this.preparation = preparation;
		this.party = party;
		this.materialization = materialization;
		this.routes = routes;
		this.combat = combat;
		this.topologyHash = topologyHash;
		this.leader = leader;
		this.members = List.copyOf(members);
		this.tier = tier;
		this.level = level;
		this.oracle = oracle;
		identity = OWNER + "." + leader.profileId() + "." + System.nanoTime();
	}

	public static GroupActivity discover(PhantomRiftService preparation, PhantomPartyBackend party, PhantomMaterializationService materialization,
		PhantomPartyRouteCoordinator routes, PhantomCombatService combat, Supplier<String> topologyHash, MemberRef leader, List<MemberSnapshot> roster)
	{
		if (roster.size() < 2 || roster.size() > 9) { return null; }
		final var nativeParty = party.observe(leader).orElse(null);
		if (nativeParty == null || !nativeParty.leader().equals(leader) || !Set.copyOf(nativeParty.members()).equals(roster.stream().map(MemberSnapshot::ref).collect(java.util.stream.Collectors.toSet()))) { return null; }
		final var oracle = ScriptManager.getInstance().getScript(ORACLE);
		if (oracle == null || !oracle.getClass().getName().equals("ai.others.OracleTeleport.OracleTeleport")) { return null; }
		final var bindings = new ArrayList<Member>(roster.size());
		int level = 0;
		for (var snapshot : roster)
		{
			if (snapshot.ref().kind() != MemberKind.PHANTOM || snapshot.dead() || !snapshot.attackerObjectIds().isEmpty()) { return null; }
			final Player actor = World.getInstance().getPlayer(snapshot.ref().characterObjectId());
			final var owner = actor == null ? null : actor.getNativeWorkOwner();
			if (owner == null || !owner.isCurrent() || owner.sealed() || actor.isTeleporting()
				|| actor.getInstanceId() != 0 || actor.getLevel() < 20 || !waiting(actor) && oracleGate(actor) == null) { return null; }
			bindings.add(new Member(snapshot.ref(), actor, owner.epoch()));
			level += actor.getLevel();
		}
		level /= roster.size();
		final int tier = preparation.expeditionTier(leader.profileId(), level);
		return tier == 0 ? null : new PhantomRiftExpedition(preparation, party, materialization, routes, combat, topologyHash, leader, bindings, tier, level, oracle);
	}

	@Override public String contentId() { return "rift.tier." + tier; }
	@Override public int recommendedLevel() { return level; }
	@Override
	public long supportGeneration(long profileId)
	{
		final var held = entry;
		final var member = member(profileId);
		final var room = !closing && !returning && !changingRoom && held != null && member != null && current(member)
			? held.session().currentMemberRoom(member.actor()) : null;
		return room == null ? 0 : room.generation() + 1;
	}

	@Override
	public boolean ready(MemberSnapshot snapshot)
	{
		final var member = member(snapshot.ref().profileId());
		return member != null && current(member) && !snapshot.dead() && snapshot.hpPercent() >= 75 && snapshot.mpPercent() >= 40
			&& snapshot.attackerObjectIds().isEmpty() && (waiting(member.actor()) || oracleGate(member.actor()) != null);
	}

	private Member member(long profile)
	{
		return members.stream().filter(member -> member.ref().profileId() == profile).findFirst().orElse(null);
	}

	private static boolean current(Member member)
	{
		final var owner = member.actor().getNativeWorkOwner();
		return owner != null && owner.isCurrent() && owner.epoch() == member.epoch() && owner.player() == member.actor()
			&& World.getInstance().getPlayer(member.ref().characterObjectId()) == member.actor();
	}

	private static boolean waiting(Player actor)
	{
		return actor.getInstanceId() == 0 && !actor.isTeleporting()
			&& DimensionalRiftManager.getInstance().checkIfInPeaceZone(actor.getX(), actor.getY(), actor.getZ());
	}

	private static Npc oracleGate(Player actor)
	{
		return nearby(actor, 31494, 31507, true);
	}

	private static Npc nearby(Player actor, int first, int last, boolean interaction)
	{
		return World.getInstance().getVisibleObjects(actor, Npc.class).stream()
			.filter(npc -> npc.getId() >= first && npc.getId() <= last && npc.getInstanceId() == actor.getInstanceId()
				&& npc.isSpawned() && !npc.isAlikeDead() && (!interaction || npc.canInteract(actor)))
			.min(Comparator.comparingDouble((Npc npc) -> actor.calculateDistance3D(npc)).thenComparingInt(Npc::getObjectId)).orElse(null);
	}

	@Override
	public PhantomStepResult advance(PhantomStepContext context, BooleanSupplier currentOffer)
	{
		if (!turn.tryLock()) { return result(Type.REPLAN, "busy"); }
		try
		{
			final var member = member(context.profileId());
			if (closing || member == null || !current(member) || !currentOffer.getAsBoolean()) { return result(Type.FAIL_GOAL, "owner_changed"); }
			final long now = context.logicalNowNanos();
			if (deadline == 0) { deadline = now + APPROACH_NANOS; }
			if (!returning && entry != null && entry.party().getDimensionalRift() != entry.session())
			{
				beginReturn(now);
			}
			if (returning) { return advanceReturn(member, now, currentOffer); }
			if (entry == null)
			{
				return now >= deadline || entryAttempted ? result(Type.FAIL_GOAL, "entry_unavailable") : advanceEntry(member, now, currentOffer);
			}
			return advanceCombat(member, currentOffer);
		}
		finally { turn.unlock(); }
	}

	private PhantomStepResult advanceEntry(Member member, long now, BooleanSupplier currentOffer)
	{
		if (!waiting(member.actor()))
		{
			if (!sentToWaiting.contains(member.ref().profileId()) && !member.actor().isTeleporting())
			{
				final Npc gate = oracleGate(member.actor());
				if (gate == null) { return result(Type.FAIL_GOAL, "gate_missing"); }
				try (var lease = action(member))
				{
					if (lease != null)
					{
						final var state = oracle.getQuestState(member.actor(), false);
						if (state != null && state.isStarted()) { return result(Type.FAIL_GOAL, "oracle_already_owned"); }
						if (!"4.htm".equals(oracle.onTalk(gate, member.actor()))) { return result(Type.FAIL_GOAL, "oracle_refused"); }
						sentToWaiting.add(member.ref().profileId());
						oracle.onEvent("5.htm", gate, member.actor());
					}
				}
			}
			return result(Type.REPLAN, "waiting_room_pending");
		}
		if (!member.ref().equals(leader) || members.stream().anyMatch(peer -> !current(peer) || !waiting(peer.actor())))
		{
			return result(Type.REPLAN, "regrouping");
		}
		final int postId = 31487 + tier;
		final Npc post = nearby(member.actor(), postId, postId, false);
		if (post == null) { return result(Type.FAIL_GOAL, "post_missing"); }
		final var route = approach(member, post, now, currentOffer);
		if (route != null) { return route; }
		final var readiness = preparation.expeditionReadiness(leader.profileId(), tier);
		if (readiness.status() != Status.READY_TO_ENTER && readiness.status() != Status.NEEDS_TRAVEL
			|| !Set.copyOf(readiness.roster().members()).equals(members.stream().map(Member::ref).collect(java.util.stream.Collectors.toSet())))
		{
			return result(Type.FAIL_GOAL, "native_preflight_changed");
		}
		final var leases = new ArrayList<ActionLease>(members.size());
		try
		{
			for (var peer : members)
			{
				final var lease = action(peer);
				if (lease == null) { return result(Type.REPLAN, "member_lease_pending"); }
				leases.add(lease);
			}
			entryAttempted = true;
			entry = DimensionalRiftManager.getInstance().startManaged(member.actor(), (byte) tier, post,
				members.stream().map(Member::actor).toList(), () -> currentOffer.getAsBoolean() && leases.stream().allMatch(ActionLease::executionValid));
		}
		finally
		{
			for (int i = leases.size() - 1; i >= 0; i--) { leases.get(i).close(); }
		}
		return result(entry == null ? Type.FAIL_GOAL : Type.REPLAN, entry == null ? "native_entry_refused" : "native_entry_observed");
	}

	private PhantomStepResult advanceCombat(Member member, BooleanSupplier currentOffer)
	{
		final Player actor = member.actor();
		final long id = member.ref().profileId();
		final var session = entry.session();
		final CombatRoom room = session.currentMemberRoom(actor);
		final Engagement owned = engagements.get(id);
		if (owned != null)
		{
			if (room == null || owned.generation() != room.generation()) { combat.cancel(id); }
			if (!settleEngagement(member)) { return result(Type.REPLAN, "combat_pending"); }
		}
		if (room == null) { return result(Type.REPLAN, "room_arrival_pending"); }
		final boolean pressure = actor.getCurrentHp() < actor.getMaxHp() * 0.25 || actor.isMageClass() && actor.getCurrentMp() < actor.getMaxMp() * 0.12;
		final Npc guardian = member.ref().equals(leader) ? nearby(actor, 31865, 31865, true) : null;
		if (pressure)
		{
			if (guardian != null && engagements.isEmpty())
			{
				changeRoom(member, guardian, room, false);
			}
			return result(Type.REPLAN, "resource_retreat");
		}
		final var geo = GeoEngine.getInstance();
		final Monster target = World.getInstance().getVisibleObjects(actor, Monster.class).stream()
			.filter(npc -> npc.isSpawned() && !npc.isAlikeDead() && npc.getInstanceId() == 0 && actor.calculateDistance3D(npc) <= 1400)
			.sorted(Comparator.comparingDouble((Monster npc) -> actor.calculateDistance3D(npc)).thenComparingInt(Npc::getObjectId))
			.limit(12).filter(npc -> room.equals(session.currentCombatRoom(actor, npc)) && geo.canSeeTarget(actor, npc)).findFirst().orElse(null);
		if (target == null)
		{
			if (guardian != null && lastWonRoom == room.generation() && engagements.isEmpty())
			{
				changeRoom(member, guardian, room, true);
			}
			return result(Type.REPLAN, "native_room_timer");
		}
		final var request = new PhantomCombatRequest(id, target.getObjectId(), actor.isMageClass() ? PhantomCombatMode.RANGED_MAGIC : PhantomCombatMode.MELEE_PHYSICAL,
			true, true, 25_000, () -> closing || !currentOffer.getAsBoolean() || !current(member) || !room.equals(session.currentCombatRoom(actor, target)));
		final var started = combat.startContentSession(request, OWNER);
		if (started.status() == PhantomCombatService.StartStatus.ACCEPTED || started.status() == PhantomCombatService.StartStatus.IDEMPOTENT)
		{
			engagements.put(id, new Engagement(target.getObjectId(), room.generation()));
		}
		return result(Type.REPLAN, "combat_" + started.status().name().toLowerCase(java.util.Locale.ROOT));
	}

	private void changeRoom(Member member, Npc guardian, CombatRoom room, boolean jump)
	{
		changingRoom = true;
		try
		{
			if (members.stream().anyMatch(peer -> combat.hasClaim(peer.ref().profileId()))) { return; }
			try (var lease = action(member))
			{
				if (lease != null && members.stream().noneMatch(peer -> combat.hasClaim(peer.ref().profileId())))
				{
					entry.session().managedRoomAction(entry.party(), members.stream().map(Member::actor).toList(), member.actor(), guardian, room, jump);
				}
			}
		}
		finally { changingRoom = false; }
	}

	private boolean settleEngagement(Member member)
	{
		final long id = member.ref().profileId();
		final var owned = engagements.get(id);
		if (owned == null) { return !combat.hasClaim(id); }
		final var session = combat.find(id).orElse(null);
		if (session != null && combat.matchesContentSession(id, owned.target(), OWNER))
		{
			if (!session.result().terminal()) { return false; }
			final var terminal = combat.consumeTerminal(id).orElse(null);
			if (terminal == null) { return false; }
			if (terminal.result().victory()) { wins++; lastWonRoom = owned.generation(); }
		}
		if (combat.hasClaim(id)) { return false; }
		engagements.remove(id);
		return true;
	}

	private PhantomStepResult advanceReturn(Member member, long now, BooleanSupplier currentOffer)
	{
		if (!settleEngagement(member)) { return result(Type.REPLAN, "combat_settlement"); }
		if (now >= deadline) { return result(Type.FAIL_GOAL, "return_deadline"); }
		final Player actor = member.actor();
		final long id = member.ref().profileId();
		if (waiting(actor))
		{
			final Npc post = nearby(actor, 31488, 31493, false);
			if (post == null) { return result(Type.REPLAN, "return_post_missing"); }
			final var route = approach(member, post, now, currentOffer);
			if (route != null) { return route; }
			try (var lease = action(member))
			{
				if (lease != null) { oracle.onEvent("Return", post, actor); }
			}
			return result(Type.REPLAN, "return_issued");
		}
		if (!actor.isTeleporting() && !DimensionalRiftManager.getInstance().checkIfInRiftZone(actor.getX(), actor.getY(), actor.getZ(), false))
		{
			returned.add(id);
		}
		if (member.ref().equals(leader) && returned.size() == members.size())
		{
			return result(wins > 0 ? Type.COMPLETE_GOAL : Type.FAIL_GOAL, wins > 0 ? "native_combat_and_return_observed" : "no_native_victory");
		}
		return result(Type.REPLAN, "return_pending");
	}

	private void beginReturn(long now)
	{
		returning = true;
		deadline = now + APPROACH_NANOS;
		paths.clear();
		requestedPaths.clear();
	}

	private PhantomStepResult approach(Member member, Npc npc, long now, BooleanSupplier currentOffer)
	{
		final long id = member.ref().profileId();
		final String routeId = identity + "." + id + "." + (returning ? "return" : "entry");
		if (npc.canInteract(member.actor()))
		{
			routes.cancel(routeId);
			return null;
		}
		final var snapshot = party.memberSnapshot(member.ref()).orElse(null);
		if (snapshot == null || !currentOffer.getAsBoolean()) { return result(Type.FAIL_GOAL, "route_stale"); }
		var path = paths.get(id);
		if (path == null)
		{
			final var attempt = requestedPaths.add(id) ? routes.request(routeId, 1, snapshot,
				new PhantomDomainRef("rift.post", Integer.toString(npc.getId())),
				new PhantomNavigationPoint(npc.getX(), npc.getY(), npc.getZ(), npc.getInstanceId()), topologyHash.get(), now, deadline)
				: routes.poll(routeId);
			if (attempt.status() == AttemptStatus.PENDING || attempt.status() == AttemptStatus.NONE) { return result(Type.REPLAN, "route_pending"); }
			if (attempt.status() != AttemptStatus.READY) { return result(Type.FAIL_GOAL, "route_unavailable"); }
			path = attempt.route();
		}
		final var advanced = routes.advance(routeId, path, member.ref(), List.of(member.ref()), Map.of(member.ref(), snapshot), 4, now, topologyHash.get(),
			() -> closing && !returning || !currentOffer.getAsBoolean());
		paths.put(id, advanced.route());
		return result(Type.REPLAN, "native_post_approach");
	}

	private ActionLease action(Member member)
	{
		final var lease = materialization.tryAcquireAction(member.ref().profileId()).orElse(null);
		if (lease != null && (lease.player() != member.actor() || !current(member) || !lease.executionValid()))
		{
			lease.close();
			return null;
		}
		return lease;
	}

	@Override
	public boolean release(boolean stopping)
	{
		if (!turn.tryLock()) { return false; }
		try
		{
			closing = true;
			boolean settled = true;
			for (var member : members)
			{
				final long id = member.ref().profileId();
				routes.cancel(identity + "." + id + ".entry");
				if (engagements.containsKey(id)) { combat.cancel(id); }
				settled &= settleEngagement(member);
			}
			if (!settled || entry != null && !entry.session().settleManaged(entry.party(), members.stream().map(Member::actor).toList())
				|| members.stream().anyMatch(member -> current(member) && member.actor().isTeleporting())) { return false; }
			final long now = System.nanoTime();
			if (!returning && (entryAttempted || !sentToWaiting.isEmpty())) { beginReturn(now); }
			if (!stopping && returning && now < deadline)
			{
				for (var member : members)
				{
					if (!current(member) || member.actor().isAlikeDead() || !waiting(member.actor())) { continue; }
					if (entry == null && !sentToWaiting.contains(member.ref().profileId())) { continue; }
					advanceReturn(member, now, () -> true);
					return false;
				}
			}
			for (var member : members) { routes.cancel(identity + "." + member.ref().profileId() + ".return"); }
			if (!returning) { return true; }
			final var manager = DimensionalRiftManager.getInstance();
			return members.stream().noneMatch(member ->
			{
				if (!current(member) || entry == null && !sentToWaiting.contains(member.ref().profileId())) { return false; }
				final var actor = member.actor();
				return manager.checkIfInRiftZone(actor.getX(), actor.getY(), actor.getZ(), false) && !(stopping && waiting(actor));
			});
		}
		finally { turn.unlock(); }
	}

	private static PhantomStepResult result(Type type, String reason)
	{
		return PhantomStepResult.of(type, "dungeon.rift." + reason);
	}
}
