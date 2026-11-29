/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.questinstance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.managers.ScriptManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.instancezone.InstanceWorld;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.script.Quest;
import org.l2jmobius.gameserver.model.script.QuestState;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.ActionLease;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Content;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Operation;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Owner;
import org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Step;
import org.l2jmobius.gameserver.qol.PersonalInstanceAdmissionService.EntryGroup;
import org.l2jmobius.gameserver.qol.PersonalInstanceAdmissionService.ManagedKamaloka;

/** L2J implementation that never owns QuestState, class or Instance mutation. */
public final class L2jPhantomQuestInstanceBackend implements PhantomQuestInstanceBackend
{
	private static final int SPAWN_FACT_LIMIT = 8;
	private static final int ESTIMATE_LOCAL_DISTANCE = org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPolicy.productionDefaults().maximumLocalStraightDistance();
	private static final int KAMALOKA_TEMPLATE = 57;
	private static final int KAMALOKA_LEVEL = 23;
	private static final int KAMALOKA_LEVEL_DIFFERENCE = 5;
	private static final int KAMALOKA_MAX_PARTY = 6;
	private static final Map<Integer, List<Integer>> CAREER_GATEKEEPERS = Map.of(30320, List.of(0, 7), 30256, List.of(8, 15));
	private final PhantomMaterializationService _materialization;
	private final PhantomQuestInstanceCatalog _catalog;
	private final Supplier<PhantomGameKnowledgeQuery> _knowledge;
	private final Map<Long, String> _travelEvidence = new java.util.LinkedHashMap<>();
	private final Map<Long, org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.OwnedWalk> _issuedWalks = new java.util.LinkedHashMap<>();
	@Override public void cancelMove(long profileId)
	{
		final org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.OwnedWalk issued;
		synchronized (_issuedWalks) { issued = _issuedWalks.remove(profileId); }
		org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.cancelWalk(issued);
	}
	private java.util.function.ToLongBiFunction<Long, String> _avoidedCell = (_, _) -> Long.MIN_VALUE;
	@Override public void avoidCombatArea(java.util.function.ToLongBiFunction<Long, String> areas) { _avoidedCell = Objects.requireNonNull(areas); }

	public L2jPhantomQuestInstanceBackend(PhantomMaterializationService materialization, PhantomQuestInstanceCatalog catalog, Supplier<PhantomGameKnowledgeQuery> knowledge)
	{
		_materialization = Objects.requireNonNull(materialization, "materialization");
		_catalog = Objects.requireNonNull(catalog, "catalog");
		_knowledge = Objects.requireNonNull(knowledge, "knowledge");
	}

	@Override
	public Observation observe(long profileId, Content content)
	{
		if (!current(content))
		{
			return null;
		}
		final Optional<ActionLease> acquired = _materialization.tryAcquireAction(profileId);
		if (acquired.isEmpty())
		{
			return null;
		}
		try (ActionLease lease = acquired.orElseThrow())
		{
			return observe(lease.player(), content);
		}
	}

	@Override
	public org.l2jmobius.gameserver.phantoms.navigation.PhantomTravelStrategy.Options travelOptions(long profileId, Content content, long remainingMillis)
	{
		if (!current(content) || content.kind() != org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Kind.CLASS_PATH) { return null; }
		try (ActionLease lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null || _knowledge.get() == null) { return null; }
			final var legs = careerLegs();
			final var nativeOptions = org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.snapshot(lease.player(), legs, remainingMillis);
			return new org.l2jmobius.gameserver.phantoms.navigation.PhantomTravelStrategy.Options(nativeOptions.legs(), nativeOptions.speed(), nativeOptions.adena(), 0,
				nativeOptions.classIndex(), nativeOptions.level(), nativeOptions.epochMinute(), nativeOptions.gatekeeperAllowed(), "questinstance.no_return_scroll", null, 0, remainingMillis, nativeOptions.blockedEdges());
		}
	}

	private List<org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg> careerLegs()
	{
		final var legs = new ArrayList<org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg>();
		for (var entry : CAREER_GATEKEEPERS.entrySet())
		{
			final var source = _knowledge.get().spawnFacts(entry.getKey(), PageRequest.first(SPAWN_FACT_LIMIT)).values().stream()
				.filter(fact -> fact.instanceId() == 0 && fact.amount() > 0).sorted(Comparator.comparing(SpawnFact::stableKey)).findFirst().orElse(null);
			if (source == null) { continue; }
			for (int index : entry.getValue())
			{
				org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.observeNativeLeg(entry.getKey(), index, source.x(), source.y(), org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance().getHeight(source.x(), source.y(), source.z()))
					.filter(PhantomNativeTravelActions::available).ifPresent(legs::add);
			}
		}
		legs.sort(Comparator.comparing(org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg::id));
		return List.copyOf(legs);
	}

	/** A route estimate chooses a source; Navigation must still prove every leg before a native fee/action. */
	private static double travelDistance(Player player, SpawnFact target, List<org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg> legs)
	{
		double best = player.calculateDistance3D(target.x(), target.y(), target.z());
		final long minute = System.currentTimeMillis() / 60_000;
		for (var leg : legs)
		{
			final double ingress = player.calculateDistance3D(leg.sourceX(), leg.sourceY(), leg.sourceZ());
			final double egress = Math.hypot(Math.hypot((double) target.x() - leg.destinationX(), (double) target.y() - leg.destinationY()), (double) target.z() - leg.destinationZ());
			if (ingress <= ESTIMATE_LOCAL_DISTANCE && egress <= ESTIMATE_LOCAL_DISTANCE && org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.phantomFee(leg, player.getClassIndex(), player.getLevel(), minute) <= player.getAdena())
			{
				best = Math.min(best, ingress + egress + player.getMoveSpeed() * leg.travelMillis() / 1000.0);
			}
		}
		return best;
	}

	@Override
	public ActionResult gatekeeper(long profileId, Content content, org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg leg, String expectedFingerprint)
	{
		if (!current(content) || content.kind() != org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Kind.CLASS_PATH || leg == null
			|| !CAREER_GATEKEEPERS.getOrDefault(leg.teleporterNpcId(), List.of()).contains(leg.destinationIndex())) { return result(ActionStatus.REJECTED, null, "questinstance.gatekeeper.unsupported"); }
		try (ActionLease lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null) { return result(ActionStatus.UNAVAILABLE, null, "questinstance.actor.unavailable"); }
			final Player player = lease.player();
			final var before = observe(player, content);
			if (!before.fingerprint().equals(expectedFingerprint)) { return result(ActionStatus.STALE, before, "questinstance.gatekeeper.stale"); }
			if (player.hasPendingOwnedStore() || player.isChangingClass() || player.isTransformed() || player.isMounted()) { return result(ActionStatus.UNAVAILABLE, before, "questinstance.gatekeeper.busy"); }
			final var owner = player.getNativeWorkOwner();
			final long epoch = owner == null ? 0 : owner.epoch();
			final var receipt = org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.gatekeeper(player, leg);
			synchronized (_travelEvidence)
			{
				if (_travelEvidence.size() >= 128 && !_travelEvidence.containsKey(profileId)) { _travelEvidence.remove(_travelEvidence.keySet().iterator().next()); }
				_travelEvidence.put(profileId, "object=" + player.getObjectId() + ";epoch=" + epoch + ";npc=" + leg.teleporterNpcId() + ";index=" + leg.destinationIndex() + ";" + receipt);
			}
			final ActionStatus status = switch (receipt.status())
			{
				case ARRIVED -> ActionStatus.ISSUED;
				case UNAVAILABLE, INSUFFICIENT_RESOURCES -> ActionStatus.UNAVAILABLE;
				case NATIVE_REJECTED -> ActionStatus.REJECTED;
				case PAID_WITHOUT_ARRIVAL -> ActionStatus.FAILURE;
			};
			return result(status, observe(player, content), "questinstance.gatekeeper." + receipt.status().name().toLowerCase(java.util.Locale.ROOT));
		}
	}

	@Override public String travelEvidence(long profileId) { synchronized (_travelEvidence) { return _travelEvidence.getOrDefault(profileId, ""); } }
	@Override public void clearTravelEvidence() { synchronized (_travelEvidence) { _travelEvidence.clear(); } }

	@Override
	public List<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint> approaches(long profileId, Content content, Step step, Target target, double requiredDistance, int arrivalRadius)
	{
		if (!current(content)) { return List.of(); }
		if (content.kind() != org.l2jmobius.gameserver.phantoms.questinstance.PhantomQuestInstanceCatalog.Kind.CLASS_PATH) { return PhantomQuestInstanceBackend.super.approaches(profileId, content, step, target, requiredDistance, arrivalRadius); }
		final var geo = org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance();
		if (step.operation() == Operation.COMBAT)
		{
			return geo.hasGeo(target.x(), target.y()) ? List.of(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(target.x(), target.y(), geo.getHeight(target.x(), target.y(), target.z()), target.instanceId())) : List.of();
		}
		final double margin = Math.min(Npc.INTERACTION_DISTANCE, requiredDistance) - arrivalRadius - 16;
		if (margin < 0) { return List.of(); }
		try (ActionLease lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null) { return List.of(); }
			final List<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint> points = new ArrayList<>();
			for (int radius : new int[] {0, Math.min(64, (int) margin), Math.min(112, (int) margin)})
			{
				for (int direction = 0; direction < (radius == 0 ? 1 : 8); direction++)
				{
					final double angle = direction * Math.PI / 4;
					final int x = target.x() + (int) Math.round(radius * Math.cos(angle)), y = target.y() + (int) Math.round(radius * Math.sin(angle));
					if (!geo.hasGeo(x, y)) { continue; }
					final int z = geo.getHeight(x, y, target.z());
					if (Math.sqrt(Math.pow(x - target.x(), 2) + Math.pow(y - target.y(), 2) + Math.pow(z - target.z(), 2)) > margin) { continue; }
					final var point = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(x, y, z, target.instanceId());
					if (!points.contains(point)) { points.add(point); }
				}
			}
			points.sort(Comparator.comparingDouble((org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint point) -> lease.player().calculateDistance3D(point.x(), point.y(), point.z())).thenComparingInt(org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint::x).thenComparingInt(org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint::y));
			return List.copyOf(points);
		}
	}

	@Override
	public Target locate(long profileId, Content content, Step step)
	{
		if (!current(content) || !content.step(step.id()).filter(step::equals).isPresent())
		{
			return null;
		}
		final Optional<ActionLease> acquired = _materialization.tryAcquireAction(profileId);
		if (acquired.isEmpty())
		{
			return null;
		}
		try (ActionLease lease = acquired.orElseThrow())
		{
			final Player player = lease.player();
			final boolean careerCombat = content.kind() == PhantomQuestInstanceCatalog.Kind.CLASS_PATH && step.operation() == Operation.COMBAT;
			final long avoided = careerCombat ? _avoidedCell.applyAsLong(profileId, content.id()) : Long.MIN_VALUE;
			final var localMonsters = careerCombat ? World.getInstance().getVisibleObjectsInRange(player, Monster.class, 2000) : List.<Monster>of();
			final Npc nearby = World.getInstance().getVisibleObjects(player, Npc.class).stream()
				.filter(npc -> step.npcIds().contains(npc.getId()) && (npc.getInstanceId() == player.getInstanceId()) && npc.isSpawned() && !npc.isAlikeDead() && ((step.operation() != Operation.COMBAT) || (npc instanceof Monster)))
				.filter(npc -> nativeQuestTargetUsable(player, content, step, npc))
				.filter(npc -> !careerCombat || PhantomAutonomousCareer.cell(npc.getX(), npc.getY()) != avoided && combatAreaDanger(player, npc.getX(), npc.getY(), npc.getZ(), npc, localMonsters) < 10_000)
				.min(Comparator.comparingInt((Npc npc) -> careerCombat ? npc.getLevel() + combatAreaDanger(player, npc.getX(), npc.getY(), npc.getZ(), npc, localMonsters) : 0)
					.thenComparingDouble(npc -> player.calculateDistance3D(npc)).thenComparingInt(Npc::getObjectId)).orElse(null);
			if (nearby != null)
			{
				return target(player, nearby, content);
			}
			if (player.getInstanceId() != 0)
			{
				return null;
			}
			final PhantomGameKnowledgeQuery knowledge = _knowledge.get();
			if (knowledge == null)
			{
				return null;
			}
			final List<SpawnFact> facts = new ArrayList<>();
			for (int npcId : step.npcIds())
			{
				// Career combat needs the nearest supported source, not an arbitrary ordinal page.
				final List<SpawnFact> sources = (content.kind() == PhantomQuestInstanceCatalog.Kind.CLASS_PATH) && (step.operation() == Operation.COMBAT)
					? knowledge.snapshot().spawnFactsByNpc().getOrDefault(npcId, List.of())
					: knowledge.spawnFacts(npcId, PageRequest.first(SPAWN_FACT_LIMIT)).values();
				facts.addAll(sources.stream().filter(fact -> (fact.instanceId() == 0) && (fact.amount() > 0))
					.filter(fact -> !careerCombat || PhantomAutonomousCareer.cell(fact.x(), fact.y()) != avoided && combatAreaDanger(player, fact.x(), fact.y(), fact.z(), null, localMonsters) < 10_000).toList());
			}
			final var legs = careerCombat && PhantomNativeTravelActions.ordinary(player) ? careerLegs() : List.<org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.Leg>of();
			final SpawnFact fact = facts.stream().min(Comparator.comparingDouble((SpawnFact value) -> travelDistance(player, value, legs)).thenComparing(SpawnFact::stableKey)).orElse(null);
			return fact == null ? null : new Target(0, fact.npcId(), fact.x(), fact.y(), fact.z(), fact.instanceId(), player.calculateDistance3D(fact.x(), fact.y(), fact.z()), false);
		}
	}

	private static int combatAreaDanger(Player player, int x, int y, int z, Npc target, List<Monster> nearby)
	{
		int danger = 0;
		for (var other : nearby)
		{
			if (other == target || other.isAlikeDead() || other.getInstanceId() != player.getInstanceId() || Math.abs((long) other.getZ() - z) > 256) { continue; }
			final double distance = Math.hypot((long) other.getX() - x, (long) other.getY() - y);
			if (distance < Math.max(500, other.getAggroRange() + 100) && other.getLevel() > player.getLevel() + 5) { return 10_000; }
			if (distance < Math.max(300, other.getTemplate().getClanHelpRange()) && (other.isAggressive() || target != null && target.isInMyClan(other))) { danger += 2; }
		}
		return danger;
	}

	/** Read the audited quest's native per-monster eligibility; never repair its flags or quest state. */
	private static boolean nativeQuestTargetUsable(Player player, Content content, Step step, Npc npc)
	{
		return content.questId() != 401 || !"collect.spider".equals(step.id())
			|| npc.isScriptValue(0) || npc.isScriptValue(1) && npc.getVariables().getInt("lastAttacker", 0) == player.getObjectId();
	}

	@Override
	public List<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint> walkApproaches(long profileId, Content content, Step step, Target target, double requiredDistance, int arrivalRadius)
	{
		if (!current(content) || content.kind() != PhantomQuestInstanceCatalog.Kind.CLASS_PATH || target == null
			|| !content.step(step.id()).filter(step::equals).isPresent() || !step.npcIds().contains(target.npcId())) { return List.of(); }
		try (ActionLease lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null || lease.player().getInstanceId() != target.instanceId()) { return List.of(); }
			return PhantomNativeTravelActions.localWalkDestinations(PhantomNativeTravelActions.point(lease.player()),
				new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(target.x(), target.y(), target.z(), target.instanceId()));
		}
	}

	@Override
	public ActionResult invoke(long profileId, Content content, Step step, String expectedFingerprint)
	{
		if (!current(content) || !content.step(step.id()).filter(step::equals).isPresent() || ((step.operation() != Operation.EVENT) && (step.operation() != Operation.TALK)))
		{
			return result(ActionStatus.REJECTED, null, "questinstance.invoke.unsupported");
		}
		final Optional<ActionLease> acquired = _materialization.tryAcquireAction(profileId);
		if (acquired.isEmpty())
		{
			return result(ActionStatus.UNAVAILABLE, null, "questinstance.actor.unavailable");
		}
		try (ActionLease lease = acquired.orElseThrow())
		{
			final Player player = lease.player();
			final Observation before = observe(player, content);
			if (!before.fingerprint().equals(expectedFingerprint))
			{
				return result(ActionStatus.STALE, before, "questinstance.invoke.stale");
			}
			final Npc npc = World.getInstance().getVisibleObjects(player, Npc.class).stream()
				.filter(value -> step.npcIds().contains(value.getId()) && (value.getInstanceId() == player.getInstanceId()) && value.isSpawned() && !value.isAlikeDead() && value.canInteract(player))
				.min(Comparator.comparingDouble((Npc value) -> player.calculateDistance3D(value)).thenComparingInt(Npc::getObjectId)).orElse(null);
			if (npc == null)
			{
				return result(ActionStatus.UNAVAILABLE, before, "questinstance.npc.unavailable");
			}
			final Owner owner = content.owner(step.ownerRole()).orElse(null);
			final Quest script = owner == null ? null : exactOwner(owner);
			if (script == null)
			{
				return result(ActionStatus.REJECTED, before, "questinstance.owner.stale");
			}
			if (step.operation() == Operation.EVENT)
			{
				script.onEvent(step.event(), npc, player);
			}
			else
			{
				script.onTalk(npc, player);
			}
			final Observation after = observe(player, content);
			return result(before.fingerprint().equals(after.fingerprint()) ? ActionStatus.IDEMPOTENT : ActionStatus.ISSUED, after, "questinstance.invoke.observed");
		}
		catch (RuntimeException exception)
		{
			return result(ActionStatus.FAILURE, null, "questinstance.invoke.failure");
		}
	}

	record ExpeditionMember(long profileId, int objectId, long epoch) { }

	record KamalokaEntry(boolean attempted, InstanceWorld world) { }

	ExpeditionMember readyKamalokaMember(Content content, MemberSnapshot member)
	{
		final Player actor = World.getInstance().getPlayer(member.ref().characterObjectId());
		if (actor == null || member.dead() || member.hpPercent() < 80 || member.mpPercent() < 50
			|| !member.attackerObjectIds().isEmpty() || actor.getInstanceId() != 0 || actor.isIn7sDungeon()
			|| actor.isTeleporting() || actor.getActiveWeaponInstance() == null
			|| !content.eligible(actor.getLevel(), actor.getRace().name(), actor.getActiveClass()))
		{
			return null;
		}
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || !owner.isCurrent() || owner.sealed() || owner.player() != actor) { return null; }
		final boolean localCaptain = World.getInstance().getVisibleObjects(actor, Npc.class).stream()
			.anyMatch(npc -> npc.getId() == 30332 && npc.getInstanceId() == 0 && npc.isSpawned() && !npc.isAlikeDead()
				&& actor.calculateDistance3D(npc) <= Math.min(ESTIMATE_LOCAL_DISTANCE, 1500));
		if (!localCaptain || InstanceManager.getInstance().getPlayerWorld(actor) != null
			|| InstanceManager.getInstance().getInstanceTime(actor.getObjectId(), KAMALOKA_TEMPLATE) > System.currentTimeMillis())
		{
			return null;
		}
		return new ExpeditionMember(member.ref().profileId(), actor.getObjectId(), owner.epoch());
	}

	KamalokaEntry enterKamalokaGroup(Content content, long leaderId, List<ExpeditionMember> members, BooleanSupplier current)
	{
		if (!current(content) || content.instanceTemplateId() != KAMALOKA_TEMPLATE || members.size() < 2 || members.size() > KAMALOKA_MAX_PARTY)
		{
			return new KamalokaEntry(true, null);
		}
		final var captainStep = content.step("enter").orElseThrow();
		final var script = exactOwner(content.owner(captainStep.ownerRole()).orElseThrow());
		if (!(script instanceof ManagedKamaloka nativeEntry)) { return new KamalokaEntry(true, null); }
		final var leases = new ArrayList<ActionLease>(members.size());
		try
		{
			Player leader = null;
			for (var member : members)
			{
				final var lease = _materialization.tryAcquireAction(member.profileId()).orElse(null);
				if (lease == null) { return new KamalokaEntry(false, null); }
				leases.add(lease);
				if (!currentMember(member, lease)) { return new KamalokaEntry(false, null); }
				if (member.profileId() == leaderId) { leader = lease.player(); }
			}
			if (leader == null || leader.getParty() == null) { return new KamalokaEntry(true, null); }
			final var captain = interactingNpc(leader, captainStep.npcIds());
			if (captain == null) { return new KamalokaEntry(false, null); }
			final var group = new EntryGroup(leader.getParty(), leases.stream().map(ActionLease::player).toList());
			if (!group.isCurrent(leader) || !current.getAsBoolean()) { return new KamalokaEntry(false, null); }
			final Player captainLeader = leader;
			try
			{
				final var world = nativeEntry.enterKamaloka57(captain, leader, group, () -> current.getAsBoolean()
					&& java.util.stream.IntStream.range(0, leases.size()).allMatch(index -> currentMember(members.get(index), leases.get(index))));
				return new KamalokaEntry(true, world);
			}
			catch (RuntimeException failure)
			{
				final var world = InstanceManager.getInstance().getPlayerWorld(captainLeader);
				if (world == null || world.getTemplateId() != KAMALOKA_TEMPLATE || !group.members().stream().allMatch(world::isAllowed)) { throw failure; }
				return new KamalokaEntry(true, world);
			}
		}
		finally
		{
			for (int i = leases.size() - 1; i >= 0; i--) { leases.get(i).close(); }
		}
	}

	private static boolean currentMember(ExpeditionMember member, ActionLease lease)
	{
		final var actor = lease.player();
		final var owner = actor.getNativeWorkOwner();
		return lease.executionValid() && actor.getObjectId() == member.objectId() && owner != null && owner.isCurrent()
			&& owner.epoch() == member.epoch() && owner.player() == actor && World.getInstance().getPlayer(member.objectId()) == actor;
	}

	private static Npc interactingNpc(Player player, List<Integer> npcIds)
	{
		return World.getInstance().getVisibleObjects(player, Npc.class).stream()
			.filter(npc -> npcIds.contains(npc.getId()) && npc.getInstanceId() == player.getInstanceId() && npc.isSpawned() && !npc.isAlikeDead() && npc.canInteract(player))
			.min(Comparator.comparingDouble((Npc npc) -> player.calculateDistance3D(npc)).thenComparingInt(Npc::getObjectId)).orElse(null);
	}

	@Override
	public ActionResult prepareCombat(long profileId, Content content, Step step, String expectedFingerprint)
	{
		if (!current(content) || content.kind() != PhantomQuestInstanceCatalog.Kind.CLASS_PATH || step.operation() != Operation.COMBAT
			|| !content.step(step.id()).filter(step::equals).isPresent()) { return result(ActionStatus.REJECTED, null, "questinstance.combat.unsupported"); }
		try (ActionLease lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null) { return result(ActionStatus.UNAVAILABLE, null, "questinstance.actor.unavailable"); }
			final Player player = lease.player();
			final Observation before = observe(player, content);
			if (!before.fingerprint().equals(expectedFingerprint)) { return result(ActionStatus.STALE, before, "questinstance.combat.stale"); }
			if (player.isAlikeDead() || player.isInParty() || player.isTeleporting() || player.isInStoreMode() || player.hasPendingOwnedStore()
				|| player.getInstanceId() != 0 || player.isTransformed() || player.isMounted()) { return result(ActionStatus.UNAVAILABLE, before, "questinstance.combat.actor"); }
			final boolean sitting = player.isSitting();
			final double castCost = player.getAllSkills().stream().filter(skill -> org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.supports(skill, org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode.MELEE_PHYSICAL, player.isTransformed()) && skill.checkCondition(player, player, false))
				.mapToDouble(skill -> player.getStat().getMpInitialConsume(skill) + player.getStat().getMpConsume(skill)).filter(value -> value > 0).min().orElse(0);
			final var threats = World.getInstance().getVisibleObjectsInRange(player, org.l2jmobius.gameserver.model.actor.Creature.class, 2000).stream()
				.filter(creature -> creature.isAttackable() && !creature.isAlikeDead() && creature.getInstanceId() == player.getInstanceId() && org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.targetsForCombat(creature, player)).toList();
			final boolean unsuitable = threats.stream().anyMatch(creature -> creature instanceof org.l2jmobius.gameserver.model.actor.Attackable npc && npc.getHating(player) > 0 && creature.getLevel() > player.getLevel() + 3);
			if (unsuitable)
			{
				if (sitting) { player.standUp(); return result(ActionStatus.ISSUED, before, "questinstance.combat.native_stand_pending"); }
				return result(ActionStatus.UNAVAILABLE, before, "questinstance.combat.retreat_required");
			}
			if (!sitting && org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.pveResourcesReady(player.getCurrentHp(), player.getMaxHp(), player.getCurrentMp(), Math.min(player.getMaxMp(), castCost * 2), false)) { return result(ActionStatus.IDEMPOTENT, before, "questinstance.combat.ready"); }
			final boolean threatened = !threats.isEmpty();
			if (threatened || org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.pveResourcesReady(player.getCurrentHp(), player.getMaxHp(), player.getCurrentMp(), Math.min(player.getMaxMp(), castCost * (sitting ? 4 : 2)), sitting))
			{
				if (!sitting) { return threatened ? result(ActionStatus.UNAVAILABLE, before, "questinstance.combat.retreat_required") : result(ActionStatus.IDEMPOTENT, before, "questinstance.combat.ready"); }
				player.standUp();
				return result(ActionStatus.ISSUED, before, "questinstance.combat.native_stand_pending");
			}
			if (player.isInCombat() || player.isAttackingNow() || player.isCastingNow() || player.isMoving()) { return result(ActionStatus.UNAVAILABLE, before, "questinstance.combat.native_settle"); }
			if (!sitting) { player.sitDown(); }
			return result(ActionStatus.ISSUED, before, "questinstance.combat.native_rest");
		}
	}

	@Override
	public ActionResult move(long profileId, Content content, Step step, Target expectedTarget)
	{
		if (!current(content) || !content.step(step.id()).filter(step::equals).isPresent() || (expectedTarget == null) || !step.npcIds().contains(expectedTarget.npcId()))
		{
			return result(ActionStatus.REJECTED, null, "questinstance.move.unsupported");
		}
		final Optional<ActionLease> acquired = _materialization.tryAcquireAction(profileId);
		if (acquired.isEmpty())
		{
			return result(ActionStatus.UNAVAILABLE, null, "questinstance.actor.unavailable");
		}
		try (ActionLease lease = acquired.orElseThrow())
		{
			final Player player = lease.player();
			final Observation before = observe(player, content);
			if ((player.getInstanceId() != expectedTarget.instanceId()) || player.isAlikeDead() || player.isCastingNow() || player.isAttackingNow())
			{
				return result(ActionStatus.REJECTED, before, "questinstance.move.actor");
			}
			if (expectedTarget.liveObject())
			{
				final WorldObject object = World.getInstance().findObject(expectedTarget.objectId());
				if (!(object instanceof Npc npc) || (npc.getId() != expectedTarget.npcId()) || (npc.getInstanceId() != expectedTarget.instanceId()) || !npc.isSpawned() || npc.isAlikeDead())
				{
					return result(ActionStatus.STALE, before, "questinstance.move.target_stale");
				}
			}
			if (player.calculateDistance3D(expectedTarget.x(), expectedTarget.y(), expectedTarget.z()) <= 50)
			{
				return result(ActionStatus.IDEMPOTENT, before, "questinstance.move.arrived");
			}
			synchronized (_issuedWalks)
			{
				final var previous = _issuedWalks.get(profileId);
				if (player.isMoving())
				{
					final var current = org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.captureWalk(player);
					if (previous == null || !previous.equals(current)) { return result(ActionStatus.UNAVAILABLE, before, "questinstance.move.foreign"); }
					if (previous.destination().x() == expectedTarget.x() && previous.destination().y() == expectedTarget.y() && previous.destination().z() == expectedTarget.z()) { return result(ActionStatus.IDEMPOTENT, before, "questinstance.move.active"); }
					org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.cancelWalk(previous);
				}
				if (_issuedWalks.size() >= 128 && !_issuedWalks.containsKey(profileId)) { return result(ActionStatus.UNAVAILABLE, before, "questinstance.move.capacity"); }
				player.getAI().setIntention(Intention.MOVE_TO, new Location(expectedTarget.x(), expectedTarget.y(), expectedTarget.z()));
				final var issued = org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.captureWalk(player);
				if (issued != null) { _issuedWalks.put(profileId, issued); }
			}
			return result(ActionStatus.ISSUED, before, "questinstance.move.issued");
		}
		catch (RuntimeException exception)
		{
			return result(ActionStatus.FAILURE, null, "questinstance.move.failure");
		}
	}

	private Observation observe(Player player, Content content)
	{
		final Quest quest = content.questId() > 0 ? ScriptManager.getInstance().getQuest(content.questId()) : null;
		final QuestState state = quest == null ? null : quest.getQuestState(player, false);
		final QuestView questView;
		if (state == null)
		{
			questView = new QuestView(QuestStatus.ABSENT, 0);
		}
		else if (state.isCreated())
		{
			questView = new QuestView(QuestStatus.CREATED, 0);
		}
		else if (state.isStarted())
		{
			questView = new QuestView(QuestStatus.STARTED, Math.max(0, state.getCond()));
		}
		else
		{
			questView = new QuestView(QuestStatus.COMPLETED, 0);
		}
		final Map<Integer, Long> counts = new HashMap<>();
		final Map<Integer, Integer> objects = new HashMap<>();
		for (Item item : player.getInventory().getItems())
		{
			if (content.itemIds().contains(item.getId()))
			{
				counts.merge(item.getId(), item.getCount(), Math::addExact);
				objects.merge(item.getId(), item.getObjectId(), Math::min);
			}
		}
		final InstanceWorld world = InstanceManager.getInstance().getPlayerWorld(player);
		final int templateId = world == null ? 0 : world.getTemplateId();
		final long reuse = content.instanceTemplateId() == 0 ? 0 : InstanceManager.getInstance().getAllInstanceTimes(player.getObjectId()).getOrDefault(content.instanceTemplateId(), 0L);
		final int kamalokaWorldId = world != null && templateId == KAMALOKA_TEMPLATE && world.isAllowed(player) ? world.getInstanceId() : 0;
		final boolean kamalokaBossDefeated = kamalokaWorldId > 0 && world.getParameters().getBoolean("KAMALOKA_BOSS_DEFEATED", false);
		final Party party = player.getParty();
		final int partySize = party == null ? 0 : party.getMemberCount();
		final boolean partyLeader = (party != null) && (party.getLeader() == player);
		final boolean partyLevelEligible = (party != null) && (partySize <= KAMALOKA_MAX_PARTY) && party.getMembers().stream().allMatch(member -> Math.abs(member.getLevel() - KAMALOKA_LEVEL) <= KAMALOKA_LEVEL_DIFFERENCE);
		final Item weapon = player.getActiveWeaponInstance();
		final String fingerprint = digest(_catalog.authorityHash(), content.contentHash(), player.getObjectId(), player.getLevel(), player.getRace().name(), player.getPlayerClass().getId(), player.getBaseClass(), player.getClassIndex(), player.isAlikeDead(), player.isCastingNow(), player.isAttackingNow(), player.isMoving(), questView, player.getInstanceId(), templateId, reuse, kamalokaWorldId, kamalokaBossDefeated, partySize, partyLeader, partyLevelEligible, weapon == null ? 0 : weapon.getId(), new java.util.TreeMap<>(counts), new java.util.TreeMap<>(objects));
		return new Observation(player.getObjectId(), player.getLevel(), player.getRace().name(), player.getPlayerClass().getId(), player.getBaseClass(), player.getClassIndex(), player.isAlikeDead(), player.isCastingNow() || player.isAttackingNow(), questView, player.getX(), player.getY(), player.getZ(), player.getInstanceId(), templateId, Math.max(0, reuse), kamalokaWorldId, kamalokaBossDefeated, partySize, partyLeader, partyLevelEligible, weapon == null ? 0 : weapon.getId(), counts, objects, fingerprint);
	}

	private boolean current(Content content)
	{
		return (content != null) && _catalog.content(content.id()).filter(content::equals).isPresent();
	}

	private static Quest exactOwner(Owner owner)
	{
		final Quest script = ScriptManager.getInstance().getScript(owner.scriptName());
		if ((script == null) || !owner.className().equals(script.getClass().getName()) || ((owner.questId() > 0) && ((script.getId() != owner.questId()) || (ScriptManager.getInstance().getQuest(owner.questId()) != script))))
		{
			return null;
		}
		return script;
	}

	private static Target target(Player player, Npc npc, Content content)
	{
		return new Target(npc.getObjectId(), npc.getId(), npc.getX(), npc.getY(), npc.getZ(), npc.getInstanceId(), player.calculateDistance3D(npc), true);
	}

	private static ActionResult result(ActionStatus status, Observation after, String reasonKey)
	{
		return new ActionResult(status, after, reasonKey);
	}

	private static String digest(Object... values)
	{
		try
		{
			final MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (Object value : values)
			{
				digest.update(Objects.toString(value).getBytes(StandardCharsets.UTF_8));
				digest.update((byte) 0);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (Exception exception)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}
}
