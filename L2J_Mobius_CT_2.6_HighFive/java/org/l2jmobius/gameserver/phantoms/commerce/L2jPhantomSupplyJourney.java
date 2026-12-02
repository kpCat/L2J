/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.gameserver.phantoms.commerce;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import java.util.function.Predicate;
import java.util.function.Function;
import java.util.stream.LongStream;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Merchant;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec;
import org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleFarmTravel.NativeWalkBudget;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomCommerceReceipt.OperationKind;
import org.l2jmobius.gameserver.phantoms.commerce.PhantomSupplyIntentStore.Binding;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCandidateRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomConsideration;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionCandidate;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlan;
import org.l2jmobius.gameserver.phantoms.decision.PhantomPlanStep;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepContext;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult.Type;
import org.l2jmobius.gameserver.phantoms.decision.PhantomWeightedConsideration;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnPointKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.navigation.L2jNavigationBackend;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRequest;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationResult;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRoute;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomTravelStrategy;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort;
import org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy;
import org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.EquipmentNeeds;
import org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.Need;

/** Ordinary Decision producer and bounded native NPC trip; payment stays in the existing Commerce owner. */
public final class L2jPhantomSupplyJourney implements PhantomMaterializationLifecyclePort, org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort, org.l2jmobius.gameserver.phantoms.activity.PhantomNativeJourneyDemand
{
	private static final String ACTION = "supplies.autonomous";
	private final PhantomSupplyIntentStore _store;
	private final PhantomGoalStore _roots;
	private final PhantomMaterializationService _materialization;
	private final PhantomCommerceService _commerce;
	private final PhantomCommerceReceiptStore _receipts;
	private final PhantomNavigationService _navigation;
	private final Supplier<PhantomGameKnowledgeQuery> _knowledge;
	private final PhantomNormalGatekeeperTravel _travel;
	private final LongPredicate _allowed;
	private final BiPredicate<Long, Long> _pauseFarm;
	private final BiPredicate<Long, PhantomGoal> _learningOwns;
	private final PhantomAutonomousSupplyPolicy _policy;
	private final Map<Long, Cached> _cache = new LinkedHashMap<>();
	private final Map<Long, Trip> _trips = new LinkedHashMap<>();
	// Native ownership must survive eviction/reload of the discretionary proposal cache.
	private final Map<Long, Retreat> _retreats = new LinkedHashMap<>();
	private final Set<Long> _active = new HashSet<>();
	private final L2jNavigationBackend _native = new L2jNavigationBackend();
	private List<SpawnFact> _merchants = List.of();
	private List<SpawnFact> _warehouses = List.of();
	private Map<Integer, Integer> _sellLists = Map.of();
	private LongPredicate _maintenanceAllowed = _ -> false;
	private LongPredicate _executionOwned = _ -> true;
	public void useExecutionOwnership(LongPredicate owned)
	{
		if (_state != State.NEW) { throw new IllegalStateException("Supply execution ownership must bind before start."); }
		_executionOwned = java.util.Objects.requireNonNull(owned);
	}

	public void useInventoryMaintenance(LongPredicate allowed)
	{
		if (_state != State.NEW) { throw new IllegalStateException("Inventory maintenance must bind before start."); }
		_maintenanceAllowed = java.util.Objects.requireNonNull(allowed);
	}
	private List<ItemTemplate> _healingItems = List.of();
	private List<ItemTemplate> _cpItems = List.of();
	private String _knowledgeHash;
	private volatile State _state = State.NEW;
	private PhantomOfflineSupply _offline;
	private org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService _survival;
	public void useThreatRetreat(org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService combat)
	{
		if (_state != State.NEW || _survival != null) { throw new IllegalStateException("Supply survival must bind once before start."); }
		_survival = java.util.Objects.requireNonNull(combat);
	}
	private org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService _progression;
	private org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService _upgrades;
	private Map<Integer, List<PhantomCommerceCatalog.MultisellOffer>> _readySaOffers = Map.of();
	private List<SpawnFact> _blacksmiths = List.of();
	public void useGearUpgrades(org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService economy)
	{
		if (_state != State.NEW || _upgrades != null) { throw new IllegalStateException("Supply upgrades must bind once before start."); }
		_upgrades = java.util.Objects.requireNonNull(economy);
	}
	private BiPredicate<Long, PhantomGoal> _equipmentWeaponProtected = (_, _) -> false;
	private List<ItemTemplate> _equipment = List.of();
	public void useEquipment(org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionService progression, BiPredicate<Long, PhantomGoal> weaponProtected)
	{
		if (_state != State.NEW || _progression != null) { throw new IllegalStateException("Supply equipment must bind once before start."); }
		_progression = java.util.Objects.requireNonNull(progression); _equipmentWeaponProtected = java.util.Objects.requireNonNull(weaponProtected);
	}
	private java.util.function.BiPredicate<PhantomGoal, Player> _fieldReady = (_, _) -> true;
	private BiPredicate<Long, PhantomGoal> _deferOptional = (_, _) -> false;
	public void deferOptionalWhen(BiPredicate<Long, PhantomGoal> predicate)
	{
		if (_state != State.NEW) { throw new IllegalStateException("Supply optional priority must bind before start."); }
		_deferOptional = java.util.Objects.requireNonNull(predicate);
	}
	/** Defer before invoking a proposal producer; an accepted child is handled earlier by its owner. */
	static <T> Optional<T> optionalPreparation(boolean deferred, Supplier<Optional<T>> proposal)
	{
		return deferred ? Optional.empty() : proposal.get();
	}
	static boolean inventoryPressure(boolean latched, long slotsPercent, long weightPercent)
	{
		return latched ? slotsPercent > 65 || weightPercent > 65 : slotsPercent >= 80 || weightPercent >= 80;
	}
	public void requireField(java.util.function.BiPredicate<PhantomGoal, Player> predicate)
	{
		if (_state != State.NEW) { throw new IllegalStateException("Supply field must bind before start."); } _fieldReady = java.util.Objects.requireNonNull(predicate);
	}
	private org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository _profiles;
	private org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort _signals;
	private final Map<Long, Long> _demands = new LinkedHashMap<>();
	private final Map<Long, FarmAssessment> _farmAssessments = new LinkedHashMap<>();
	private final Map<Long, Long> _assessmentRetryAfter = new LinkedHashMap<>();
	private long _assessmentsRequested;
	private long _assessmentsWithoutQuote;
	private long _assessmentsAccepted;
	private final java.util.concurrent.atomic.LongAdder _completedMaintenance = new java.util.concurrent.atomic.LongAdder();
	private final org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction _resumeTransactions = new org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction();
	private long _resumeCursor, _nextResumeMillis;
	private static final String SIGNAL_SOURCE = "supplies.accepted";
	private static final String ASSESSMENT_SIGNAL = "supplies.background";
	private static final long ASSESSMENT_MILLIS = 90_000;

	private record FarmAssessment(PhantomBackgroundState.Identity identity, long rootId, long revision, long sequence, long deadline)
	{
		boolean bound(long id, long rev) { return rootId == id && revision == rev; }
	}

	/** A saved farm snapshot can request a bounded native quote, with no offscreen stock mutation. */
	public synchronized void observeCommittedFarm(PhantomGoal root, PhantomBackgroundState state)
	{
		if (_state != State.RUNNING || !_policy.enabled() || _signals == null || !state.acceptsBackgroundWork()
			|| state.clock().champion() != null || state.clock().residualTravelMillis() != 0 || state.position().instanceId() != 0) { return; }
		final long id = state.identity().profileId();
		final long now = System.currentTimeMillis();
		_farmAssessments.values().removeIf(assessment -> assessment.deadline() <= now);
		if (_farmAssessments.size() >= Math.min(8, _policy.maximumProfiles()) || _farmAssessments.containsKey(id) || _demands.containsKey(id)
			|| _assessmentRetryAfter.getOrDefault(id, 0L) > now || !backgroundAssessmentNeeded(state)) { return; }
		final long sequence = Math.max(1, System.nanoTime());
		_farmAssessments.put(id, new FarmAssessment(state.identity(), root.goalId(), root.revision(), sequence, now + ASSESSMENT_MILLIS));
		final var delivery = _signals.submit(id, new org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal(ASSESSMENT_SIGNAL, sequence, PhantomActivityState.ACTIVE, ASSESSMENT_MILLIS));
		switch (delivery)
		{
			case ACCEPTED, COALESCED ->
			{
				_assessmentsRequested++;
				recordAssessmentRetry(id, now);
			}
			default -> _farmAssessments.remove(id);
		}
	}

	private boolean backgroundAssessmentNeeded(PhantomBackgroundState state)
	{
		final var inventory = state.inventory();
		final long equippedSlots = inventory.objects().stream().filter(i -> i.location() == PhantomBackgroundState.ItemLocation.PAPERDOLL).count();
		if (inventoryPressure(false, (inventory.usedSlots() + equippedSlots) * 100L / Math.max(1, inventory.maximumSlots()),
			(long) (inventory.currentLoad() * 100d / Math.max(1, inventory.maximumLoad())))) { return true; }
		final var loadout = state.loadout();
		if (loadout.shotItemId() != 0 && inventory.itemCount(57) > _policy.minimumAdenaReserve()
			&& inventory.itemCount(loadout.shotItemId()) < (long) loadout.shotsPerEncounter() * _policy.lowWaterHits()) { return true; }
		return inventory.objects().stream().filter(i -> i.location() == PhantomBackgroundState.ItemLocation.INVENTORY && !i.stackable())
			.map(i -> ItemData.getInstance().getTemplate(i.itemId())).anyMatch(item -> item instanceof org.l2jmobius.gameserver.model.item.Weapon
				|| item instanceof org.l2jmobius.gameserver.model.item.Armor);
	}

	private void recordAssessmentRetry(long profileId, long now)
	{
		_assessmentRetryAfter.remove(profileId);
		if (_assessmentRetryAfter.size() >= _policy.maximumProfiles()) { _assessmentRetryAfter.remove(_assessmentRetryAfter.keySet().iterator().next()); }
		_assessmentRetryAfter.put(profileId, now + Math.max(ASSESSMENT_MILLIS + 30_000, TimeUnit.SECONDS.toMillis(8L * _policy.retrySeconds())));
	}

	public synchronized Set<Long> farmAssessmentProfiles() { return Set.copyOf(_farmAssessments.keySet()); }

	public synchronized boolean requiresFarmAssessment(long id, long rootId, long revision)
	{
		final var request = _farmAssessments.get(id);
		return _state == State.RUNNING && request != null && request.deadline() > System.currentTimeMillis() && request.bound(rootId, revision);
	}

	private synchronized void closeFarmAssessment(long id)
	{
		final var request = _farmAssessments.remove(id);
		if (request != null) { _signals.withdraw(id, ASSESSMENT_SIGNAL, request.sequence()); }
	}

	private synchronized boolean farmAssessmentMatches(long id, PhantomGoal root, Player player)
	{
		final var assessment = _farmAssessments.get(id);
		return assessment == null || assessment.bound(root.goalId(), root.revision())
			&& assessment.identity().characterObjectId() == player.getObjectId()
			&& assessment.identity().activeClassId() == player.getActiveClass()
			&& assessment.identity().classIndex() == player.getClassIndex();
	}

	private synchronized Optional<SupplyProposal> assessmentQuote(long id, boolean requiredOnly, Optional<SupplyProposal> quote)
	{
		if (!requiredOnly && _farmAssessments.containsKey(id) && quote.filter(offer -> !offer.incomeFallback()).isEmpty())
		{
			_assessmentsWithoutQuote++;
			closeFarmAssessment(id);
			recordAssessmentRetry(id, System.currentTimeMillis());
		}
		return quote;
	}

	public void useNativeResume(org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository profiles, org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort signals)
	{
		if (_state != State.NEW || _profiles != null) { throw new IllegalStateException("Supply resume must bind once before start."); }
		_profiles = java.util.Objects.requireNonNull(profiles); _signals = java.util.Objects.requireNonNull(signals);
	}

	private static boolean alive(PhantomGoal goal, long now)
	{
		return goal != null && (org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.alive(goal, now) || PhantomOfflineSupply.returning(goal) && goal.deadlineEpochMillis() > now);
	}

	@Override public synchronized Set<Long> acceptedProfiles() { return Set.copyOf(_demands.keySet()); }
	@Override public synchronized boolean requiresNativeContext(long profileId, long rootId, long rootRevision)
	{
		final var cached = _cache.get(profileId); final var goal = cached == null ? null : cached.goal;
		return _state == State.RUNNING && _demands.containsKey(profileId) && _executionOwned.test(profileId) && _allowed.test(profileId) && alive(goal, System.currentTimeMillis())
			&& (rootId == 0 || goal.goalId() == rootId && Binding.parse(goal).rootRevision() == rootRevision);
	}
	private synchronized void accepted(long id, PhantomGoal goal)
	{
		if (_signals == null || !alive(goal, System.currentTimeMillis()) || _demands.size() >= _policy.maximumProfiles() && !_demands.containsKey(id)) { return; }
		final long sequence = Math.max(Math.max(1, System.nanoTime()), _demands.getOrDefault(id, 0L) + 1);
		_demands.put(id, sequence);
		_signals.submit(id, new org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal(SIGNAL_SOURCE, sequence, PhantomActivityState.ACTIVE, 300_000));
		if (_farmAssessments.containsKey(id)) { _assessmentsAccepted++; }
		closeFarmAssessment(id);
	}
	private synchronized void releaseDemand(long id)
	{
		final var sequence = _demands.remove(id); if (sequence != null && _signals != null) { _signals.withdraw(id, SIGNAL_SOURCE, sequence); }
	}

	@Override public void onPulse()
	{
		final long now = System.currentTimeMillis();
		if (_state != State.RUNNING || _profiles == null || now < _nextResumeMillis) { return; }
		_nextResumeMillis = now + 30_000;
		reportFarmAssessments(now);
		final var page = _profiles.listManagedAfter(PhantomSupplyIntentStore.COMPONENT, _resumeCursor, 8);
		_resumeCursor = page.size() < 8 ? 0 : page.getLast().profile().profileId();
		for (var row : page)
		{
			final long id = row.profile().profileId();
			if (row.component().componentSchemaVersion() != 1 || row.profile().characterObjectId() == null || !_allowed.test(id)) { continue; }
			if (!_executionOwned.test(id)) { releaseDemand(id); continue; }
			try
			{
				final var intent = cached(id).goal; final var root = _roots.load(id).map(PhantomGoalStore.StoredGoal::goal).orElse(null);
				if (!PhantomSupplyIntentStore.bound(intent, root) || !alive(intent, now) || Binding.parse(intent).actorObjectId() != row.profile().characterObjectId()) { releaseDemand(id); continue; }
				final var binding = Binding.parse(intent);
				try (var lease = _materialization.tryAcquireAction(id).orElse(null))
				{
					if (lease != null)
					{
					if (!matches(intent, lease.player())) { releaseDemand(id); continue; }
						if (lease.player().isAlikeDead()) { pause(id, root, lease.player(), false); }
						accepted(id, cached(id).goal); continue;
					}
				}
				final var loaded = _resumeTransactions.load(id);
				if (!loaded.successful() || loaded.state().state() == org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State.INCONSISTENT) { continue; }
				final var identity = loaded.state().identity();
				if (identity.characterObjectId() == binding.actorObjectId() && identity.activeClassId() == binding.classId() && identity.classIndex() == binding.classIndex()) { accepted(id, intent); }
			}
			catch (IllegalArgumentException invalid) { releaseDemand(id); }
		}
	}

	private synchronized void reportFarmAssessments(long now)
	{
		_farmAssessments.values().removeIf(assessment -> assessment.deadline() <= now);
		if (_assessmentsRequested != 0)
		{
			System.getLogger(L2jPhantomSupplyJourney.class.getName()).log(System.Logger.Level.INFO,
				"Phantom farm supply JVM totals requested=" + _assessmentsRequested + " pending=" + _farmAssessments.size()
					+ " noQuote=" + _assessmentsWithoutQuote + " acceptedIntent=" + _assessmentsAccepted
					+ " completedMaintenanceChildren=" + _completedMaintenance.sum());
		}
	}

	private void pause(long id, PhantomGoal root, Player player, boolean handler)
	{
		synchronized (this) { if (!handler && !_active.add(id)) { return; } }
		try
		{
			final var cached = cached(id); final var goal = cached.goal;
			if (!PhantomSupplyIntentStore.bound(goal, root) || !matches(goal, player)) { return; }
			if (org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.paused(goal)) { return; }
			cleanup(id);
			final var paused = PhantomOfflineSupply.pause(goal, System.currentTimeMillis());
			if (!paused.equals(goal)) { save(id, root, cached, paused); }
			_store.freezePausedRoute(id, paused, player.getNativeWorkOwner() instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope ? scope.currentExecutionStamp() : null);
		}
		finally { if (!handler) { synchronized (this) { _active.remove(id); } } }
	}

	public void useOfflineSupply(org.l2jmobius.gameserver.phantoms.economy.PhantomMultipartyEconomyService service)
	{
		useOfflineSupply(service, () -> null, List::of);
	}
	public void useOfflineSupply(org.l2jmobius.gameserver.phantoms.economy.PhantomMultipartyEconomyService service,
		Supplier<org.l2jmobius.gameserver.phantoms.economy.PhantomPrivateMarketPricingAuthority> pricing, Supplier<List<Player>> buyOwners)
	{
		if (_state != State.NEW || _offline != null) { throw new IllegalStateException("Offline supply must bind before start."); }
		_offline = new PhantomOfflineSupply(service, pricing, buyOwners);
	}

	public L2jPhantomSupplyJourney(PhantomSupplyIntentStore store, PhantomGoalStore roots, PhantomMaterializationService materialization,
			PhantomCommerceService commerce, PhantomCommerceReceiptStore receipts, PhantomNavigationService navigation,
			Supplier<PhantomGameKnowledgeQuery> knowledge, PhantomNormalGatekeeperTravel travel, LongPredicate allowed,
			BiPredicate<Long, Long> pauseFarm, BiPredicate<Long, PhantomGoal> learningOwns, PhantomAutonomousSupplyPolicy policy)
	{
		_store = store; _roots = roots; _materialization = materialization; _commerce = commerce; _receipts = receipts; _navigation = navigation;
		_knowledge = knowledge; _travel = travel; _allowed = allowed; _pauseFarm = pauseFarm; _learningOwns = learningOwns; _policy = policy;
	}

	public synchronized boolean start()
	{
		if (_state != State.NEW) { return false; }
		final var facts = _knowledge.get().snapshot();
		if (_upgrades != null)
		{
			_readySaOffers = org.l2jmobius.gameserver.phantoms.economy.PhantomReadySa.offers(_commerce.catalog());
			final var ids = _readySaOffers.values().stream().flatMap(List::stream).flatMap(offer -> offer.npcIds().stream()).collect(java.util.stream.Collectors.toSet());
			_blacksmiths = facts.spawnFactsByNpc().entrySet().stream().filter(e -> ids.contains(e.getKey())).flatMap(e -> e.getValue().stream()).filter(p -> p.pointKind() == SpawnPointKind.EXACT && p.instanceId() == 0 && p.amount() > 0).limit(128).toList();
		}
		if (_offline != null)
		{
			final var acquisition = org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.load(org.l2jmobius.gameserver.config.ServerConfig.DATAPACK_ROOT.toPath().resolve("data/phantoms/acquisition/high-five-acquisition-v1.xml"));
			_offline.bindRecipePlanning(new org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionRecipePlanner(_knowledge.get(), acquisition.limits()));
		}
		_merchants = facts.spawnFactsByNpc().entrySet().stream().filter(entry -> { final var npc = NpcData.getInstance().getTemplate(entry.getKey()); return npc != null && "Merchant".equals(npc.getType()); }).flatMap(entry -> entry.getValue().stream()).filter(spawn -> spawn.pointKind() == SpawnPointKind.EXACT && spawn.instanceId() == 0 && spawn.amount() > 0).toList();
		if (_merchants.isEmpty() || _merchants.size() > 4096) { throw new IllegalStateException("Supply requires bounded authoritative Merchant spawns."); }
		_warehouses = facts.spawnFactsByNpc().entrySet().stream().filter(entry -> { final var npc = NpcData.getInstance().getTemplate(entry.getKey()); return npc != null && "Warehouse".equals(npc.getType()); }).flatMap(entry -> entry.getValue().stream()).filter(spawn -> spawn.pointKind() == SpawnPointKind.EXACT && spawn.instanceId() == 0 && spawn.amount() > 0).toList();
		if (_warehouses.size() > 4096) { throw new IllegalStateException("Warehouse spawn index exceeds the supply owner bound."); }
		final var lists = new java.util.HashMap<Integer, Integer>();
		for (var offer : _commerce.catalog().buyOffers()) { for (int npc : offer.npcIds()) { lists.merge(npc, offer.listId(), Math::min); } }
		_sellLists = Map.copyOf(lists);
		_healingItems = _commerce.catalog().buyOffers().stream().map(PhantomCommerceCatalog.BuyOffer::itemId).distinct().map(id -> ItemData.getInstance().getTemplate(id)).filter(L2jPhantomSupplyJourney::healingPotion).toList();
		_cpItems = _commerce.catalog().buyOffers().stream().map(PhantomCommerceCatalog.BuyOffer::itemId).distinct().map(id -> ItemData.getInstance().getTemplate(id)).filter(L2jPhantomSupplyJourney::cpPotion).toList();
		_equipment = _commerce.catalog().buyOffers().stream().map(PhantomCommerceCatalog.BuyOffer::itemId).distinct().map(id -> ItemData.getInstance().getTemplate(id)).filter(item -> item instanceof org.l2jmobius.gameserver.model.item.Weapon || item instanceof org.l2jmobius.gameserver.model.item.Armor).toList();
		_knowledgeHash = facts.combinedHash(); _state = State.RUNNING; return true;
	}

	public void registerCandidates(PhantomCandidateRegistry registry)
	{
		registerCandidates(registry, null);
	}

	public void registerCandidates(PhantomCandidateRegistry registry, org.l2jmobius.gameserver.phantoms.population.PhantomOrdinaryActivityPreference preference)
	{
		registry.register(new PhantomDecisionCandidate("candidate.autonomous.supplies", Set.of(PhantomBackgroundGoalSpec.GOAL_TYPE), Set.copyOf(java.util.EnumSet.allOf(PhantomActivityState.class).stream().filter(PhantomActivityState::requiresMaterialization).toList()), List.of(), List.of(new PhantomWeightedConsideration("score.autonomous.supplies", 1, context ->
		{
			final var offer = proposal(context.profileId(), context.goal(), false).orElse(null);
			if (offer == null) { return new PhantomConsideration.Evaluation(0, "supplies.native.no_offer"); }
			if (offer.incomeFallback() && !offer.goal().equals(cached(context.profileId()).goal))
			{ return new PhantomConsideration.Evaluation(0, "supplies.native.income_fallback"); }
			if (offer.required() || preference == null) { return new PhantomConsideration.Evaluation(1000, "supplies.native.need"); }
			return new PhantomConsideration.Evaluation(1000, "supplies.native.optional", preference.preparation(context.profileId(), PhantomSupplyIntentStore.social(offer.goal())));
		})), 1000,
			context -> new PhantomPlan(context.decisionSequence(), context.goal().goalId(), "candidate.autonomous.supplies", List.of(new PhantomPlanStep(0, ACTION, null, Map.of(), 60_000, 10, "supplies.native.advance")), 60_000, context.logicalNowNanos())));
	}
	public void registerHandlers(PhantomStepHandlerRegistry registry) { registry.register(ACTION, this::advance); }
	public boolean needsOrOwns(long profileId, PhantomGoal root) { return proposal(profileId, root, false).filter(offer -> !offer.incomeFallback()).isPresent(); }
	public boolean needsRequiredPreparationOrOwns(long profileId, PhantomGoal root) { return proposal(profileId, root, true).filter(offer -> !offer.incomeFallback()).isPresent(); }
	public Optional<PhantomGoal> automaticIntent(long profileId) { return Optional.ofNullable(cached(profileId).goal); }
	public synchronized Set<Integer> equipmentMaterialNeed(long profileId, Player player, long now)
	{
		final var cached = _cache.get(profileId);
		final var need = cached == null ? null : cached.gearMaterials;
		return need != null && need.valid(player, now) ? need.items : Set.of();
	}

	/** Observe mandatory stock or accepted effects for an already admitted native payer. */
	public boolean blocksDiscretionarySpending(long profileId, PhantomGoal root, Player player)
	{
		if (requiresSoloPreparation(root, cached(profileId).goal, _receipts.find(profileId).map(value -> value.receipt().state()).orElse(null))) { return true; }
		return _state == State.RUNNING && _policy.enabled() && supplyNeed(player, true) != null;
	}

	public boolean expiredOrdinaryIntent(long profileId, long now)
	{
		return _store.intent(profileId).filter(row -> expiredOrdinaryIntent(row.goal(), now)).isPresent();
	}

	static boolean expiredOrdinaryIntent(PhantomGoal child, long now)
	{
		return child.status() == PhantomGoalStatus.ACTIVE && PhantomCommerceDecision.MAINTAIN_SUPPLIES.equals(child.goalType())
			&& "supplies.autonomous".equals(child.purposeKey()) && org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.valid(child)
			&& child.constraints().getOrDefault("journey.started", 0L) <= now && child.constraints().getOrDefault("journey.paused", 0L) <= now
			&& !alive(child, now);
	}

	public static boolean requiresSoloPreparation(PhantomGoal root, PhantomGoal child, PhantomCommerceReceipt.State receiptState)
	{
		return PhantomSupplyIntentStore.bound(child, root) && (child.status() == PhantomGoalStatus.ACTIVE || PhantomOfflineSupply.returning(child)
			|| PhantomSupplyIntentStore.upgrade(child) && Binding.parse(child).retryAfterEpochMillis() == 0)
			|| receiptState != null && (receiptState == PhantomCommerceReceipt.State.INCONSISTENT || !receiptState.terminal());
	}

	/** Failed supply deliberately leaves the ordinary farm root available to earn its next budget. */
	public static boolean requiresPartyPreparation(PhantomGoal root, PhantomGoal child, PhantomCommerceReceipt.State receiptState, boolean lowStock, long nowEpochMillis)
	{
		return requiresPartyPreparation(root, child, receiptState, lowStock, nowEpochMillis, true);
	}
	public static boolean requiresPartyPreparation(PhantomGoal root, PhantomGoal child, PhantomCommerceReceipt.State receiptState, boolean lowStock, long nowEpochMillis, boolean hasPurchaseBudget)
	{
		if (requiresSoloPreparation(root, child, receiptState)) { return true; }
		if (PhantomSupplyIntentStore.bound(child, root) && child.status() != PhantomGoalStatus.ACTIVE && Binding.parse(child).retryAfterEpochMillis() > nowEpochMillis) { return false; }
		return lowStock && hasPurchaseBudget;
	}

	/** Admission observes the existing child/receipt; it never settles or cancels their owners. */
	public boolean blocksAutonomousParty(long profileId, PhantomGoal root)
	{
		if (!_executionOwned.test(profileId)) { return false; }
		final var child = cached(profileId).goal;
		if (requiresSoloPreparation(root, child, null)) { return true; }
		if (requiresSoloPreparation(root, child, _receipts.find(profileId).map(value -> value.receipt().state()).orElse(null))) { return true; }
		// A formed Party cannot propose a solo child. Observe the same production low-water
		// predicate before that admission gate, so its quiet native owner can hand off first.
		if (_state != State.RUNNING || !_policy.enabled() || root == null || root.status() != PhantomGoalStatus.ACTIVE || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(root.goalType()) || !_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { return false; }
		try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			// A new solo prerequisite cannot block the group route that first makes it executable.
			return lease != null && !lease.player().isAlikeDead() && requiresPartyPreparation(root, PhantomSupplyIntentStore.bound(child, root) && matches(child, lease.player()) ? child : null, null,
				_fieldReady.test(root, lease.player()) && supplyNeed(lease.player(), true) != null, System.currentTimeMillis(), lease.player().getAdena() > 0);
		}
	}

	public boolean ownsAutomaticIntent(long profileId, PhantomGoal root)
	{
		if (_state != State.RUNNING || !_policy.enabled() || !_executionOwned.test(profileId)) { return false; }
		try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			final var goal = cached(profileId).goal;
			if (!PhantomSupplyIntentStore.bound(goal, root) || !alive(goal, System.currentTimeMillis())) { return false; }
			return lease != null ? matches(goal, lease.player()) : _profiles != null && _profiles.find(profileId).map(profile -> profile.characterObjectId() != null && profile.characterObjectId() == Binding.parse(goal).actorObjectId()).orElse(false);
		}
	}

	/** Existing effect owners settle accepted work; the protocol never runs a new discretionary proposal here. */
	public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness prepareExecutionYield(long profileId, long now)
	{
		synchronized (this)
		{
			if (_active.contains(profileId)) { return executionWait("supplies.execution.wait_handler", now); }
		}
		var receipt = _receipts.find(profileId).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		if (receipt != null && !receipt.state().terminal())
		{
			_commerce.abortAcceptedUnapplied(profileId, receipt.operationKey());
			receipt = _receipts.find(profileId).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
			if (receipt != null && !receipt.state().terminal()) { _commerce.settleAccepted(profileId, receipt.operationKey()); }
			receipt = _receipts.find(profileId).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		}
		if (receipt != null && (!receipt.state().terminal() || receipt.state() == PhantomCommerceReceipt.State.INCONSISTENT))
		{ return executionWait("supplies.execution.wait_accepted_receipt", now); }
		final var child = _store.intent(profileId).map(PhantomGoalStore.StoredGoal::goal).orElse(null);
		if (PhantomSupplyIntentStore.upgrade(child) && (_upgrades == null || !_upgrades.settleAutomatic(profileId, child, now)))
		{ return executionWait("supplies.execution.wait_upgrade_settlement", now); }
		final Player player;
		try (var observation = _materialization.tryAcquireObservation(profileId).orElse(null))
		{
			player = observation == null ? null : observation.player();
			if (player != null && player.hasPendingOwnedStore()) { return executionWait("supplies.execution.wait_owned_store", now); }
		}
		if (player != null) { beforeStore(profileId, player); }
		else
		{
			synchronized (this) { if (_trips.containsKey(profileId) || _retreats.containsKey(profileId)) { return executionWait("supplies.execution.wait_native_cleanup", now); } _cache.remove(profileId); }
			releaseDemand(profileId);
		}
		return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness(true, "supplies.execution.checkpoint_ready", now);
	}
	private static org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness executionWait(String reason, long now)
	{ return new org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionReadiness(false, reason, Math.addExact(now, 1000)); }
	public org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine.ExecutionCheckpoint executionCheckpoint(long profileId, boolean recovery, long now)
	{
		final var root = _roots.load(profileId).map(PhantomGoalStore.StoredGoal::goal).orElse(null);
		final var entry = _materialization.find(profileId).orElse(null);
		final var player = entry == null || !entry.worldPresent() ? null : World.getInstance().getPlayer(entry.characterObjectId());
		return _store.executionCheckpoint(profileId, root, now, recovery, Math.addExact(now, TimeUnit.SECONDS.toMillis(4L * _policy.retrySeconds())),
			recovery && player != null && !player.isAlikeDead());
	}
	public synchronized void executionCheckpointCommitted(long profileId) { _cache.remove(profileId); }

	private record SupplyProposal(PhantomGoal goal, boolean required)
	{
		private boolean incomeFallback() { return isIncomeFallback(goal); }
	}
	private static boolean isIncomeFallback(PhantomGoal goal) { return "income.farm".equals(goal.acquisitionMethod()); }

	private Optional<SupplyProposal> proposal(long profileId, PhantomGoal root, boolean requiredOnly)
	{
		if (_state != State.RUNNING || !_policy.enabled() || !_executionOwned.test(profileId) || !_allowed.test(profileId) || root.status() != PhantomGoalStatus.ACTIVE || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(root.goalType()) || !_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { return Optional.empty(); }
		final var entry = _materialization.find(profileId).orElse(null);
		final var nativePlayer = entry == null || !entry.actionAdmissionOpen() ? null : World.getInstance().getPlayer(entry.characterObjectId());
		// Quiescence is acquired before an action lease, as in the Commerce native boundary.
		if (nativePlayer != null) { PhantomStarterShotService.grantIfNeeded(_profiles, profileId, nativePlayer); }
		try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null) { return Optional.empty(); }
			final Player player = lease.player();
			if (!farmAssessmentMatches(profileId, root, player)) { closeFarmAssessment(profileId); return Optional.empty(); }
			if (player.isAlikeDead() || player.isInParty() || player.isTeleporting() || player.hasPendingOwnedStore() || player.getInstanceId() != 0 || player.isChangingClass() || player.isTransformed() || player.isMounted() || player.isInStoreMode()) { return Optional.empty(); }
			final Cached cached = cached(profileId); final long now = System.currentTimeMillis();
			if (PhantomSupplyIntentStore.upgrade(cached.goal) && (cached.goal.status() != PhantomGoalStatus.ACTIVE || !PhantomSupplyIntentStore.bound(cached.goal, root) || !matches(cached.goal, player)))
			{
				if (_upgrades == null || !_upgrades.settleAutomatic(profileId, cached.goal, now)) { if (_upgrades != null) { _upgrades.fenceAutomatic(profileId); } return Optional.empty(); }
			}
			if (PhantomSupplyIntentStore.bound(cached.goal, root) && matches(cached.goal, player))
			{
				// An expired ACTIVE child still needs the existing executor's terminal settlement.
				// This requires the matching live action lease above; it never requests admission.
				if (cached.goal.status() == PhantomGoalStatus.ACTIVE || alive(cached.goal, now)) { return Optional.of(new SupplyProposal(cached.goal, true)); }
				if (Binding.parse(cached.goal).retryAfterEpochMillis() > now) { return assessmentQuote(profileId, requiredOnly, Optional.empty()); }
			}
			if (_learningOwns.test(profileId, root)) { return Optional.empty(); }
			if (!_fieldReady.test(root, player)) { return Optional.empty(); }
			final boolean deferOptional = requiredOnly || _deferOptional.test(profileId, root);
			final var equipmentNeeds = PhantomNativeEquipmentPolicy.equipmentNeeds(player);
			final boolean assessGear = !deferOptional || equipmentNeeds.required()
				|| PhantomNativeEquipmentPolicy.targetGrade(player.getLevel(), player.getExpertiseLevel()).getLevel() > 0;
			final boolean missingWeapon = equipmentNeeds.weapon() == Need.CRITICAL;
			final boolean urgentInventory = inventoryPressure(cached.maintenancePressure,
				player.getInventory().getSize() * 100L / Math.max(1, player.getInventoryLimit()), player.getCurrentLoad() * 100L / Math.max(1, player.getMaxLoad()));
			if (urgentInventory || missingWeapon)
			{
				final var maintenance = maintenanceProposal(profileId, root, player, cached, now);
				if (maintenance.isPresent()) { return maintenance.map(goal -> new SupplyProposal(goal, true)); }
			}
			if (missingWeapon)
			{
				return assessmentQuote(profileId, requiredOnly, equipmentProposal(profileId, root, player, cached, now, equipmentNeeds, true).map(goal -> new SupplyProposal(goal, true)));
			}
			final var need = supplyNeed(player, deferOptional);
			if (need != null && need.required())
			{
				final var stock = stockProposal(profileId, root, player, cached, now, need).orElse(null);
				if (stock != null && !isIncomeFallback(stock)) { return Optional.of(new SupplyProposal(stock, true)); }
				final var equipment = (assessGear ? equipmentProposal(profileId, root, player, cached, now, equipmentNeeds, deferOptional) : Optional.<PhantomGoal>empty())
					.filter(goal -> (!deferOptional || cached.equipmentRequired) && !isIncomeFallback(goal));
				if (equipment.isPresent()) { return equipment.map(goal -> new SupplyProposal(goal, cached.equipmentRequired)); }
				return assessmentQuote(profileId, requiredOnly, Optional.ofNullable(stock).map(goal -> new SupplyProposal(goal, true)));
			}
			final var equipment = assessGear ? equipmentProposal(profileId, root, player, cached, now, equipmentNeeds, deferOptional) : Optional.<PhantomGoal>empty();
			if (equipment.isPresent() && cached.equipmentRequired) { return equipment.map(goal -> new SupplyProposal(goal, true)); }
			final var optional = optionalPreparation(deferOptional, () -> maintenanceProposal(profileId, root, player, cached, now)
				.or(() -> readySaProposal(profileId, root, player, cached, now))
				.or(() -> need == null ? Optional.empty() : stockProposal(profileId, root, player, cached, now, need))
				.or(() -> equipment)
				.filter(goal -> !isIncomeFallback(goal)));
			return assessmentQuote(profileId, requiredOnly, optional.map(goal -> new SupplyProposal(goal, false)));
		}
	}

	private Optional<PhantomGoal> stockProposal(long profileId, PhantomGoal root, Player player, Cached cached, long now, SupplyNeed need)
	{
		final int perHit = need.perHit(); var items = need.preferred(); long stock = need.stock();
		final String facts = root.goalId() + ":" + root.revision() + ':' + player.getObjectId() + ':' + player.getActiveClass() + ':' + player.getClassIndex() + ':' + player.getLevel() + ':' + player.getActiveWeaponInstance().getObjectId()
			+ ':' + items.getFirst().getId() + ':' + stock + ':' + need.fallbackStock() + ':' + player.getAdena() + ':' + need.required();
		if (facts.equals(cached.facts) && cached.nextCheck > now) { return Optional.ofNullable(cached.offer); }
		cached.facts = facts; cached.nextCheck = now + TimeUnit.SECONDS.toMillis(_policy.retrySeconds()); cached.offer = null;
		final long targetStock = need.targetStock();
		final int maximumPurchases = _maintenanceAllowed.test(profileId) ? PhantomInventoryMaintenanceIntent.MAXIMUM_OPERATIONS : 1;
		var choices = choices(player, items, stock, perHit, targetStock, 0, maximumPurchases);
		if (choices.isEmpty() && !need.fallback().equals(items))
		{
			final long fallbackStock = need.fallbackStock();
			if (fallbackStock < (long) perHit * _policy.lowWaterHits())
			{
				final var fallback = choices(player, need.fallback(), fallbackStock, perHit, targetStock, 0, maximumPurchases);
				if (!fallback.isEmpty()) { items = need.fallback(); stock = fallbackStock; choices = fallback; }
			}
		}
		final var sources = new ArrayList<PhantomDomainRef>();
		for (int index = 0; index < choices.size(); index++) { final var choice = choices.get(index); sources.add(new PhantomDomainRef("supply.npc", index + ":" + choice.npcId + ':' + choice.objectId + ':' + choice.listId + ':' + choice.itemId + ':' + Math.min(600, choice.count))); }
		final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance().getObjectId(), PhantomNativeTravelActions.point(player), 0);
		long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
		final var receipt = _receipts.find(profileId).orElse(null);
		if (receipt != null && receipt.receipt().state() == PhantomCommerceReceipt.State.INCONSISTENT) { return Optional.empty(); }
		if (receipt != null && receipt.receipt().goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.receipt().goalRevision(), 1)); }
		if (receipt != null && !receipt.receipt().state().terminal()) { return Optional.empty(); }
		if (_offline != null)
		{
			final long wanted = targetStock - stock;
			final boolean productive = items.stream().allMatch(L2jPhantomSupplyJourney::productiveSupply);
			final boolean amplifier = items.stream().allMatch(item -> item.getDefaultAction() == ActionType.SOULSHOT || item.getDefaultAction() == ActionType.SPIRITSHOT);
			final long currentStock = stock;
			cached.offer = _offline.offer(player, root, binding, revision, items, wanted, now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), Long.MAX_VALUE, owner ->
			{
				final var destination = PhantomNativeTravelActions.point(owner);
				final long out = fee(player, binding.field(), destination), back = fee(player, destination, binding.field());
				return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
			}, fees -> _policy.availableBudget(player.getAdena(), fees, 0, productive),
				quote -> _policy.usefulPurchase(amplifier, currentStock, quote.count(), perHit, quote.distance(), player.getMoveSpeed())).orElse(null);
			if (cached.offer != null)
			{
				final var quote = PhantomOfflineSupply.quote(player, cached.offer, owner ->
				{
					final var destination = PhantomNativeTravelActions.point(owner); final long out = fee(player, binding.field(), destination), back = fee(player, destination, binding.field());
					return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
				});
				if (quote.isPresent() && _policy.usefulPurchase(amplifier, stock, quote.orElseThrow().count(), perHit, quote.orElseThrow().distance(), player.getMoveSpeed())
					&& (choices.isEmpty() || quote.orElseThrow().deliveredUnitCost() < choices.getFirst().deliveredUnitCost()
						|| quote.orElseThrow().deliveredUnitCost() == choices.getFirst().deliveredUnitCost() && quote.orElseThrow().distance() <= choices.getFirst().distance)) { return Optional.of(cached.offer); }
				cached.offer = null;
			}
		}
		if (choices.isEmpty())
		{
			if (!need.required()) { return Optional.empty(); }
			cached.offer = shortageOffer(root, player, cached, new PhantomDomainRef("item", Integer.toString(items.getFirst().getId())), shortageReason(player, items), now).orElse(null);
			return Optional.ofNullable(cached.offer);
		}
		final var first = choices.getFirst();
		if (first.count > 600)
		{
			final var operations = PhantomInventoryMaintenanceIntent.purchases(first.npcId, first.objectId, first.listId, first.itemId, first.count, maximumPurchases);
			cached.offer = PhantomInventoryMaintenanceIntent.create(root, binding, operations, revision, player.getAdena() - purchaseReserve(player, ItemData.getInstance().getTemplate(first.itemId)), now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), now, false);
			return Optional.of(cached.offer);
		}
		cached.offer = org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.start(new PhantomGoal(root.goalId(), PhantomCommerceDecision.MAINTAIN_SUPPLIES, PhantomGoalStatus.ACTIVE, root.subject(), new PhantomDomainRef("item", Integer.toString(first.itemId)), first.count, 0, "commerce.buy", sources, root.selectedAnchor(), ACTION, 700, 0, player.getAdena() - purchaseReserve(player, ItemData.getInstance().getTemplate(first.itemId)), now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), Map.of("source.index", 0L), "supplies.native.low_stock", revision, binding.encode()), now);
		return Optional.of(cached.offer);
	}

	private record SupplyNeed(List<ItemTemplate> preferred, List<ItemTemplate> fallback, long stock, long fallbackStock, int perHit, long targetStock, boolean required) { }
	static boolean optionalPotionStockAllowed(boolean deferOptional, boolean ammoNeeded, boolean shotNeeded)
	{
		return !deferOptional && !ammoNeeded && !shotNeeded;
	}
	static long usableShotStock(LongStream stacks, int perHit)
	{
		// Native shot handlers debit one item object at a time.
		return perHit > 0 ? stacks.map(count -> count - count % perHit).sum() : 0;
	}
	private static LongStream stockCounts(Player player, List<ItemTemplate> items)
	{
		return items.stream().mapToLong(item -> player.getInventory().getInventoryItemCount(item.getId(), -1));
	}
	private SupplyNeed supplyNeed(Player player) { return supplyNeed(player, false); }
	private SupplyNeed supplyNeed(Player player, boolean deferOptional)
	{
		final var weapon = player.getActiveWeaponItem();
		if (weapon == null || player.getActiveWeaponInstance() == null || weapon == player.getFistsWeaponItem()) { return null; }
		final var ammunition = _commerce.catalog().supplies().stream().filter(supply -> supply.kinds().contains(PhantomCommerceCatalog.SupplyKind.AMMUNITION)).map(supply -> ItemData.getInstance().getTemplate(supply.itemId())).filter(item -> compatible(player, item)).toList();
		final boolean ammoNeeded = !ammunition.isEmpty() && stockCounts(player, ammunition).sum() < _policy.lowWaterHits();
		final var action = neededShotAction(player, weapon);
		final int shotCount = action == ActionType.SPIRITSHOT ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
		final var shots = compatibleShots(player, weapon, action);
		final long shotStock = usableShotStock(stockCounts(player, shots), shotCount);
		final boolean shotNeeded = shotCount > 0 && !shots.isEmpty() && shotStock < (long) shotCount * _policy.lowWaterHits();
		// Mandatory ammunition and productive amplification must not starve behind an optional potion stock target.
		final boolean optionalPotions = optionalPotionStockAllowed(deferOptional, ammoNeeded, shotNeeded) && _policy.optionalPotionsAllowed(player.getLevel());
		final boolean healing = optionalPotions && _healingItems.stream().mapToLong(item -> player.getInventory().getInventoryItemCount(item.getId(), -1)).sum() < 3;
		final var cpItems = _cpItems.stream().filter(item -> compatible(player, item)).toList();
		final boolean cp = optionalPotions && !healing && !cpItems.isEmpty() && cpItems.stream().mapToLong(item -> player.getInventory().getInventoryItemCount(item.getId(), -1)).sum() < 3;
		final int perHit = healing || ammoNeeded || cp ? 1 : shotCount;
		if (perHit <= 0 || perHit > 100) { return null; }
		final var all = healing ? _healingItems.stream().filter(item -> compatible(player, item)).toList() : ammoNeeded ? ammunition : cp ? cpItems : shots;
		if (all.isEmpty()) { return null; }
		final long allStock = healing || ammoNeeded || cp ? stockCounts(player, all).sum() : shotStock;
		// Existing regular amplification is useful stock; optional blessed preference must not duplicate it.
		if (allStock >= (cp ? 3 : (long) perHit * _policy.lowWaterHits())) { return null; }
		final var blessed = !healing && !ammoNeeded && !cp && action == ActionType.SPIRITSHOT ? all.stream().filter(item -> item instanceof EtcItem etc && etc.isBlessed()).toList() : List.<ItemTemplate>of();
		final var preferred = blessed.isEmpty() ? all : blessed;
		final long preferredStock = blessed.isEmpty() ? allStock : usableShotStock(stockCounts(player, blessed), perHit);
		return new SupplyNeed(preferred, all, preferredStock, allStock, perHit, healing ? 20 : cp ? 25 : _policy.plannedStock(perHit, supplyActionMillis(player, weapon, action)), !healing && !cp);
	}

	private static long supplyActionMillis(Player player, org.l2jmobius.gameserver.model.item.Weapon weapon, ActionType action)
	{
		final long physical = Math.max(1, (long) player.calculateTimeBetweenAttacks() + player.calculateReuseTime(weapon));
		if (action != ActionType.SPIRITSHOT) { return physical; }
		// The same native cast-speed and charged-shot animation bounds as Creature.doCast.
		return player.getAllSkills().stream().filter(skill -> skill.isMagic() && org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.mechanics(skill) != null).mapToLong(skill ->
		{
			final int base = Math.addExact(skill.getHitTime(), skill.getCoolTime());
			final int cast = skill.isStatic() ? base : org.l2jmobius.gameserver.model.stats.Formulas.calcAtkSpd(player, skill, base);
			final long charged = Math.max(base > 550 ? 550 : 1, (long) (cast * .6));
			return Math.max(charged, skill.getReuseDelay());
		}).filter(millis -> millis > 0).min().orElse(physical);
	}

	private Set<Integer> maintenanceNeeds(Player player)
	{
		final var needs = new HashSet<Integer>();
		player.getAllSkills().stream().mapToInt(org.l2jmobius.gameserver.model.skill.Skill::getItemConsumeId).filter(id -> id > 0).forEach(needs::add);
		final var need = supplyNeed(player);
		if (need != null)
		{
			need.fallback().forEach(item ->
			{
				needs.add(item.getId());
				// Direct native inputs for the outstanding product survive maintenance between paid legs.
				for (var recipe : _knowledge.get().recipesProducing(item.getId(), new org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest(4, null)).values())
				{
					final var nativeRecipe = org.l2jmobius.gameserver.data.xml.RecipeData.getInstance().getRecipeList(recipe.recipeListId());
					if (nativeRecipe != null && nativeRecipe.getItemId() == item.getId()) { for (var ingredient : nativeRecipe.getRecipes()) { needs.add(ingredient.getItemId()); } }
				}
			});
		}
		return Set.copyOf(needs);
	}

	private Optional<PhantomGoal> maintenanceProposal(long id, PhantomGoal root, Player player, Cached cached, long now)
	{
		if (now < cached.nextMaintenanceCheck) { return PhantomSupplyIntentStore.bound(cached.maintenanceOffer, root) && matches(cached.maintenanceOffer, player) && alive(cached.maintenanceOffer, now) ? Optional.of(cached.maintenanceOffer) : Optional.empty(); }
		cached.maintenanceOffer = null;
		cached.nextMaintenanceCheck = now + Math.max(30_000, TimeUnit.SECONDS.toMillis(_policy.retrySeconds()));
		if (!_maintenanceAllowed.test(id) || _equipmentWeaponProtected.test(id, root)) { return Optional.empty(); }
		final long slots = player.getInventory().getSize() * 100L / Math.max(1, player.getInventoryLimit()), weight = player.getCurrentLoad() * 100L / Math.max(1, player.getMaxLoad());
		cached.maintenancePressure = inventoryPressure(cached.maintenancePressure, slots, weight);
		final var origin = PhantomNativeTravelActions.point(player); final var needs = maintenanceNeeds(player);
		final var bank = nearestMaintenanceNpc(player, true); final var merchant = nearestMaintenanceNpc(player, false);
		final var operations = new ArrayList<PhantomInventoryMaintenanceIntent.Operation>();
		final var need = supplyNeed(player);
		final var ingredients = warehouseIngredients(player, need, bank);
		final var ownedWeapons = java.util.stream.Stream.concat(player.getInventory().getItems().stream(), player.getWarehouse().getItems().stream())
			.filter(item -> item.getOwnerId() == player.getObjectId() && item.getTemplate() instanceof org.l2jmobius.gameserver.model.item.Weapon && org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.upgrade(player, item.getTemplate()))
			.map(item -> (org.l2jmobius.gameserver.model.item.Weapon) item.getTemplate()).distinct().sorted(org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.preference(player)).limit(8).toList();
		final var bankNeeds = bank == null ? List.<org.l2jmobius.gameserver.model.item.instance.Item>of() : player.getWarehouse().getItems().stream().filter(item -> item.getCount() > 0).sorted(Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).limit(256)
			.filter(item -> item.getOwnerId() == player.getObjectId() && (ingredients.containsKey(item.getId()) || need != null && need.fallback().stream().anyMatch(template -> template.getId() == item.getId()) || org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.upgrade(player, item.getTemplate()) || ownedWeapons.stream().anyMatch(weapon -> neededWeaponResource(player, item.getTemplate(), weapon))))
			.filter(item -> player.getInventory().validateCapacity(item.isStackable() && player.getInventory().getItemByItemId(item.getId()) != null ? 0 : 1) && player.getInventory().validateWeight((long) item.getTemplate().getWeight()))
			.filter(item -> ingredients.isEmpty() || ingredients.containsKey(item.getId())).limit(ingredients.isEmpty() ? 1 : 2).toList();
		final var decisions = new LinkedHashMap<org.l2jmobius.gameserver.model.item.instance.Item, PhantomLootDispositionPolicy.Decision>();
		player.getInventory().getItems().stream().sorted(Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).limit(256).forEach(item -> decisions.put(item, PhantomLootDispositionPolicy.getInstance().evaluate(player, item, needs, false, cached.maintenancePressure)));
		final var receipt = _receipts.find(id).orElse(null);
		if (receipt != null && (!receipt.receipt().state().terminal() || receipt.receipt().state() == PhantomCommerceReceipt.State.INCONSISTENT)) { return Optional.empty(); }
		long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
		if (receipt != null && receipt.receipt().goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.receipt().goalRevision(), 1)); }
		final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance() == null ? 0 : player.getActiveWeaponInstance().getObjectId(), origin, 0);
		if (_offline != null)
		{
			final var sale = _offline.offerSale(player, root, binding, revision, decisions, now, now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), owner ->
			{
				final var destination = PhantomNativeTravelActions.point(owner);
				return travelEstimate(player, origin, destination, true).flatMap(out -> travelEstimate(player, destination, origin, true).map(out::plus));
			});
			if (sale.isPresent()) { cached.maintenanceOffer = sale.orElseThrow(); return sale; }
		}
		final boolean housekeeping = cached.maintenancePressure || player.getAdena() < _policy.minimumAdenaReserve() || PhantomNativeTravelActions.safePreparationTown(player)
			|| need != null && decisions.values().stream().anyMatch(decision -> decision.disposition() == PhantomLootDispositionPolicy.Disposition.SELL_NPC)
			|| decisions.values().stream().anyMatch(decision -> decision.disposition() == PhantomLootDispositionPolicy.Disposition.CRYSTALLIZE);
		long funds = player.getAdena();
		if (housekeeping)
		{
			if (merchant != null && !org.l2jmobius.gameserver.config.custom.MerchantZeroSellPriceConfig.MERCHANT_ZERO_SELL_PRICE)
			{
				final var sale = decisions.entrySet().stream().filter(entry -> entry.getValue().disposition() == PhantomLootDispositionPolicy.Disposition.SELL_NPC).max(Comparator.comparingLong(entry -> Math.multiplyExact(entry.getKey().getReferencePrice() / 2L, entry.getValue().count()))).orElse(null);
				if (sale != null)
				{
					final var item = sale.getKey(); operations.add(new PhantomInventoryMaintenanceIntent.Operation(OperationKind.SELL, merchant.getId(), merchant.getObjectId(), _sellLists.get(merchant.getId()), item.getId(), item.getObjectId(), sale.getValue().count()));
					funds = Math.addExact(funds, Math.multiplyExact(item.getReferencePrice() / 2L, sale.getValue().count()));
				}
			}
			if (bank != null && funds >= 30)
			{
				final var deposit = decisions.entrySet().stream().filter(entry -> entry.getValue().disposition() == PhantomLootDispositionPolicy.Disposition.WAREHOUSE || entry.getValue().disposition() == PhantomLootDispositionPolicy.Disposition.MARKET_RESERVE)
					.filter(entry -> entry.getKey().isDepositable(true) && player.getWarehouse().validateCapacity(entry.getKey().isStackable() && player.getWarehouse().getItemByItemId(entry.getKey().getId()) != null ? 0 : 1))
					.max(Comparator.comparingLong(entry -> Math.multiplyExact((long) entry.getKey().getReferencePrice(), entry.getValue().count()))).orElse(null);
				if (deposit != null) { final var item = deposit.getKey(); operations.add(new PhantomInventoryMaintenanceIntent.Operation(OperationKind.WAREHOUSE_DEPOSIT, bank.getId(), bank.getObjectId(), 0, item.getId(), item.getObjectId(), deposit.getValue().count())); }
			}
			if (bankNeeds.isEmpty() && operations.size() < 3)
			{
				final var crystal = decisions.entrySet().stream().filter(entry -> entry.getValue().disposition() == PhantomLootDispositionPolicy.Disposition.CRYSTALLIZE).findFirst().orElse(null);
				if (crystal != null) { final var item = crystal.getKey(); operations.add(new PhantomInventoryMaintenanceIntent.Operation(OperationKind.CRYSTALLIZE, 0, 0, 0, item.getId(), item.getObjectId(), 1)); }
			}
		}
		long remainingWeight = Math.max(0, (long) player.getMaxLoad() - player.getCurrentLoad());
		final var remainingIngredients = new java.util.HashMap<>(ingredients);
		for (var bankNeed : bankNeeds)
		{
			if (operations.size() >= PhantomInventoryMaintenanceIntent.MAXIMUM_OPERATIONS) { break; }
			final boolean futureResource = ownedWeapons.stream().anyMatch(weapon -> neededWeaponResource(player, bankNeed.getTemplate(), weapon));
			final long wanted = remainingIngredients.getOrDefault(bankNeed.getId(), need != null && need.fallback().stream().anyMatch(item -> item.getId() == bankNeed.getId()) ? Math.max(1, need.targetStock() - need.fallbackStock()) : futureResource ? 600 : 1);
			final long count = warehouseWithdrawalCount(bankNeed.getCount(), wanted, bankNeed.getTemplate().getWeight(), remainingWeight);
			if (count > 0)
			{
				operations.add(new PhantomInventoryMaintenanceIntent.Operation(OperationKind.WAREHOUSE_WITHDRAW, bank.getId(), bank.getObjectId(), 0, bankNeed.getId(), bankNeed.getObjectId(), count));
				remainingWeight -= Math.multiplyExact(count, bankNeed.getTemplate().getWeight());
				if (remainingIngredients.containsKey(bankNeed.getId())) { remainingIngredients.put(bankNeed.getId(), wanted - count); }
			}
		}
		if (operations.isEmpty()) { return Optional.empty(); }
		cached.maintenanceOffer = PhantomInventoryMaintenanceIntent.create(root, binding, operations, revision, player.getAdena(), now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), now, cached.maintenancePressure);
		return Optional.of(cached.maintenanceOffer);
	}

	static long warehouseWithdrawalCount(long stored, long deficit, int weight, long capacity)
	{
		if (stored <= 0 || deficit <= 0 || weight < 0 || capacity < 0) { return 0; }
		return Math.min(600, Math.min(Math.min(stored, deficit), weight == 0 ? Long.MAX_VALUE : capacity / weight));
	}

	private Map<Integer, Long> warehouseIngredients(Player actor, SupplyNeed need, Npc bank)
	{
		if (_offline == null || need == null || bank == null) { return Map.of(); }
		if (actor.getWarehouse().getItems().stream().anyMatch(item -> item.getOwnerId() == actor.getObjectId() && item.getCount() > 0 && need.fallback().stream().anyMatch(product -> product.getId() == item.getId()))) { return Map.of(); }
		final var origin = PhantomNativeTravelActions.point(actor);
		final var bankPoint = new PhantomNavigationPoint(bank.getX(), bank.getY(), bank.getZ(), bank.getInstanceId());
		final long outBank = fee(actor, origin, bankPoint), backBank = fee(actor, bankPoint, origin);
		if (outBank < 0 || backBank < 0) { return Map.of(); }
		final var choices = choices(actor, need.fallback(), need.fallbackStock(), need.perHit(), need.targetStock(), 0, 1);
		return _offline.warehouseIngredients(actor, need.fallback(), Math.addExact(outBank, backBank), owner ->
		{
			final var destination = PhantomNativeTravelActions.point(owner); final long out = fee(actor, origin, destination), back = fee(actor, destination, origin);
			return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
		}, fees -> _policy.availableBudget(actor.getAdena(), fees, 0, need.fallback().stream().allMatch(L2jPhantomSupplyJourney::productiveSupply)),
			quote -> _policy.usefulPurchase(true, need.fallbackStock(), quote.count(), need.perHit(), quote.distance(), actor.getMoveSpeed())
				&& (choices.isEmpty() || quote.deliveredUnitCost() <= choices.getFirst().deliveredUnitCost()));
	}

	private boolean neededWeaponResource(Player player, ItemTemplate item, org.l2jmobius.gameserver.model.item.Weapon weapon)
	{
		if (!compatible(player, item, weapon)) { return false; }
		final boolean ammunition = item instanceof EtcItem etc && (etc.getItemType() == EtcItemType.ARROW || etc.getItemType() == EtcItemType.BOLT);
		final var action = shotActions(player).getFirst();
		if (!ammunition && (player.getLevel() < 20 || item.getDefaultAction() != action)) { return false; }
		final int perHit = ammunition ? 1 : action == ActionType.SPIRITSHOT ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
		if (perHit <= 0) { return false; }
		final var counts = player.getInventory().getItems().stream().filter(owned -> compatible(player, owned.getTemplate(), weapon)
			&& (ammunition ? owned.getEtcItem() != null && (owned.getEtcItem().getItemType() == EtcItemType.ARROW || owned.getEtcItem().getItemType() == EtcItemType.BOLT)
				: owned.getTemplate().getDefaultAction() == action)).mapToLong(owned -> owned.getCount());
		final long stock = ammunition ? counts.sum() : usableShotStock(counts, perHit);
		return stock < (long) perHit * _policy.lowWaterHits();
	}

	private Npc nearestMaintenanceNpc(Player player, boolean warehouse)
	{
		final var origin = PhantomNativeTravelActions.point(player);
		return (warehouse ? _warehouses : _merchants).stream().filter(spawn -> player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z()) <= _navigation.policy().maximumRouteDistance()).sorted(Comparator.comparingDouble(spawn -> player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z()))).limit(16)
			.map(spawn -> warehouse ? warehouseAt(spawn) : merchantAt(spawn)).filter(java.util.Objects::nonNull).filter(npc -> warehouse || _sellLists.containsKey(npc.getId()))
			.filter(npc -> { final long out = fee(player, origin, new PhantomNavigationPoint(npc.getX(), npc.getY(), npc.getZ(), npc.getInstanceId())); return out >= 0 && out <= player.getAdena(); }).findFirst().orElse(null);
	}
	private static Npc warehouseAt(SpawnFact spawn)
	{
		final var region = World.getInstance().getRegion(spawn.x(), spawn.y(), spawn.z());
		return region == null ? null : region.getVisibleObjects().stream().filter(object -> object instanceof Npc).map(object -> (Npc) object).filter(npc -> npc.isWarehouse() && npc.getId() == spawn.npcId() && npc.getInstanceId() == 0 && npc.isSpawned() && !npc.isAlikeDead() && Math.hypot((long) npc.getX() - spawn.x(), (long) npc.getY() - spawn.y()) <= 200).findFirst().orElse(null);
	}

	private Optional<PhantomGoal> readySaProposal(long id, PhantomGoal root, Player player, Cached cached, long now)
	{
		synchronized (cached)
		{
			if (_upgrades == null || _readySaOffers.isEmpty()) { return Optional.empty(); }
			if (cached.saOffer != null && cached.goal != null && cached.goal.revision() >= cached.saOffer.revision()) { cached.saOffer = null; }
			final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance() == null ? 0 : player.getActiveWeaponInstance().getObjectId(), PhantomNativeTravelActions.point(player), 0);
			final var retained = cachedReadySa(cached.saOffer, root, binding, now);
			if (retained.isPresent()) { return retained; }
			cached.saOffer = null;
			if (now < cached.nextSaCheck) { return Optional.empty(); }
			cached.nextSaCheck = now + TimeUnit.SECONDS.toMillis(_policy.retrySeconds());
			final var receipt = _receipts.find(id).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
			if (receipt != null && (!receipt.state().terminal() || receipt.state() == PhantomCommerceReceipt.State.INCONSISTENT)) { return Optional.empty(); }
			long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
			if (receipt != null && receipt.goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.goalRevision(), 1)); }
			final var counters = _blacksmiths.stream().map(spawn ->
			{
				final var region = World.getInstance().getRegion(spawn.x(), spawn.y(), spawn.z());
				return region == null ? null : region.getVisibleObjects().stream().filter(o -> o instanceof Npc npc && npc.getId() == spawn.npcId() && npc.isSpawned() && !npc.isAlikeDead() && npc.getInstanceId() == 0 && player.isInsideRadius3D(npc, Npc.INTERACTION_DISTANCE)).map(o -> (Npc) o).findFirst().orElse(null);
			}).filter(java.util.Objects::nonNull).distinct().toList();
			cached.saOffer = org.l2jmobius.gameserver.phantoms.economy.PhantomReadySa.proposal(player, root, binding, revision, now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), _policy.minimumAdenaReserve(), _readySaOffers, counters).orElse(null);
			return Optional.ofNullable(cached.saOffer);
		}
	}

	/** Scoring and execution read the same proposal; only accepted children own durable effects. */
	private static Optional<PhantomGoal> cachedReadySa(PhantomGoal offer, PhantomGoal root, Binding current, long now)
	{
		if (!PhantomSupplyIntentStore.readySa(offer) || offer.status() != PhantomGoalStatus.ACTIVE || !PhantomSupplyIntentStore.bound(offer, root) || !alive(offer, now)) { return Optional.empty(); }
		final var previous = Binding.parse(offer);
		return previous.rootRevision() == current.rootRevision() && previous.actorObjectId() == current.actorObjectId() && previous.classId() == current.classId() && previous.classIndex() == current.classIndex() && previous.weaponObjectId() == current.weaponObjectId() ? Optional.of(offer) : Optional.empty();
	}

	private Optional<PhantomGoal> equipmentProposal(long id, PhantomGoal root, Player player, Cached cached, long now, EquipmentNeeds needs, boolean requiredOnly)
	{
		if (_progression == null) { return Optional.empty(); }
		final boolean weaponProtected = _equipmentWeaponProtected.test(id, root);
		final var inventory = player.getInventory();
		final int paperdoll = java.util.stream.IntStream.range(0, Inventory.PAPERDOLL_TOTALSLOTS).map(slot ->
		{
			final var item = inventory.getPaperdollItem(slot);
			return item == null ? 0 : 31 * item.getObjectId() + item.getEnchantLevel();
		}).reduce(1, (left, right) -> 31 * left + right);
		final String facts = root.goalId() + ":" + root.revision() + ':' + player.getActiveClass() + ':' + player.getLevel() + ':' + player.getExpertiseLevel() + ':'
			+ paperdoll + ':'
			+ inventory.getSize() + ':' + player.getClassIndex() + ':' + weaponProtected + ':' + needs + ':' + requiredOnly;
		if (facts.equals(cached.equipmentFacts) && now < cached.nextEquipmentCheck) { return Optional.ofNullable(cached.equipmentOffer); }
		cached.equipmentFacts = facts; cached.nextEquipmentCheck = now + TimeUnit.SECONDS.toMillis(_policy.retrySeconds()); cached.equipmentOffer = null; cached.equipmentRequired = false;
		if (!requiredOnly) { cached.gearMaterials = null; }
		final var targetGrade = PhantomNativeEquipmentPolicy.targetGrade(player.getLevel(), player.getExpertiseLevel());
		final var upgrades = new java.util.HashMap<ItemTemplate, Optional<PhantomNativeEquipmentPolicy.Upgrade>>();
		final java.util.function.Function<ItemTemplate, Optional<PhantomNativeEquipmentPolicy.Upgrade>> upgrade = item ->
			upgrades.computeIfAbsent(item, template -> Optional.ofNullable(PhantomNativeEquipmentPolicy.evaluateUpgrade(player, template)));
		final java.util.function.Function<ItemTemplate, Need> priority = item ->
		{
			final var slot = needs.addressedBy(item);
			return slot == Need.IMPROVEMENT ? upgrade.apply(item).map(PhantomNativeEquipmentPolicy.Upgrade::need).orElse(slot) : slot;
		};
		final Predicate<ItemTemplate> relevant = item ->
		{
			if (weaponProtected && item instanceof org.l2jmobius.gameserver.model.item.Weapon || upgrade.apply(item).isEmpty()) { return false; }
			if (!needs.required() && !requiredOnly) { return true; }
			final var need = priority.apply(item);
			return need == Need.CRITICAL || need == Need.REQUIRED && item.getCrystalType().getLevel() >= targetGrade.getLevel() - 1;
		};
		final var preference = Comparator.comparing(priority, Comparator.reverseOrder())
			.thenComparing(Comparator.comparingDouble((ItemTemplate item) -> upgrade.apply(item).orElseThrow().relativeGain()).reversed())
			.thenComparingInt(ItemTemplate::getId);
		final var owned = inventory.getItems().stream().filter(item -> !item.isEquipped() && item.getOwnerId() == player.getObjectId())
			.filter(item -> relevant.test(item.getTemplate()))
			.sorted(Comparator.comparing(item -> item.getTemplate(), preference)).toList();
		final var candidates = new LinkedHashMap<ItemTemplate, Item>();
		owned.forEach(item -> candidates.putIfAbsent(item.getTemplate(), item));
		final var paid = new ArrayList<ItemTemplate>();
		_equipment.stream().filter(item -> item.getCrystalType().getLevel() <= targetGrade.getLevel())
			.filter(item -> _commerce.catalog().findBuyOffers(item.getId(), 0, 256).values().stream().anyMatch(offer -> !offer.limitedStock() && offer.price() > 0 && offer.price() <= player.getAdena() - _policy.minimumAdenaReserve()))
			.filter(relevant)
			.forEach(paid::add);
		if (_offline != null) { _offline.equipmentOffers(player).stream().filter(relevant).forEach(paid::add); }
		paid.stream().distinct().sorted(preference).limit(24).forEach(item -> candidates.putIfAbsent(item, null));
		final long ownedTypes = candidates.values().stream().filter(java.util.Objects::nonNull).count();
		final var ranked = candidates.entrySet().stream().map(entry -> quoteEquipment(root, player, cached, now, entry.getKey(), entry.getValue(),
			priority.apply(entry.getKey()), upgrade.apply(entry.getKey()).orElseThrow().relativeGain())).filter(java.util.Objects::nonNull)
			.limit(ownedTypes + 8)
			.sorted(Comparator.comparing(GearChoice::need, Comparator.reverseOrder()).thenComparing(choice -> choice.owned() == null)
				.thenComparing(Comparator.comparingDouble(GearChoice::value).reversed()).thenComparingInt(choice -> choice.item().getId())).toList();
		if (!requiredOnly && ranked.isEmpty() && _offline != null && needs.weapon() != Need.CRITICAL)
		{
			final var origin = PhantomNativeTravelActions.point(player);
			final var missing = _offline.neededIngredients(player, candidates.keySet().stream().limit(4).toList(), maker ->
			{
				final var destination = PhantomNativeTravelActions.point(maker);
				final long out = fee(player, origin, destination), back = fee(player, destination, origin);
				return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
			}, fees -> _policy.availableBudget(player.getAdena(), fees, 0, false));
			if (!missing.isEmpty()) { cached.gearMaterials = new GearMaterials(player.getObjectId(), player.getActiveClass(), player.getClassIndex(), now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), missing); }
		}
		final int farmNpc = PhantomBackgroundGoalSpec.parse(root).npcId();
		final var drops = PhantomNativeEquipmentPolicy.farmDrops(player, _knowledge.get(), farmNpc, weaponProtected);
		for (var choice : ranked)
		{
			final var item = choice.item(); final var ownedItem = choice.owned(); final var offline = choice.offline(); final var gearChoices = choice.npc();
			if (ownedItem == null && choice.need() != Need.CRITICAL)
			{
				final var drop = drops.stream().filter(candidate -> candidate.itemId() == item.getId()).findFirst().orElse(null);
				final var quote = choice.quote();
				if (drop != null && quote != null && preferFarmDrop(drop.stockWeight(), quote.deliveredUnitCost(), quote.distance(), player.getAdena(), player.getMoveSpeed(), _policy.journeyMinutes()))
				{
					if (cached.farmGearItem == 0)
					{
						cached.farmGearItem = drop.itemId(); cached.farmGearUntil = now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes());
						final var recorder = org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder.getInstance();
						if (recorder.isRecording()) { recorder.record(id, "GEAR_SOURCE", drop.kind().name(), "farm.loot", "item=" + drop.itemId() + ";npc=" + farmNpc, 0, root.goalId(), root.revision()); }
					}
					if (cached.farmGearItem == drop.itemId() && now < cached.farmGearUntil) { return Optional.empty(); }
				}
			}
			cached.equipmentRequired = choice.need() != Need.IMPROVEMENT;
			final long reserve = ownedItem != null ? 0 : offline != null ? offline.expenseBudget() : gearChoices.getFirst().price;
			if (item instanceof org.l2jmobius.gameserver.model.item.Weapon weapon && weapon.isRange())
			{
				final var charges = _commerce.catalog().supplies().stream().filter(value -> value.kinds().contains(PhantomCommerceCatalog.SupplyKind.AMMUNITION)).map(value -> ItemData.getInstance().getTemplate(value.itemId())).filter(value -> compatible(player, value, weapon)).toList();
				final long stock = charges.stream().mapToLong(value -> player.getInventory().getInventoryItemCount(value.getId(), -1)).sum();
				if (stock < _policy.lowWaterHits())
				{
					final var supplies = choices(player, charges, stock, 1, Math.min(600, _policy.targetHits()), reserve);
					if (supplies.isEmpty())
					{
						cached.equipmentOffer = offlineSupplyOffer(root, player, cached, charges, _policy.targetHits() - stock, weapon, reserve, now);
						if (cached.equipmentOffer != null) { return Optional.of(cached.equipmentOffer); }
						continue;
					}
					cached.equipmentOffer = equipmentOffer(root, player, cached, supplies, Map.of("equipment.weapon", (long) weapon.getId(), "equipment.reserve", reserve), 0, now);
					return Optional.ofNullable(cached.equipmentOffer);
				}
			}
			if (item instanceof org.l2jmobius.gameserver.model.item.Weapon weapon && player.getLevel() >= 20)
			{
				final var action = shotActions(player).getFirst(); final int perHit = action == ActionType.SPIRITSHOT ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
				if (perHit <= 0 || perHit > 100) { continue; }
				final var shots = _commerce.catalog().supplies().stream().filter(value -> value.kinds().contains(PhantomCommerceCatalog.SupplyKind.SHOT)).map(value -> ItemData.getInstance().getTemplate(value.itemId())).filter(value -> value.getDefaultAction() == action && compatible(player, value, weapon)).toList();
				final long stock = shots.stream().mapToLong(value -> player.getInventory().getInventoryItemCount(value.getId(), -1)).sum();
				if (stock < (long) perHit * _policy.lowWaterHits())
				{
					final var blessed = action == ActionType.SPIRITSHOT ? shots.stream().filter(value -> value instanceof EtcItem etc && etc.isBlessed()).toList() : List.<ItemTemplate>of();
					var supplies = choices(player, blessed.isEmpty() ? shots : blessed, stock, perHit, Math.min(600, (long) perHit * _policy.targetHits()), reserve);
					if (supplies.isEmpty() && !blessed.isEmpty()) { supplies = choices(player, shots, stock, perHit, Math.min(600, (long) perHit * _policy.targetHits()), reserve); }
					if (supplies.isEmpty())
					{
						final long wanted = Math.min(600, (long) perHit * _policy.targetHits()) - stock;
						cached.equipmentOffer = offlineSupplyOffer(root, player, cached, blessed.isEmpty() ? shots : blessed, wanted, weapon, reserve, now);
						if (cached.equipmentOffer == null && !blessed.isEmpty()) { cached.equipmentOffer = offlineSupplyOffer(root, player, cached, shots, wanted, weapon, reserve, now); }
						if (cached.equipmentOffer != null) { return Optional.of(cached.equipmentOffer); }
						continue;
					}
					cached.equipmentOffer = equipmentOffer(root, player, cached, supplies, Map.of("equipment.weapon", (long) weapon.getId(), "equipment.reserve", reserve), 0, now);
					return Optional.ofNullable(cached.equipmentOffer);
				}
			}
			cached.equipmentOffer = offline != null ? offline : equipmentOffer(root, player, cached, gearChoices, ownedItem == null ? Map.of() : Map.of("equipment.owned", (long) ownedItem.getObjectId()), item.getId(), now);
			return Optional.ofNullable(cached.equipmentOffer);
		}
		if (!requiredOnly && _upgrades != null && !needs.required())
		{
			cached.equipmentRequired = false;
			final var receipt = _receipts.find(id).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
			if (receipt == null || receipt.state().terminal() && receipt.state() != PhantomCommerceReceipt.State.INCONSISTENT)
			{
				long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
				if (receipt != null && receipt.goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.goalRevision(), 1)); }
				final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance() == null ? 0 : player.getActiveWeaponInstance().getObjectId(), PhantomNativeTravelActions.point(player), 0);
				cached.equipmentOffer = _upgrades.automaticEnchant(player, root, binding, revision, now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), _policy.minimumAdenaReserve()).orElse(null);
				if (cached.equipmentOffer != null) { return Optional.of(cached.equipmentOffer); }
			}
		}
		if (needs.required())
		{
			cached.equipmentRequired = true;
			final String reason = player.getAdena() <= _policy.minimumAdenaReserve() ? "supplies.gear.no_adena.income_farm" : "supplies.gear.unavailable_offer.income_farm";
			cached.equipmentOffer = shortageOffer(root, player, cached, new PhantomDomainRef("equipment.grade", targetGrade.name().toLowerCase(java.util.Locale.ROOT)), reason, now).orElse(null);
			return Optional.ofNullable(cached.equipmentOffer);
		}
		return Optional.empty();
	}

	private record GearChoice(ItemTemplate item, Item owned, List<Choice> npc, PhantomGoal offline, PhantomOfflineSupply.AcquisitionQuote quote, Need need, double value) { }
	private record GearMaterials(int objectId, int activeClass, int classIndex, long deadline, Set<Integer> items)
	{
		private boolean valid(Player player, long now)
		{
			return now < deadline && player.getObjectId() == objectId && player.getActiveClass() == activeClass && player.getClassIndex() == classIndex;
		}
	}

	private GearChoice quoteEquipment(PhantomGoal root, Player player, Cached cached, long now, ItemTemplate item, Item owned, Need need, double gain)
	{
		if (owned != null) { return new GearChoice(item, owned, List.of(), null, null, need, gain); }
		final var npc = choices(player, List.of(item), 0, 1, 1);
		final var npcQuote = npcGearQuote(npc);
		final var offer = offlineSupplyOffer(root, player, cached, List.of(item), 1, null, 0, now);
		final var marketQuote = offer == null ? null : offlineGearQuote(player, offer);
		final boolean market = PhantomOfflineSupply.preferEquipment(marketQuote, npcQuote);
		final var quote = market ? marketQuote : npcQuote;
		if (quote == null) { return null; }
		final double cost = quote.deliveredUnitCost() / Math.max(1, player.getAdena());
		final double travel = 2 * quote.distance() / Math.max(1, player.getMoveSpeed());
		return new GearChoice(item, null, npc, market ? offer : null, quote, need, gain / (1 + cost + travel / 60));
	}

	private static PhantomOfflineSupply.AcquisitionQuote npcGearQuote(List<Choice> npcChoices)
	{
		return npcChoices.isEmpty() ? null : new PhantomOfflineSupply.AcquisitionQuote(npcChoices.getFirst().price, npcChoices.getFirst().fees, 0, 1, npcChoices.getFirst().distance);
	}

	private PhantomOfflineSupply.AcquisitionQuote offlineGearQuote(Player player, PhantomGoal offer)
	{
		final var field = PhantomNativeTravelActions.point(player);
		return PhantomOfflineSupply.quote(player, offer, owner ->
		{
			final var destination = PhantomNativeTravelActions.point(owner);
			final long out = fee(player, field, destination), back = fee(player, destination, field);
			return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
		}).orElse(null);
	}

	static boolean preferFarmDrop(double stockWeight, double deliveredAdena, double distance, long wallet, double moveSpeed, int journeyMinutes)
	{
		if (!(stockWeight > 0 && stockWeight <= 1 && Double.isFinite(deliveredAdena) && deliveredAdena > 0
			&& Double.isFinite(distance) && distance >= 0 && wallet > 0 && Double.isFinite(moveSpeed) && moveSpeed > 0)) { return false; }
		// Compare only within one normal preparation window. The hunt earns XP, SP and loot while waiting for the gear.
		final double window = journeyMinutes * 60d;
		final double hunt = 12 / stockWeight;
		return hunt <= window && hunt * 0.5 <= 2 * distance / moveSpeed + window * Math.min(1, deliveredAdena / wallet);
	}

	private PhantomGoal offlineSupplyOffer(PhantomGoal root, Player player, Cached cached, List<ItemTemplate> items, long wanted, org.l2jmobius.gameserver.model.item.Weapon prospectiveWeapon, long equipmentReserve, long now)
	{
		if (_offline == null || items.isEmpty() || wanted <= 0) { return null; }
		final var receipt = _receipts.find(Long.parseLong(root.subject().key())).orElse(null);
		if (receipt != null && (!receipt.receipt().state().terminal() || receipt.receipt().state() == PhantomCommerceReceipt.State.INCONSISTENT)) { return null; }
		long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
		if (receipt != null && receipt.receipt().goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.receipt().goalRevision(), 1)); }
		final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance() == null ? 0 : player.getActiveWeaponInstance().getObjectId(), PhantomNativeTravelActions.point(player), 0, prospectiveWeapon == null ? 0 : prospectiveWeapon.getId(), equipmentReserve);
		final boolean productive = items.stream().allMatch(L2jPhantomSupplyJourney::productiveSupply);
		return _offline.offer(player, root, binding, revision, items, wanted, now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), Long.MAX_VALUE, owner ->
		{
			final var destination = PhantomNativeTravelActions.point(owner); final long out = fee(player, binding.field(), destination), back = fee(player, destination, binding.field());
			return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
		}, fees -> _policy.availableBudget(player.getAdena(), fees, equipmentReserve, productive)).orElse(null);
	}

	private String shortageReason(Player player, List<ItemTemplate> items)
	{
		final var offers = items.stream().flatMap(item -> _commerce.catalog().findBuyOffers(item.getId(), 0, 256).values().stream()).filter(offer -> !offer.limitedStock() && offer.price() > 0).toList();
		if (offers.isEmpty()) { return "supplies.stock.unavailable_offer.income_farm"; }
		if (offers.stream().noneMatch(offer -> offer.price() <= _policy.availableBudget(player.getAdena(), 0, 0, true))) { return "supplies.stock.no_adena.income_farm"; }
		return "supplies.stock.too_far_or_unavailable.income_farm";
	}

	/** A failed child records the continuing economic objective while the existing farm root earns the next budget. */
	private Optional<PhantomGoal> shortageOffer(PhantomGoal root, Player player, Cached cached, PhantomDomainRef target, String reason, long now)
	{
		final var receipt = _receipts.find(Long.parseLong(root.subject().key())).orElse(null);
		if (receipt != null && (!receipt.receipt().state().terminal() || receipt.receipt().state() == PhantomCommerceReceipt.State.INCONSISTENT)) { return Optional.empty(); }
		long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
		if (receipt != null && receipt.receipt().goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.receipt().goalRevision(), 1)); }
		final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance() == null ? 0 : player.getActiveWeaponInstance().getObjectId(), PhantomNativeTravelActions.point(player), 0);
		return Optional.of(new PhantomGoal(root.goalId(), PhantomCommerceDecision.MAINTAIN_SUPPLIES, PhantomGoalStatus.ACTIVE, root.subject(), target, 1, 0, "income.farm", List.of(), root.selectedAnchor(), ACTION, 700, 0, 0, now + TimeUnit.SECONDS.toMillis(_policy.retrySeconds()), Map.of(), reason, revision, binding.encode()));
	}

	private boolean weaponResources(Player player, org.l2jmobius.gameserver.model.item.Weapon weapon)
	{
		if (weapon == null) { return false; }
		if (weapon.isRange() && player.getInventory().getItems().stream().filter(item -> item.getEtcItem() != null && (item.getEtcItem().getItemType() == EtcItemType.ARROW || item.getEtcItem().getItemType() == EtcItemType.BOLT) && compatible(player, item.getTemplate(), weapon)).mapToLong(item -> item.getCount()).sum() < _policy.lowWaterHits()) { return false; }
		if (player.getLevel() < 20) { return true; }
		final var action = shotActions(player).getFirst(); final int perHit = action == ActionType.SPIRITSHOT ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
		final var counts = player.getInventory().getItems().stream()
			.filter(item -> item.getTemplate().getDefaultAction() == action && compatible(player, item.getTemplate(), weapon)).mapToLong(item -> item.getCount());
		return perHit > 0 && usableShotStock(counts, perHit) >= (long) perHit * _policy.lowWaterHits();
	}

	private PhantomGoal equipmentOffer(PhantomGoal root, Player player, Cached cached, List<Choice> choices, Map<String, Long> preparation, int ownedTemplate, long now)
	{
		final var receipt = _receipts.find(Long.parseLong(root.subject().key())).orElse(null);
		if (receipt != null && (receipt.receipt().state() == PhantomCommerceReceipt.State.INCONSISTENT || !receipt.receipt().state().terminal())) { return null; }
		long revision = cached.goal == null ? 0 : Math.addExact(cached.goal.revision(), 1);
		if (receipt != null && receipt.receipt().goalId() == root.goalId()) { revision = Math.max(revision, Math.addExact(receipt.receipt().goalRevision(), 1)); }
		final var sources = new ArrayList<PhantomDomainRef>();
		for (int index = 0; index < choices.size(); index++) { final var value = choices.get(index); sources.add(new PhantomDomainRef("supply.npc", index + ":" + value.npcId + ':' + value.objectId + ':' + value.listId + ':' + value.itemId + ':' + value.count)); }
		final boolean owned = preparation.containsKey("equipment.owned");
		if (owned) { sources.add(new PhantomDomainRef("supply.owned", Long.toString(preparation.get("equipment.owned")))); }
		final var constraints = new LinkedHashMap<>(preparation); constraints.put("source.index", 0L);
		final int target = owned ? ownedTemplate : choices.getFirst().itemId;
		final var binding = new Binding(root.revision(), player.getObjectId(), player.getActiveClass(), player.getClassIndex(), player.getActiveWeaponInstance() == null ? 0 : player.getActiveWeaponInstance().getObjectId(), PhantomNativeTravelActions.point(player), 0);
		return org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.start(new PhantomGoal(root.goalId(), PhantomCommerceDecision.MAINTAIN_SUPPLIES, PhantomGoalStatus.ACTIVE, root.subject(), new PhantomDomainRef("item", Integer.toString(target)), owned ? 1 : choices.getFirst().count, 0, owned ? "equipment.owned" : "commerce.buy", sources, root.selectedAnchor(), ACTION, 700, 0, Math.max(0, player.getAdena() - purchaseReserve(player, ItemData.getInstance().getTemplate(target)) - preparation.getOrDefault("equipment.reserve", 0L)), now + TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()), constraints, "supplies.equipment.prepare", revision, binding.encode()), now);
	}

	private long purchaseReserve(Player player, ItemTemplate item)
	{
		return player.getAdena() - _policy.availableBudget(player.getAdena(), 0, 0, productiveSupply(item));
	}
	private static boolean productiveSupply(ItemTemplate item)
	{
		return item != null && (healingPotion(item) || cpPotion(item) || item.getDefaultAction() == ActionType.SOULSHOT || item.getDefaultAction() == ActionType.SPIRITSHOT || item instanceof EtcItem etc && (etc.getItemType() == EtcItemType.ARROW || etc.getItemType() == EtcItemType.BOLT));
	}

	public static boolean compatible(Player player, ItemTemplate item)
	{
		if (item instanceof org.l2jmobius.gameserver.model.item.Weapon || item instanceof org.l2jmobius.gameserver.model.item.Armor) { return org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.compatible(player, item); }
		return compatible(player, item, player == null ? null : player.getActiveWeaponItem());
	}
	private static boolean compatible(Player player, ItemTemplate item, org.l2jmobius.gameserver.model.item.Weapon weapon)
	{
		if (player == null || weapon == null || !(item instanceof EtcItem etc) || !item.isStackable()) { return false; }
		if (healingPotion(item) || cpPotion(item)) { return ItemHandler.getInstance().getHandler(etc) != null && item.checkCondition(player, player, false); }
		if (etc.getItemType() == EtcItemType.ARROW || etc.getItemType() == EtcItemType.BOLT)
		{
			return item.getCrystalTypePlus() == weapon.getCrystalTypePlus() && (weapon.isBow() && etc.getItemType() == EtcItemType.ARROW || weapon.isCrossBow() && etc.getItemType() == EtcItemType.BOLT);
		}
		return item.getCrystalType() == weapon.getCrystalTypePlus() && (item.getDefaultAction() == ActionType.SOULSHOT || item.getDefaultAction() == ActionType.SPIRITSHOT) && ItemHandler.getInstance().getHandler(etc) != null;
	}

	private static List<ActionType> shotActions(Player player)
	{
		if (player.isMageClass()) { return List.of(ActionType.SPIRITSHOT); }
		final boolean magic = player.getAllSkills().stream().anyMatch(skill -> !skill.isPassive() && skill.isMagic() && (skill.isDamage() || skill.hasNegativeEffect()));
		return magic ? List.of(ActionType.SOULSHOT, ActionType.SPIRITSHOT) : List.of(ActionType.SOULSHOT);
	}

	private ActionType neededShotAction(Player player, org.l2jmobius.gameserver.model.item.Weapon weapon)
	{
		final var actions = shotActions(player);
		for (ActionType action : actions)
		{
			final int consumed = action == ActionType.SPIRITSHOT ? weapon.getSpiritShotCount() : weapon.getSoulShotCount();
			if (consumed <= 0) { continue; }
			final var items = compatibleShots(player, weapon, action);
			if (!items.isEmpty() && usableShotStock(stockCounts(player, items), consumed) < (long) consumed * _policy.lowWaterHits()) { return action; }
		}
		return actions.getFirst();
	}

	private List<ItemTemplate> compatibleShots(Player player, org.l2jmobius.gameserver.model.item.Weapon weapon, ActionType action)
	{
		return _commerce.catalog().supplies().stream().filter(supply -> supply.kinds().contains(PhantomCommerceCatalog.SupplyKind.SHOT))
			.map(supply -> ItemData.getInstance().getTemplate(supply.itemId()))
			.filter(item -> item.getDefaultAction() == action && compatible(player, item, weapon)).toList();
	}

	private static boolean healingPotion(ItemTemplate item)
	{
		return item instanceof EtcItem etc && item.isStackable() && "ItemSkills".equals(etc.getHandlerName()) && item.getSkills() != null
			&& java.util.Arrays.stream(item.getSkills()).allMatch(holder -> holder.getSkillLevel() > 0 && holder.getSkillLevel() <= org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getMaxLevel(holder.getSkillId()))
			&& java.util.Arrays.stream(item.getSkills()).anyMatch(holder -> holder.getSkill() != null && holder.getSkill().isHealingPotionSkill());
	}

	private static boolean cpPotion(ItemTemplate item)
	{
		if (!(item instanceof EtcItem etc) || (item.getId() != 5591 && item.getId() != 5592) || !item.isStackable() || !"ItemSkills".equals(etc.getHandlerName())) { return false; }
		final var skills = item.getSkills(); final int expectedLevel = item.getId() == 5591 ? 1 : 2;
		return skills != null && skills.length == 1 && skills[0].getSkillId() == 2166 && skills[0].getSkillLevel() == expectedLevel && skills[0].getSkill() != null && skills[0].getSkill().hasEffectType(org.l2jmobius.gameserver.model.effects.EffectType.CPHEAL);
	}

	private List<Choice> choices(Player player, List<ItemTemplate> items, long stock, int perHit, long targetStock)
	{
		return choices(player, items, stock, perHit, targetStock, 0);
	}
	private List<Choice> choices(Player player, List<ItemTemplate> items, long stock, int perHit, long targetStock, long equipmentReserve)
	{
		return choices(player, items, stock, perHit, targetStock, equipmentReserve, 1);
	}
	private List<Choice> choices(Player player, List<ItemTemplate> items, long stock, int perHit, long targetStock, long equipmentReserve, int maximumPurchases)
	{
		return choices(player, items, stock, perHit, targetStock, equipmentReserve, maximumPurchases, PhantomNativeTravelActions.point(player));
	}
	private List<Choice> choices(Player player, List<ItemTemplate> items, long stock, int perHit, long targetStock, long equipmentReserve, int maximumPurchases, PhantomNavigationPoint returnPoint)
	{
		final var choices = new ArrayList<Choice>();
		final long wanted = targetStock - stock;
		for (var item : items)
		{
			for (var offer : _commerce.catalog().findBuyOffers(item.getId(), 0, 256).values())
			{
				if (offer.limitedStock() || offer.price() <= 0) { continue; }
				for (var spawn : _merchants.stream().filter(value -> offer.npcIds().contains(value.npcId())).limit(32).toList())
				{
					final Merchant merchant = merchantAt(spawn);
					if (merchant == null || merchant.getMpc() == null || merchant.getMpc().getCastleTaxRate() != 0) { continue; }
					final var destination = new PhantomNavigationPoint(merchant.getX(), merchant.getY(), merchant.getZ(), merchant.getInstanceId());
					final long outbound = fee(player, PhantomNativeTravelActions.point(player), destination), returning = fee(player, destination, returnPoint);
					if (outbound < 0 || returning < 0) { continue; }
					final long budget = _policy.availableBudget(player.getAdena(), Math.addExact(outbound, returning), equipmentReserve, productiveSupply(item));
					final long price = (long) (offer.price() * (1 + merchant.getMpc().getBaseTaxRate()));
					if (price <= 0 || budget < price) { continue; }
					final long count = _policy.purchaseCount(wanted, budget, price, item.getWeight(), player.getCurrentLoad(), player.getMaxLoad(), maximumPurchases);
					final boolean optionalAmplifier = item.getDefaultAction() == ActionType.SOULSHOT || item.getDefaultAction() == ActionType.SPIRITSHOT;
					if (!_policy.usefulPurchase(optionalAmplifier, stock, count, perHit, player.calculateDistance3D(merchant), player.getMoveSpeed()) || !mobilePurchase(player, item, Math.min(600, count))) { continue; }
					choices.add(new Choice(merchant.getId(), merchant.getObjectId(), offer.listId(), item.getId(), count, player.calculateDistance3D(merchant), price, Math.addExact(outbound, returning)));
				}
			}
		}
		final var ordered = choices.stream().distinct().sorted(Comparator.comparingInt((Choice choice) -> healingPotency(ItemData.getInstance().getTemplate(choice.itemId))).reversed().thenComparingDouble(Choice::deliveredUnitCost).thenComparingDouble(Choice::distance).thenComparingInt(Choice::npcId).thenComparingInt(Choice::listId)).toList();
		if (ordered.isEmpty()) { return List.of(); }
		final int itemId = ordered.getFirst().itemId;
		final var unique = new LinkedHashMap<Integer, Choice>();
		for (var choice : ordered) { if (choice.itemId == itemId) { unique.putIfAbsent(choice.objectId, choice); } }
		return unique.values().stream().limit(3).toList();
	}
	private static int healingPotency(ItemTemplate item)
	{
		return !healingPotion(item) ? 0 : java.util.Arrays.stream(item.getSkills()).map(holder -> holder.getSkill()).filter(skill -> skill != null && skill.isHealingPotionSkill()).mapToInt(skill -> skill.getAbnormalLevel()).max().orElse(0);
	}

	private static Merchant merchantAt(SpawnFact spawn)
	{
		final var region = World.getInstance().getRegion(spawn.x(), spawn.y(), spawn.z());
		if (region == null) { return null; }
		return region.getVisibleObjects().stream().filter(object -> object instanceof Merchant).map(object -> (Merchant) object).filter(npc -> npc.getId() == spawn.npcId() && npc.getInstanceId() == 0 && npc.isSpawned() && !npc.isAlikeDead() && Math.hypot((long) npc.getX() - spawn.x(), (long) npc.getY() - spawn.y()) <= 200).findFirst().orElse(null);
	}

	public static boolean mobilePurchase(Player player, ItemTemplate item, long count)
	{
		if (count <= 0 || count > 600 || item == null || player.getMoveSpeed() <= 0 || player.isMovementDisabled()) { return false; }
		final long weight = Math.multiplyExact((long) item.getWeight(), count);
		return player.getInventory().validateWeight(weight) && (player.getInventory().getItemByItemId(item.getId()) != null || player.getInventory().validateCapacity(1)) && (long) player.getCurrentLoad() + weight <= (long) (player.getMaxLoad() * .60);
	}

	public static Optional<PhantomOfflineSupply.TravelEstimate> itineraryEstimate(PhantomNavigationPoint from, PhantomNavigationPoint to,
		List<PhantomNormalGatekeeperTravel.Step> steps, double speed, double maximumWalkingDistance, long maximumMillis, int classIndex, int level,
		Predicate<PhantomNormalGatekeeperTravel.Leg> available, Function<String, PhantomNavigationPoint> anchorPoint)
	{
		if (from == null || to == null || from.instanceId() != 0 || to.instanceId() != 0 || steps == null || steps.size() > 128
			|| !Double.isFinite(speed) || speed <= 0 || !Double.isFinite(maximumWalkingDistance) || maximumWalkingDistance < 0 || maximumMillis < 0
			|| classIndex < 0 || level < 1 || available == null || anchorPoint == null) { return Optional.empty(); }
		var cursor = from; double walking = 0; long fees = 0, fixedMillis = 0; int gatekeepers = 0;
		final var used = new HashSet<String>();
		try
		{
			for (var step : steps)
			{
				if (step == null || step.type() == null) { return Optional.empty(); }
				if (step.type() == PhantomNormalGatekeeperTravel.Type.NORMAL_GATEKEEPER)
				{
					final var leg = step.gatekeeper();
					if (++gatekeepers > 4 || leg == null || !used.add(leg.id()) || !available.test(leg) || leg.feeCount() < 0 || leg.travelMillis() < 0) { return Optional.empty(); }
					walking += cursor.distanceTo(new PhantomNavigationPoint(leg.sourceX(), leg.sourceY(), leg.sourceZ(), 0));
					fees = Math.addExact(fees, PhantomNormalGatekeeperTravel.phantomMaximumFee(leg, classIndex, level));
					fixedMillis = Math.addExact(fixedMillis, leg.travelMillis());
					cursor = new PhantomNavigationPoint(leg.destinationX(), leg.destinationY(), leg.destinationZ(), 0);
				}
				else
				{
					final var next = anchorPoint.apply(step.toAnchorId());
					if (next == null || next.instanceId() != 0) { return Optional.empty(); }
					walking += cursor.distanceTo(next); cursor = next;
				}
			}
			walking += cursor.distanceTo(to);
			if (!Double.isFinite(walking) || walking > maximumWalkingDistance) { return Optional.empty(); }
			final long millis = Math.addExact((long) Math.ceil(1000 * walking / speed), fixedMillis);
			return millis <= maximumMillis ? Optional.of(new PhantomOfflineSupply.TravelEstimate(fees, millis)) : Optional.empty();
		}
		catch (ArithmeticException invalid) { return Optional.empty(); }
	}

	private long fee(Player player, PhantomNavigationPoint from, PhantomNavigationPoint to)
	{
		return travelEstimate(player, from, to).map(PhantomOfflineSupply.TravelEstimate::fees).orElse(-1L);
	}
	/** Income does not yet retain a durable paid-travel ledger. Native paid legs must stay unavailable. */
	public static PhantomTravelStrategy.Options incomeTravelOptions(PhantomTravelStrategy.Options options)
	{
		return new PhantomTravelStrategy.Options(options.legs().stream().filter(leg -> PhantomNormalGatekeeperTravel.phantomMaximumFee(leg, options.classIndex(), options.level()) == 0).toList(),
			options.speed(), 0, 0, options.classIndex(), options.level(), options.epochMinute(), options.gatekeeperAllowed(), options.returnUnavailableReason(),
			null, 0, options.remainingMillis(), options.blockedEdges());
	}

	private Optional<PhantomOfflineSupply.TravelEstimate> travelEstimate(Player player, PhantomNavigationPoint from, PhantomNavigationPoint to)
	{
		return travelEstimate(player, from, to, false);
	}
	private Optional<PhantomOfflineSupply.TravelEstimate> travelEstimate(Player player, PhantomNavigationPoint from, PhantomNavigationPoint to, boolean income)
	{
		final double speed = player.getMoveSpeed();
		if (from.instanceId() != 0 || to.instanceId() != 0 || !Double.isFinite(speed) || speed <= 0) { return Optional.empty(); }
		// Admission estimates a whole finite round trip, not one Navigation segment.
		// This lower bound grants no route authority: every checkpoint still needs native Geo/PathFinding.
		final long oneWayMillis = Math.max(0, (TimeUnit.MINUTES.toMillis(_policy.journeyMinutes()) - 30_000) / 2);
		final double maximumWalkingDistance = Math.min(_navigation.policy().maximumRouteDistance(), speed * oneWayMillis / 1000.0);
		final var estimates = new ArrayList<PhantomOfflineSupply.TravelEstimate>();
		if (from.distanceTo(to) <= maximumWalkingDistance) { estimates.add(new PhantomOfflineSupply.TravelEstimate(0, (long) Math.ceil(1000 * from.distanceTo(to) / speed))); }
		final Function<String, PhantomNavigationPoint> anchors = id -> _travel.topology().findAnchor(id)
			.map(anchor -> new PhantomNavigationPoint(anchor.point().x(), anchor.point().y(), anchor.point().z(), anchor.point().instanceId())).orElse(null);
		final Predicate<PhantomNormalGatekeeperTravel.Leg> available = leg -> PhantomNativeTravelActions.available(leg)
			&& (!income || PhantomNormalGatekeeperTravel.phantomMaximumFee(leg, player.getClassIndex(), player.getLevel()) == 0);
		final var departures = new java.util.TreeSet<String>(); final var arrivals = new java.util.TreeSet<String>();
		for (var leg : _travel.legs())
		{
			if (!available.test(leg)) { continue; }
			final var source = new PhantomNavigationPoint(leg.sourceX(), leg.sourceY(), leg.sourceZ(), 0);
			final var destination = new PhantomNavigationPoint(leg.destinationX(), leg.destinationY(), leg.destinationZ(), 0);
			if (from.distanceTo(source) <= maximumWalkingDistance && !leg.fromAnchorId().isBlank()) { departures.add(leg.fromAnchorId()); }
			if (destination.distanceTo(to) <= maximumWalkingDistance && !leg.toAnchorId().isBlank()) { arrivals.add(leg.toAnchorId()); }
			itineraryEstimate(from, to, List.of(new PhantomNormalGatekeeperTravel.Step(PhantomNormalGatekeeperTravel.Type.NORMAL_GATEKEEPER, leg.id(), leg.fromAnchorId(), leg.toAnchorId(), leg.travelMillis(), leg)),
				speed, maximumWalkingDistance, oneWayMillis, player.getClassIndex(), player.getLevel(), available, anchors).ifPresent(estimates::add);
		}
		// These cached D1 hints price an opportunity only; they never become a native WALK/GK plan.
		for (String departure : departures)
		{
			for (String arrival : arrivals)
			{
				_travel.route(departure, arrival).flatMap(steps -> itineraryEstimate(from, to, steps, speed, maximumWalkingDistance, oneWayMillis,
					player.getClassIndex(), player.getLevel(), available, anchors)).ifPresent(estimates::add);
			}
		}
		return estimates.stream().min(Comparator.comparingLong(PhantomOfflineSupply.TravelEstimate::fees).thenComparingLong(PhantomOfflineSupply.TravelEstimate::minimumMillis));
	}
	private static boolean income(PhantomGoal goal)
	{
		return PhantomSupplyIntentStore.social(goal) && org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.STORE_SELL_GOAL.equals(goal.goalType());
	}

	private PhantomStepResult advance(PhantomStepContext context)
	{
		final long profileId = context.profileId();
		synchronized (this) { if (_state != State.RUNNING || _active.size() >= _policy.maximumProfiles() || !_active.add(profileId)) { return retry("supplies.busy"); } }
		try
		{
			if (context.cancellationToken().yieldRequested()) { return retry("supplies.execution.yield_requested"); }
			if (context.cancellationToken().isCancelled() || !_allowed.test(profileId) || !_roots.load(profileId).map(value -> value.goal().equals(context.goal())).orElse(false)) { cleanup(profileId); return PhantomStepResult.of(Type.CANCELLED, "supplies.owner.changed"); }
			final Cached cached = cached(profileId);
			PhantomGoal intent = cached.goal;
			if (PhantomSupplyIntentStore.upgrade(intent) && PhantomSupplyIntentStore.bound(intent, context.goal()) && intent.status() != PhantomGoalStatus.ACTIVE && Binding.parse(intent).retryAfterEpochMillis() == 0)
			{ return terminal(profileId, context.goal(), cached, intent.status() == PhantomGoalStatus.COMPLETED, intent.reasonKey()); }
			if (!PhantomSupplyIntentStore.bound(intent, context.goal()) || (intent.status() != PhantomGoalStatus.ACTIVE && !PhantomOfflineSupply.returning(intent)))
			{
				intent = proposal(profileId, context.goal(), false).map(SupplyProposal::goal).orElse(null);
				if (intent == null) { return PhantomStepResult.of(Type.REPLAN, "supplies.no_need"); }
				save(profileId, context.goal(), cached, intent);
			}
			if (!alive(intent, System.currentTimeMillis()))
			{
				if (PhantomInventoryMaintenanceIntent.isMaintenance(intent) && _receipts.find(profileId).map(value -> !value.receipt().state().terminal() || value.receipt().state() == PhantomCommerceReceipt.State.INCONSISTENT).orElse(false)) { return retry("maintenance.deadline.receipt_requires_resolution"); }
				return terminal(profileId, context.goal(), cached, false, "supplies.deadline");
			}
			try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
			{
				if (lease != null && matches(intent, lease.player()))
				{
					if (lease.player().isAlikeDead()) { pause(profileId, context.goal(), lease.player(), true); accepted(profileId, cached.goal); return retry("supplies.native.recovery_pending"); }
					_store.freezePausedRoute(profileId, intent, lease.executionStamp());
					final var resumed = org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.resume(intent, System.currentTimeMillis());
					if (!resumed.equals(intent)) { save(profileId, context.goal(), cached, resumed); intent = resumed; }
				}
			}
			accepted(profileId, intent);
			final PhantomGoal currentIntent = intent;
			if (!_store.intent(profileId).map(value -> value.goal().equals(currentIntent)).orElse(false)) { cleanup(profileId); synchronized (this) { _cache.remove(profileId); } return PhantomStepResult.of(Type.REPLAN, "supplies.intent.changed"); }
			if ("income.farm".equals(intent.acquisitionMethod())) { return terminal(profileId, context.goal(), cached, false, intent.reasonKey()); }
			if (!_pauseFarm.test(profileId, intent.deadlineEpochMillis())) { return retry("supplies.finish_current_target"); }
			final var survival = advanceThreatRetreat(context, cached, intent);
			if (survival != null) { return survival; }
			final var binding = Binding.parse(intent);
			if (PhantomSupplyIntentStore.upgrade(intent)) { return advanceEnchant(context, cached, intent); }
			if (PhantomInventoryMaintenanceIntent.isMaintenance(intent)) { return advanceMaintenance(context, cached, intent, binding); }
			if (PhantomSupplyIntentStore.social(intent)) { return advanceOffline(context, cached, intent, binding); }
			try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
			{
				if (lease == null) { return retry("supplies.actor.pending"); }
				final Player player = lease.player();
				if (!matches(intent, player) || !_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { return terminal(profileId, context.goal(), cached, false, "supplies.actor_or_knowledge.changed"); }
				if (player.isSitting() && !player.isInCombat() && !player.isCastingNow() && !player.isInStoreMode()) { player.standUp(); return retry("supplies.native.stand_pending"); }
				if (!PhantomNativeTravelActions.ordinary(player) || player.hasPendingOwnedStore() || player.isChangingClass() || player.isTransformed() || player.isMounted()) { cleanup(profileId); return retry("supplies.native.busy"); }
				if (intent.constraints().containsKey("equipment.owned"))
				{
					final long objectId = intent.constraints().get("equipment.owned");
					final var keys = new HashSet<>(org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.KEYS); keys.addAll(Set.of("source.index", "equipment.owned")); if (intent.constraints().containsKey("equipment.object")) { keys.add("equipment.object"); }
					if (!intent.constraints().keySet().equals(keys) || intent.constraints().get("source.index") != 0 || intent.validSources().size() != 1 || !intent.validSources().getFirst().equals(new PhantomDomainRef("supply.owned", Long.toString(objectId))) || intent.requiredAmount() != 1 || !"equipment.owned".equals(intent.acquisitionMethod())) { return terminal(profileId, context.goal(), cached, false, "supplies.equipment.invalid_owned"); }
					return equip(profileId, context, cached, player, objectId, true);
				}
				final var source = source(intent);
				final var receipt = _receipts.find(profileId).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
				final boolean sameReceipt = receipt != null && receipt.goalId() == intent.goalId() && receipt.goalRevision() == intent.revision();
				if ((receipt != null && receipt.state() == PhantomCommerceReceipt.State.INCONSISTENT) || (sameReceipt && receipt.state() == PhantomCommerceReceipt.State.ABORTED)) { return terminal(profileId, context.goal(), cached, false, "supplies.commerce.fail_stop"); }
				if (sameReceipt && (receipt.request().kind() != OperationKind.BUY || receipt.request().npcTemplateId() != source.npcId || receipt.request().npcObjectId() != source.objectId || receipt.request().listId() != source.listId || receipt.request().itemId() != source.itemId || receipt.request().count() != source.count)) { return terminal(profileId, context.goal(), cached, false, "supplies.commerce.receipt_identity"); }
				if (!sameReceipt && receipt != null && !receipt.state().terminal()) { return retry("supplies.commerce.preexisting_pending"); }
				final boolean returning = sameReceipt && receipt.state() == PhantomCommerceReceipt.State.COMMITTED;
				if (returning && (ItemData.getInstance().getTemplate(source.itemId) instanceof org.l2jmobius.gameserver.model.item.Weapon || ItemData.getInstance().getTemplate(source.itemId) instanceof org.l2jmobius.gameserver.model.item.Armor))
				{
					final var item = player.getInventory().getItems().stream().filter(value -> value.getId() == source.itemId && value.getOwnerId() == player.getObjectId()).min(Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).orElse(null);
					if (item == null) { return terminal(profileId, context.goal(), cached, false, "supplies.equipment.purchased_item_missing"); }
					final var equipped = equip(profileId, context, cached, player, item.getObjectId(), false);
					if (equipped != null) { return equipped; }
				}
				if (returning && returnDestination(binding.field()).map(point -> player.calculateDistance3D(point.x(), point.y(), point.z()) <= _navigation.arrivalRadius()).orElse(false))
				{
					if (player.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE) && !PhantomNativeTravelActions.safePreparationTown(player)) { return terminal(profileId, context.goal(), cached, false, "supplies.field.peace"); }
					return terminal(profileId, context.goal(), cached, true, PhantomNativeTravelActions.safePreparationTown(player) ? "supplies.native.returned_to_base" : "supplies.native.returned_to_farm");
				}
				final Merchant merchant = returning ? null : merchant(source);
				if (!returning && merchant == null)
				{
					final var replacement = !sameReceipt && (receipt == null || receipt.state().terminal()) ? replacementCounter(player, source.npcId, source.listId, OperationKind.BUY, source.itemId) : null;
					if (replacement != null)
					{
						final var sources = new ArrayList<>(intent.validSources()); final int index = Math.toIntExact(intent.constraints().get("source.index"));
						sources.set(index, new PhantomDomainRef("supply.npc", index + ":" + source.npcId + ':' + replacement.getObjectId() + ':' + source.listId + ':' + source.itemId + ':' + source.count));
						final var rebound = new PhantomGoal(intent.goalId(), intent.goalType(), intent.status(), intent.subject(), intent.target(), intent.requiredAmount(), intent.currentAmount(), intent.acquisitionMethod(), sources, intent.selectedAnchor(), intent.purposeKey(), intent.priority(), intent.riskBudget(), intent.expenseBudget(), intent.deadlineEpochMillis(), intent.constraints(), "supplies.merchant.rebound_after_restart", Math.addExact(intent.revision(), 1), intent.payloadText());
						save(profileId, context.goal(), cached, rebound); cleanup(profileId); return retry("supplies.merchant.rebound_after_restart");
					}
					return alternative(profileId, context.goal(), cached, "supplies.merchant.unavailable", false);
				}
				if (!returning && merchant.canInteract(player))
				{
					cleanup(profileId);
					if (player.isMoving()) { return retry("supplies.counter.movement_pending"); }
					final var item = ItemData.getInstance().getTemplate(source.itemId);
					if (!sameReceipt && !stillNeedsGear(profileId, context.goal(), player, item)) { return terminal(profileId, context.goal(), cached, false, "supplies.equipment.no_longer_needed"); }
					final long returnFee = fee(player, PhantomNativeTravelActions.point(player), binding.field());
					final long budget = Math.min(intent.expenseBudget(), returnFee < 0 ? 0 : _policy.availableBudget(player.getAdena(), returnFee, intent.constraints().getOrDefault("equipment.reserve", 0L), productiveSupply(item)));
					final var future = intent.constraints().containsKey("equipment.weapon") ? ItemData.getInstance().getTemplate(intent.constraints().get("equipment.weapon").intValue()) : null;
					final boolean suitable = intent.constraints().containsKey("equipment.weapon") ? future instanceof org.l2jmobius.gameserver.model.item.Weapon weapon && org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.compatible(player, weapon) && compatible(player, item, weapon) : compatible(player, item);
					if (!suitable || !mobilePurchase(player, item, source.count) || budget <= 0 || returnFee < 0) { return terminal(profileId, context.goal(), cached, false, "supplies.counter.mobility_or_reserve"); }
					if (context.cancellationToken().isCancelled() || !_allowed.test(profileId)) { return PhantomStepResult.of(Type.CANCELLED, "supplies.cancelled"); }
					if (player.getTarget() != merchant) { merchant.onAction(player, false); } merchant.onAction(player);
					final var request = new PhantomCommerceService.OperationIntent(OperationKind.BUY, source.npcId, source.objectId, source.listId, source.itemId, 0, source.count, 0, "", budget);
					final long operationDeadline = intent.deadlineEpochMillis();
					final var outcome = _commerce.execute(profileId, intent.goalId(), intent.revision(), request, () -> cancelled(context, binding, player, operationDeadline));
					return switch (outcome.status())
					{
						case SUCCESS, IDEMPOTENT -> retry("supplies.native.purchase_committed");
						case RETRY -> retry("supplies.commerce." + outcome.reason().name().toLowerCase(java.util.Locale.ROOT));
						case CANCELLED -> PhantomStepResult.of(Type.CANCELLED, "supplies.cancelled");
						case INCONSISTENT -> terminal(profileId, context.goal(), cached, false, "supplies.commerce.inconsistent");
						case REPLAN -> alternative(profileId, context.goal(), cached, "supplies.commerce." + outcome.reason().name().toLowerCase(java.util.Locale.ROOT), false);
					};
				}
				return travel(profileId, context, cached, intent, binding, player, merchant, returning);
			}
		}
		finally { synchronized (this) { _active.remove(profileId); } }
	}

	static boolean retreatReceiptSettled(PhantomCommerceReceipt receipt)
	{
		return receipt == null || receipt.state().terminal() && receipt.state() != PhantomCommerceReceipt.State.INCONSISTENT;
	}

	private PhantomStepResult advanceThreatRetreat(PhantomStepContext context, Cached cached, PhantomGoal intent)
	{
		if (_survival == null) { return null; }
		final long id = context.profileId(); final var existing = _survival.find(id).orElse(null);
		final Retreat owned; synchronized (this) { owned = _retreats.get(id); }
		if (existing != null)
		{
			if (owned == null || existing.generation() != owned.generation() || !_survival.matchesContentSession(id, owned.target(), owned.owner())) { return retry("supplies.retreat.foreign_owner"); }
			if (!existing.result().terminal()) { return retry("supplies.retreat.active"); }
			if (_survival.consumeContentTerminal(id, owned.generation(), owned.target(), owned.owner()).isEmpty()) { return retry("supplies.retreat.cleanup"); }
			synchronized (this) { _retreats.remove(id, owned); } return retry("supplies.retreat.settled");
		}
		synchronized (this) { if (owned != null) { _retreats.remove(id, owned); } if (_retreats.size() >= _policy.maximumProfiles()) { return retry("supplies.retreat.capacity"); } }
		Player actor; org.l2jmobius.gameserver.model.actor.PlayerNativeWork.Owner owner; int target;
		try (var lease = _materialization.tryAcquireAction(id).orElse(null))
		{
			if (lease == null) { return null; }
			actor = lease.player(); owner = actor.getNativeWorkOwner();
			if (!matches(intent, actor) || actor.isAlikeDead() || !actor.isInCombat() || actor.isAttackingNow() || actor.isCastingNow() || actor.isCastingSimultaneouslyNow() || actor.getQueuedSkill() != null || owner == null || !owner.isCurrent()) { return null; }
			final var threat = org.l2jmobius.gameserver.phantoms.combat.PhantomNativeLootControl.threat(actor);
			if (!(threat instanceof org.l2jmobius.gameserver.model.actor.instance.Monster)) { return null; }
			if (actor.hasPendingOwnedStore() || actor.isCrafting() || !_maintenanceAllowed.test(id) || !retreatReceiptSettled(_receipts.find(id).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null))) { return retry("supplies.retreat.native_effect_pending"); }
			target = threat.getObjectId();
		}
		// Release probe ACTION before canonical Combat takes its retained action lease.
		cleanup(id);
		final long remaining = Math.min(30_000, intent.deadlineEpochMillis() - System.currentTimeMillis());
		if (remaining < 1000) { return retry("supplies.retreat.deadline"); }
		final String operationOwner = "supplies.retreat." + intent.goalId() + '.' + intent.revision() + '.' + owner.epoch();
		final var request = new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatRequest(id, target, org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode.MELEE_PHYSICAL, false, false, remaining,
			() -> context.cancellationToken().isCancelled() || _state != State.RUNNING || !owner.isCurrent() || actor.getNativeWorkOwner() != owner || !matches(intent, actor));
		final var started = _survival.startContentRetreatSession(request, operationOwner);
		if (started.status() == org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.StartStatus.ACCEPTED || started.status() == org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.StartStatus.IDEMPOTENT)
		{
			synchronized (this) { _retreats.put(id, new Retreat(target, started.session().generation(), operationOwner)); }
			return retry("supplies.retreat.started");
		}
		return retry("supplies.retreat.admission_pending");
	}

	private PhantomStepResult advanceMaintenance(PhantomStepContext context, Cached cached, PhantomGoal intent, Binding binding)
	{
		final long id = context.profileId(); final var spec = PhantomInventoryMaintenanceIntent.parse(intent);
		Player actor; PhantomCommerceService.OperationIntent request;
		try (var lease = _materialization.tryAcquireAction(id).orElse(null))
		{
			if (lease == null) { return retry("maintenance.actor.pending"); }
			actor = lease.player();
			if (!matches(intent, actor) || !_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { return maintenanceReturn(id, context.goal(), cached, "maintenance.actor_or_catalog.changed"); }
			if (actor.isSitting() && !actor.isInCombat() && !actor.isCastingNow()) { actor.standUp(); return retry("maintenance.stand_pending"); }
			if (!PhantomNativeTravelActions.ordinary(actor) || actor.hasPendingOwnedStore() || actor.isChangingClass() || actor.isTransformed() || actor.isMounted()) { return retry("maintenance.native.busy"); }
			if (spec.returning())
			{
				if (!spec.failed() && !spec.buyChecked())
				{
					final var last = spec.operations().getLast();
					final var counterObject = World.getInstance().findObject(last.npcObjectId());
					if (last.kind() == OperationKind.SELL && spec.operations().stream().allMatch(operation -> operation.kind() == OperationKind.SELL
						&& operation.npcId() == last.npcId() && operation.npcObjectId() == last.npcObjectId() && operation.listId() == last.listId())
						&& counterObject instanceof Npc counter && counter.getId() == last.npcId() && counter.getInstanceId() == 0 && counter.isSpawned() && !counter.isAlikeDead() && counter.canInteract(actor)
						&& _maintenanceAllowed.test(id) && !_equipmentWeaponProtected.test(id, context.goal()))
					{
						final var needs = maintenanceNeeds(actor);
						final var soldObjects = spec.operations().stream().map(PhantomInventoryMaintenanceIntent.Operation::itemObjectId).collect(java.util.stream.Collectors.toSet());
						final var sales = actor.getInventory().getItems().stream().sorted(Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).limit(256)
							.filter(item -> item.getOwnerId() == actor.getObjectId() && !soldObjects.contains(item.getObjectId()))
							.map(item -> Map.entry(item, PhantomLootDispositionPolicy.getInstance().evaluate(actor, item, needs, false, intent.constraints().get("maintenance.pressure") == 1)))
							.filter(entry -> entry.getValue().disposition() == PhantomLootDispositionPolicy.Disposition.SELL_NPC && entry.getValue().count() > 0)
							.limit(PhantomInventoryMaintenanceIntent.MAXIMUM_OPERATIONS - 1)
							.map(entry -> new PhantomInventoryMaintenanceIntent.Operation(OperationKind.SELL, last.npcId(), last.npcObjectId(), last.listId(), entry.getKey().getId(), entry.getKey().getObjectId(), entry.getValue().count())).toList();
						if (!sales.isEmpty())
						{
							final var receipt = _receipts.find(id).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
							save(id, context.goal(), cached, PhantomInventoryMaintenanceIntent.continueSales(intent, sales, receipt, actor.getAdena()));
							cleanup(id); return retry("maintenance.native.surplus_continue");
						}
					}
					final var operations = new ArrayList<>(spec.operations()); final var need = supplyNeed(actor);
					if (need != null && (spec.operations().getLast().kind() == OperationKind.SELL
						|| spec.operations().stream().anyMatch(operation -> operation.kind() == OperationKind.WAREHOUSE_WITHDRAW)))
					{
						final var continuation = afterMaintenanceSupply(context.goal(), actor, need, intent, binding);
						if (continuation != null)
						{
							save(id, context.goal(), cached, continuation); cleanup(id); return retry("maintenance.native.product_need_continues");
						}
					}
					// A bank leg returns to ordinary source selection, including the next BOM input and paid MFG.
					if (need != null && operations.size() < PhantomInventoryMaintenanceIntent.MAXIMUM_OPERATIONS && spec.operations().stream().noneMatch(operation -> operation.kind() == OperationKind.WAREHOUSE_WITHDRAW))
					{
						final int remaining = PhantomInventoryMaintenanceIntent.MAXIMUM_OPERATIONS - operations.size();
						var offers = choices(actor, need.preferred(), need.stock(), need.perHit(), need.targetStock(), 0, remaining);
						if (offers.isEmpty() && !need.fallback().equals(need.preferred())) { offers = choices(actor, need.fallback(), need.fallbackStock(), need.perHit(), need.targetStock(), 0, remaining); }
						if (!offers.isEmpty()) { final var offer = offers.getFirst(); operations.addAll(PhantomInventoryMaintenanceIntent.purchases(offer.npcId(), offer.objectId(), offer.listId(), offer.itemId(), offer.count(), remaining)); }
					}
					save(id, context.goal(), cached, PhantomInventoryMaintenanceIntent.advance(intent, new PhantomInventoryMaintenanceIntent.Spec(operations, spec.index(), false, true), actor.getAdena(), "maintenance.supplies.rechecked_after_bank"));
					cleanup(id); return retry("maintenance.supplies.rechecked_after_bank");
				}
				if (returnDestination(binding.field()).map(point -> actor.calculateDistance3D(point.x(), point.y(), point.z()) <= _navigation.arrivalRadius()).orElse(false)) { return terminal(id, context.goal(), cached, !spec.failed(), spec.failed() ? intent.reasonKey() : "maintenance.native.returned_to_farm"); }
				return travel(id, context, cached, intent, binding, actor, null, true);
			}
			final var operation = spec.current(); final var receipt = _receipts.find(id).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
			final boolean same = receipt != null && receipt.goalId() == intent.goalId() && receipt.goalRevision() == intent.revision();
			if (same && !operation.matches(receipt.request())) { return retry("maintenance.receipt.identity_changed"); }
			if (receipt != null && receipt.state() == PhantomCommerceReceipt.State.INCONSISTENT) { return retry("maintenance.receipt.fail_stop"); }
			if (same && receipt.state() == PhantomCommerceReceipt.State.COMMITTED)
			{
				save(id, context.goal(), cached, PhantomInventoryMaintenanceIntent.advance(intent, new PhantomInventoryMaintenanceIntent.Spec(spec.operations(), spec.index() + 1, spec.failed(), spec.buyChecked()), actor.getAdena(), "maintenance.native.operation_confirmed"));
				cleanup(id); return retry("maintenance.native.operation_confirmed");
			}
			if (!same && receipt != null && !receipt.state().terminal()) { return retry("maintenance.preexisting_receipt.pending"); }
			final var counterObject = operation.npcObjectId() == 0 ? null : World.getInstance().findObject(operation.npcObjectId());
			final Npc counter = counterObject instanceof Npc npc && npc.getId() == operation.npcId() && npc.isSpawned() && !npc.isAlikeDead() && npc.getInstanceId() == 0 ? npc : null;
			if (operation.kind() != OperationKind.CRYSTALLIZE && counter == null)
			{
				final var replacement = !same && (receipt == null || receipt.state().terminal()) ? replacementCounter(actor, operation.npcId(), operation.listId(), operation.kind(), operation.itemId()) : null;
				if (replacement != null)
				{
					save(id, context.goal(), cached, PhantomInventoryMaintenanceIntent.rebindCounter(intent, replacement.getObjectId(), receipt));
					cleanup(id); return retry("maintenance.counter.rebound_after_restart");
				}
				return maintenanceReturn(id, context.goal(), cached, "maintenance.counter.unavailable");
			}
			if (counter != null && !counter.canInteract(actor)) { return travel(id, context, cached, intent, binding, actor, counter, false); }
			cleanup(id); if (actor.isMoving()) { return retry("maintenance.counter.movement_pending"); }
			if (!same)
			{
				if (!_maintenanceAllowed.test(id) || _equipmentWeaponProtected.test(id, context.goal())) { return maintenanceReturn(id, context.goal(), cached, "maintenance.owner.protected"); }
				if (operation.kind() == OperationKind.SELL || operation.kind() == OperationKind.WAREHOUSE_DEPOSIT || operation.kind() == OperationKind.CRYSTALLIZE)
				{
					final var item = actor.getInventory().getItemByObjectId(operation.itemObjectId());
					final var decision = PhantomLootDispositionPolicy.getInstance().evaluate(actor, item, maintenanceNeeds(actor), false, intent.constraints().get("maintenance.pressure") == 1);
					final boolean allowed = switch (operation.kind()) { case SELL -> decision.disposition() == PhantomLootDispositionPolicy.Disposition.SELL_NPC; case WAREHOUSE_DEPOSIT -> decision.disposition() == PhantomLootDispositionPolicy.Disposition.WAREHOUSE || decision.disposition() == PhantomLootDispositionPolicy.Disposition.MARKET_RESERVE; case CRYSTALLIZE -> decision.disposition() == PhantomLootDispositionPolicy.Disposition.CRYSTALLIZE; default -> false; };
					if (!allowed || operation.count() > decision.count()) { return maintenanceReturn(id, context.goal(), cached, "maintenance.item.became_protected"); }
				}
			}
			if (counter != null) { if (actor.getTarget() != counter) { counter.onAction(actor, false); } counter.onAction(actor); }
			final long returnFee = fee(actor, PhantomNativeTravelActions.point(actor), binding.field());
			if (returnFee < 0) { return maintenanceReturn(id, context.goal(), cached, "maintenance.return.unproven"); }
			long budget = Math.max(0, actor.getAdena() - returnFee);
			if (operation.kind() == OperationKind.BUY)
			{
				final var item = ItemData.getInstance().getTemplate(operation.itemId());
				budget = Math.min(intent.expenseBudget(), _policy.availableBudget(actor.getAdena(), returnFee, binding.equipmentReserve(), productiveSupply(item)));
				if (!same && (!compatible(actor, item) || !mobilePurchase(actor, item, operation.count()) || budget <= 0)) { return maintenanceReturn(id, context.goal(), cached, "maintenance.buy.mobility_or_reserve"); }
			}
			request = operation.intent(budget);
		}
		// Release ACTION before acquiring the existing quiescent checkpoint; never drain one's own work.
		final long deadline = intent.deadlineEpochMillis(); final var outcome = _commerce.execute(id, intent.goalId(), intent.revision(), request, () -> cancelled(context, binding, actor, deadline));
		return switch (outcome.status())
		{
			case SUCCESS, IDEMPOTENT -> retry("maintenance.native.receipt_committed");
			case RETRY -> retry("maintenance.commerce." + outcome.reason().name().toLowerCase(java.util.Locale.ROOT));
			case INCONSISTENT -> retry("maintenance.commerce.inconsistent");
			case CANCELLED -> PhantomStepResult.of(Type.CANCELLED, "maintenance.cancelled");
			case REPLAN -> maintenanceReturn(id, context.goal(), cached, "maintenance.commerce." + outcome.reason().name().toLowerCase(java.util.Locale.ROOT));
		};
	}

	/** Requote from the completed maintenance stop while keeping the original farm return point. */
	private PhantomGoal afterMaintenanceSupply(PhantomGoal root, Player actor, SupplyNeed need, PhantomGoal intent, Binding binding)
	{
		if (_offline == null || !PhantomSupplyIntentStore.bound(intent, root)) { return null; }
		final var spec = PhantomInventoryMaintenanceIntent.parse(intent);
		final var receipt = _receipts.find(Long.parseLong(root.subject().key())).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		if (receipt == null || receipt.state() != PhantomCommerceReceipt.State.COMMITTED || receipt.goalId() != intent.goalId() || receipt.goalRevision() >= intent.revision() || !spec.operations().getLast().matches(receipt.request())) { return null; }
		final var origin = PhantomNativeTravelActions.point(actor);
		final java.util.function.ToLongFunction<Player> fees = owner ->
		{
			final var destination = PhantomNativeTravelActions.point(owner); final long out = fee(actor, origin, destination), back = fee(actor, destination, binding.field());
			return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
		};
		final boolean productive = need.fallback().stream().allMatch(L2jPhantomSupplyJourney::productiveSupply);
		final boolean amplifier = need.fallback().stream().allMatch(item -> item.getDefaultAction() == ActionType.SOULSHOT || item.getDefaultAction() == ActionType.SPIRITSHOT);
		final var offered = _offline.offer(actor, root, binding, Math.addExact(intent.revision(), 1), need.fallback(), need.targetStock() - need.fallbackStock(), intent.deadlineEpochMillis(), Long.MAX_VALUE, fees,
			cost -> _policy.availableBudget(actor.getAdena(), cost, binding.equipmentReserve(), productive),
			quote -> _policy.usefulPurchase(amplifier, need.fallbackStock(), quote.count(), need.perHit(), quote.distance(), actor.getMoveSpeed())).orElse(null);
		if (offered == null) { return null; }
		final var quote = PhantomOfflineSupply.quote(actor, offered, fees).orElse(null);
		PhantomOfflineSupply.AcquisitionQuote npc = null;
		for (var choice : choices(actor, need.fallback(), need.fallbackStock(), need.perHit(), need.targetStock(), binding.equipmentReserve(), 1, binding.field()))
		{
			final long money = Math.multiplyExact(choice.price(), choice.count());
			final var candidate = new PhantomOfflineSupply.AcquisitionQuote(money, choice.fees(), 0, choice.count(), choice.distance());
			if (PhantomOfflineSupply.preferEquipment(candidate, npc)) { npc = candidate; }
		}
		return PhantomOfflineSupply.preferEquipment(quote, npc) ? offered : null;
	}

	private PhantomStepResult maintenanceReturn(long id, PhantomGoal root, Cached cached, String reason)
	{
		final var receipt = _receipts.find(id).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		if (receipt != null && !receipt.state().terminal()) { return retry("maintenance.receipt.pending_requires_resolution"); }
		cleanup(id); final var spec = PhantomInventoryMaintenanceIntent.parse(cached.goal);
		save(id, root, cached, PhantomInventoryMaintenanceIntent.advance(cached.goal, new PhantomInventoryMaintenanceIntent.Spec(spec.operations(), spec.operations().size(), true, true), cached.goal.expenseBudget(), reason));
		return retry(reason);
	}

	/** Runtime object IDs are not durable NPC identities. Requote only an uncommitted step at an authoritative spawn. */
	private Npc replacementCounter(Player player, int npcId, int listId, OperationKind kind, int itemId)
	{
		final boolean warehouse = kind == OperationKind.WAREHOUSE_DEPOSIT || kind == OperationKind.WAREHOUSE_WITHDRAW;
		if (!warehouse)
		{
			final var offer = _commerce.catalog().findBuyOffer(listId, itemId);
			if (kind == OperationKind.BUY ? offer == null || !offer.npcIds().contains(npcId) : _sellLists.getOrDefault(npcId, 0) != listId) { return null; }
		}
		return (warehouse ? _warehouses : _merchants).stream().filter(spawn -> spawn.npcId() == npcId && player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z()) <= _navigation.policy().maximumRouteDistance())
			.sorted(Comparator.comparingDouble(spawn -> player.calculateDistance3D(spawn.x(), spawn.y(), spawn.z()))).limit(16)
			.map(spawn -> warehouse ? warehouseAt(spawn) : merchantAt(spawn)).filter(java.util.Objects::nonNull)
			.filter(npc -> fee(player, PhantomNativeTravelActions.point(player), new PhantomNavigationPoint(npc.getX(), npc.getY(), npc.getZ(), npc.getInstanceId())) >= 0).findFirst().orElse(null);
	}

	private PhantomStepResult travel(long profileId, PhantomStepContext context, Cached cached, PhantomGoal intent, Binding binding, Player player, WorldObject merchant, boolean returning)
	{
		if (context.cancellationToken().yieldRequested()) { return retry("supplies.execution.yield_requested"); }
		Trip trip;
		synchronized (this) { trip = _trips.get(profileId); }
		if (trip != null && (trip.player != player || trip.owner != player.getNativeWorkOwner() || trip.revision != intent.revision() || trip.returning != returning)) { cleanup(profileId); trip = null; }
		if (trip == null)
		{
			if (player.isMoving()) { return retry("supplies.foreign_movement"); }
			final var destinations = returning ? returnDestination(binding.field()).map(List::of).orElse(List.of()) : approaches(player, merchant);
			if (destinations.isEmpty()) { return alternative(profileId, context.goal(), cached, "supplies.destination.no_approach", returning); }
			final long remaining = PhantomOfflineSupply.remaining(intent, System.currentTimeMillis());
			final long started = context.logicalNowNanos();
			trip = new Trip(player, intent.revision(), returning, destinations, started, started + TimeUnit.MILLISECONDS.toNanos(remaining), intent.deadlineEpochMillis());
			final var saved = _store.routeProgress(profileId, intent).filter(value -> value.returning() == returning && Set.copyOf(value.destinations()).equals(Set.copyOf(destinations)))
				.map(value -> value.at(System.currentTimeMillis(), false)).orElse(null);
			if (saved != null)
			{
				trip = new Trip(player, intent.revision(), returning, saved.destinations(), started - saved.elapsedNanos(),
					started + Math.min(TimeUnit.MILLISECONDS.toNanos(remaining), saved.remainingNanos()), intent.deadlineEpochMillis());
				trip.destinationIndex = saved.destinationIndex(); trip.segmentReplans = saved.segmentReplans(); trip.localAttempt = saved.localAttempt();
				if (saved.walk() != null) { trip.walkBudget = NativeWalkBudget.resume(saved.walk(), started, _navigation.policy()); }
			}
			synchronized (this) { if (_state != State.RUNNING || _trips.size() >= _policy.maximumProfiles()) { return retry("supplies.trip.capacity"); } _trips.put(profileId, trip); }
			persistTrip(profileId, trip, started, false);
		}
		if (trip.plan != null && trip.stage >= trip.plan.stages().size() && !trip.plan.stages().getLast().to().equals(trip.destination()))
		{
			clearRoute(profileId, trip); trip.localAttempt = -1;
			trip.retryAt = context.logicalNowNanos() + TimeUnit.MILLISECONDS.toNanos(_navigation.policy().pathfindingCooldownMillis());
			return retry("supplies.native.checkpoint_reached");
		}
		if (!returning && trip.plan != null && trip.stage >= trip.plan.stages().size())
		{
			if (trip.destinationIndex + 1 >= trip.destinations.size()) { return alternative(profileId, context.goal(), cached, "supplies.counter.interaction_unavailable", false); }
			clearRoute(profileId, trip); trip.destinationIndex++; trip.localAttempt = -1; return retry("supplies.counter.next_approach");
		}
		if (context.logicalNowNanos() >= trip.deadline) { return alternative(profileId, context.goal(), cached, "supplies.trip.deadline", returning); }
		if (cancelled(context, binding, player, trip.intentDeadline))
		{
			if (context.cancellationToken().yieldRequested()) { return retry("supplies.execution.yield_requested"); }
			cleanup(profileId); return PhantomStepResult.of(Type.CANCELLED, "supplies.cancelled");
		}
		final String failure = navigate(profileId, player, trip, context, binding);
		if (context.cancellationToken().yieldRequested()) { return retry("supplies.execution.yield_requested"); }
		if (failure == null) { return retry(trip.reason); }
		if (!returning && trip.destinationIndex + 1 < trip.destinations.size())
		{
			clearRoute(profileId, trip); trip.destinationIndex++; trip.localAttempt = -1; return retry("supplies.merchant.next_approach");
		}
		return alternative(profileId, context.goal(), cached, failure, returning);
	}

	private PhantomStepResult advanceOffline(PhantomStepContext context, Cached cached, PhantomGoal intent, Binding binding)
	{
		final long profileId = context.profileId();
		if (_offline == null) { return terminal(profileId, context.goal(), cached, false, "supplies.offline.unavailable"); }
		final var spec = PhantomOfflineSupply.spec(intent);
		final boolean returning = PhantomOfflineSupply.returning(intent);
		final var owner = returning ? null : World.getInstance().getPlayer(spec.counterpartyCharacterObjectId());
		if (!returning && (!PhantomOfflineSupply.offline(owner) || owner.getInstanceId() != binding.field().instanceId() || World.getInstance().getPlayer(owner.getObjectId()) != owner)) { return terminal(profileId, context.goal(), cached, false, "supplies.offline.owner_unavailable"); }
		final boolean stillNeeded;
		try (var lease = _materialization.tryAcquireAction(profileId).orElse(null))
		{
			if (lease == null) { return retry("supplies.offline.actor_pending"); }
			final var player = lease.player();
			if (!binding.matches(player) || player.isAlikeDead() || !_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { return retry("supplies.offline.actor_changed"); }
			if (player.isSitting() && !player.isInCombat() && !player.isCastingNow() && !player.isInStoreMode()) { player.standUp(); return retry("supplies.native.stand_pending"); }
			if (!PhantomNativeTravelActions.ordinary(player) || player.hasPendingOwnedStore() || player.isChangingClass() || player.isTransformed() || player.isMounted()) { cleanup(profileId); return retry("supplies.native.busy"); }
			if (returning && returnDestination(binding.field()).map(point -> player.calculateDistance3D(point.x(), point.y(), point.z()) <= _navigation.arrivalRadius()).orElse(false))
			{
				if (player.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE) && !PhantomNativeTravelActions.safePreparationTown(player)) { return terminal(profileId, context.goal(), cached, false, "supplies.field.peace"); }
				return terminal(profileId, context.goal(), cached, true, PhantomNativeTravelActions.safePreparationTown(player) ? "supplies.offline.returned_to_base" : "supplies.offline.returned_to_farm");
			}
			if (!returning && (!PhantomOfflineSupply.offline(owner) || owner.getInstanceId() != player.getInstanceId())) { return retry("supplies.offline.owner_unavailable"); }
			final int interactionDistance = spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.Manufacture ? 150 : Npc.INTERACTION_DISTANCE;
			if (returning || player.calculateDistance3D(owner) > interactionDistance) { return travel(profileId, context, cached, intent, binding, player, owner, returning); }
			cleanup(profileId);
			if (player.isMoving()) { return retry("supplies.offline.counter_movement_pending"); }
			final var currentPoint = PhantomNativeTravelActions.point(player);
			final var returnEstimate = travelEstimate(player, currentPoint, binding.field(), income(intent)).orElse(null);
			final long returnFee = returnEstimate == null ? -1 : returnEstimate.fees();
			if (spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.StoreSell)
			{
				final var roundTrip = travelEstimate(player, binding.field(), currentPoint, true).flatMap(out -> returnEstimate == null ? Optional.empty() : Optional.of(out.plus(returnEstimate))).orElse(null);
				final long slots = player.getInventory().getSize() * 100L / Math.max(1, player.getInventoryLimit()), weight = player.getCurrentLoad() * 100L / Math.max(1, player.getMaxLoad());
				cached.maintenancePressure = cached.maintenancePressure ? slots > 65 || weight > 65 : slots >= 80 || weight >= 80;
				final var needs = maintenanceNeeds(player);
				final var decisions = new LinkedHashMap<org.l2jmobius.gameserver.model.item.instance.Item, PhantomLootDispositionPolicy.Decision>();
				player.getInventory().getItems().stream().sorted(Comparator.comparingInt(org.l2jmobius.gameserver.model.item.instance.Item::getObjectId)).limit(256)
					.forEach(item -> decisions.put(item, PhantomLootDispositionPolicy.getInstance().evaluate(player, item, needs, false, cached.maintenancePressure)));
				if (roundTrip == null || !_offline.saleStillEligible(player, intent, decisions, roundTrip, returnEstimate, System.currentTimeMillis(), context.goal())) { return terminal(profileId, context.goal(), cached, false, "income.offline.quote_changed"); }
			}
			final int componentProduct = PhantomOfflineSupply.componentProduct(intent);
			final var componentTemplate = componentProduct <= 0 ? null : ItemData.getInstance().getTemplate(componentProduct);
			stillNeeded = componentTemplate != null ? stillNeedsGear(profileId, context.goal(), player, componentTemplate)
				: spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.StoreBuy buy
					? buy.lines().stream().allMatch(line -> stillNeedsGear(profileId, context.goal(), player, ItemData.getInstance().getTemplate(line.itemId())))
					: !(spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.Manufacture craft)
						|| stillNeedsGear(profileId, context.goal(), player, ItemData.getInstance().getTemplate(craft.productItemId()));
			if (!returning && intent.reasonKey().startsWith("supplies.component.") && (componentTemplate == null || binding.prospectiveWeaponTemplateId() == 0 && !compatible(player, componentTemplate))) { return terminal(profileId, context.goal(), cached, false, "supplies.offline.component_plan_changed"); }
			final boolean productive = componentTemplate != null ? productiveSupply(componentTemplate) : spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.StoreBuy buy
				? buy.lines().stream().allMatch(line -> productiveSupply(ItemData.getInstance().getTemplate(line.itemId())))
				: spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.Manufacture craft && productiveSupply(ItemData.getInstance().getTemplate(craft.productItemId()));
			if (binding.prospectiveWeaponTemplateId() > 0 && !returning)
			{
				final var future = ItemData.getInstance().getTemplate(binding.prospectiveWeaponTemplateId());
				if (!(future instanceof org.l2jmobius.gameserver.model.item.Weapon weapon) || !org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.compatible(player, weapon)
					|| (componentTemplate != null ? !compatible(player, componentTemplate, weapon) : spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.StoreBuy buy ? buy.lines().stream().anyMatch(line -> !compatible(player, ItemData.getInstance().getTemplate(line.itemId()), weapon)) : !(spec instanceof org.l2jmobius.gameserver.phantoms.economy.PhantomSocialEconomyGoalSpec.Manufacture craft) || !compatible(player, ItemData.getInstance().getTemplate(craft.productItemId()), weapon))) { return terminal(profileId, context.goal(), cached, false, "supplies.offline.future_weapon_changed"); }
			}
			if (returnFee < 0 || _policy.availableBudget(player.getAdena(), returnFee, binding.equipmentReserve(), productive) < intent.expenseBudget()) { return terminal(profileId, context.goal(), cached, false, "supplies.offline.reserve_changed"); }
			if (componentTemplate != null)
			{
				// Travel can outlive a quote for the other ingredients. Reprice the whole remaining
				// native BOM before paying this leg; later stock races still use ordinary finite replanning.
				final var projected = PhantomOfflineSupply.quote(player, intent, counter ->
				{
					final var destination = PhantomNativeTravelActions.point(counter); final long out = fee(player, binding.field(), destination), back = fee(player, destination, binding.field());
					return out < 0 || back < 0 ? -1 : Math.addExact(out, back);
				}).orElse(null);
				if (projected == null || projected.purchaseAdena() > _policy.availableBudget(player.getAdena(), projected.travelAdena(), binding.equipmentReserve(), true)) { return terminal(profileId, context.goal(), cached, false, "supplies.offline.component_projection_changed"); }
			}
		}
		// Social economy requires an exclusive action lease, so release this movement lease first.
		if (context.cancellationToken().isCancelled() || !_allowed.test(profileId)) { return retry("supplies.offline.owner_changed"); }
		final var result = _offline.advance(profileId, intent, context.activityGeneration(), context.tickSequence(), stillNeeded);
		final var refreshed = cached(profileId);
		if (PhantomOfflineSupply.returning(refreshed.goal)) { return retry("supplies.offline.native_committed"); }
		if (result.status() == org.l2jmobius.gameserver.phantoms.economy.PhantomMultipartyEconomyService.StepStatus.REPLAN) { return terminal(profileId, context.goal(), refreshed, false, result.reason()); }
		return retry(result.reason());
	}

	private boolean stillNeedsGear(long profileId, PhantomGoal root, Player player, ItemTemplate item)
	{
		final boolean weapon = item instanceof org.l2jmobius.gameserver.model.item.Weapon;
		if (!weapon && !(item instanceof org.l2jmobius.gameserver.model.item.Armor)) { return true; }
		return (!weapon || !_equipmentWeaponProtected.test(profileId, root)) && player.getInventory().getInventoryItemCount(item.getId(), -1) == 0
			&& PhantomNativeEquipmentPolicy.upgrade(player, item);
	}

	private PhantomStepResult advanceEnchant(PhantomStepContext context, Cached cached, PhantomGoal intent)
	{
		if (_upgrades == null || context.cancellationToken().isCancelled()) { return terminal(context.profileId(), context.goal(), cached, false, "gear.enchant.owner_changed"); }
		final long id = context.profileId(), now = System.currentTimeMillis();
		try (var lease = _materialization.tryAcquireAction(id).orElse(null))
		{
			if (lease == null) { return retry("gear.enchant.actor_pending"); }
			if (!matches(intent, lease.player()) || !_knowledgeHash.equals(_knowledge.get().snapshot().combinedHash())) { return terminal(id, context.goal(), cached, false, "gear.enchant.authority_changed"); }
			if (!PhantomNativeTravelActions.ordinary(lease.player()) || lease.player().hasPendingOwnedStore()) { return retry("gear.enchant.native_busy"); }
		}
		var result = _upgrades.reserve(id, intent, context.effectiveState(), context.activityGeneration(), context.tickSequence(), now);
		if (result.status() == org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService.StepStatus.SUCCESS) { result = _upgrades.dispatch(id, intent, context.activityGeneration(), now); }
		if (result.status() == org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService.StepStatus.SUCCESS) { result = _upgrades.reconcile(id, intent, context.effectiveState(), context.activityGeneration(), now); }
		if (result.result() == org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.Result.INCONSISTENT) { return retry("gear.enchant.fail_stop"); }
		final var refreshed = cached(id);
		if (refreshed.goal.status() != PhantomGoalStatus.ACTIVE) { return terminal(id, context.goal(), refreshed, refreshed.goal.status() == PhantomGoalStatus.COMPLETED, refreshed.goal.reasonKey()); }
		if (result.status() == org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService.StepStatus.SUCCESS) { return terminal(id, context.goal(), refreshed, false, result.reason()); }
		return result.status() == org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyService.StepStatus.REPLAN ? terminal(id, context.goal(), refreshed, false, result.reason()) : retry(result.reason());
	}

	private boolean matches(PhantomGoal goal, Player player)
	{
		final var binding = Binding.parse(goal);
		if (binding.matches(player)) { return true; }
		if (player == null || binding.actorObjectId() != player.getObjectId() || binding.classId() != player.getActiveClass() || binding.classIndex() != player.getClassIndex() || player.getInstanceId() != 0 || player.getActiveWeaponInstance() == null) { return false; }
		final long object = goal.constraints().getOrDefault("equipment.owned", goal.constraints().getOrDefault("equipment.object", 0L));
		if (object <= 0 || object != player.getActiveWeaponInstance().getObjectId() || goal.target() == null || !Integer.toString(player.getActiveWeaponInstance().getId()).equals(goal.target().key())) { return false; }
		if (goal.constraints().containsKey("equipment.owned")) { return goal.validSources().equals(List.of(new PhantomDomainRef("supply.owned", Long.toString(object)))) && "equipment.owned".equals(goal.acquisitionMethod()); }
		final var receipt = _receipts.find(Long.parseLong(goal.subject().key())).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		return receipt != null && receipt.state() == PhantomCommerceReceipt.State.COMMITTED && receipt.goalId() == goal.goalId() && receipt.goalRevision() == goal.revision() && receipt.request().kind() == OperationKind.BUY && receipt.request().count() == 1 && receipt.request().itemId() == player.getActiveWeaponInstance().getId();
	}

	private PhantomStepResult equip(long id, PhantomStepContext context, Cached cached, Player player, long object, boolean owned)
	{
		if (_progression == null || object <= 0 || object > Integer.MAX_VALUE) { return terminal(id, context.goal(), cached, false, "supplies.equipment.owner_unavailable"); }
		final var item = player.getInventory().getItemByObjectId((int) object);
		if (item == null || item.getOwnerId() != player.getObjectId() || !Integer.toString(item.getId()).equals(cached.goal.target().key()) || !org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.compatible(player, item.getTemplate())) { return terminal(id, context.goal(), cached, false, "supplies.equipment.item_or_expertise_changed"); }
		if (item.getTemplate() instanceof org.l2jmobius.gameserver.model.item.Weapon && _equipmentWeaponProtected.test(id, context.goal())) { return retry("supplies.equipment.quest_weapon_retained"); }
		if (item.getTemplate() instanceof org.l2jmobius.gameserver.model.item.Weapon weapon && !weaponResources(player, weapon)) { return terminal(id, context.goal(), cached, false, "supplies.equipment.charges_changed"); }
		if (!item.isEquipped())
		{
			if (!org.l2jmobius.gameserver.phantoms.progression.PhantomNativeEquipmentPolicy.upgrade(player, item.getTemplate())) { return terminal(id, context.goal(), cached, false, "supplies.equipment.no_longer_upgrade"); }
			final var values = new LinkedHashMap<>(cached.goal.constraints()); values.put("equipment.object", object);
			save(id, context.goal(), cached, equipmentState(cached.goal, values, cached.goal.payloadText()));
			final var result = _progression.equipOwnedItem(new org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.EquipItemRequest(id, (int) object, context.cancellationToken()));
			if (result.status() != org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.OperationStatus.SUCCESS && result.status() != org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.OperationStatus.IDEMPOTENT) { return retry("supplies.equipment." + result.status().name().toLowerCase(java.util.Locale.ROOT)); }
			if (!item.isEquipped()) { return terminal(id, context.goal(), cached, false, "supplies.equipment.native_equip_unconfirmed"); }
		}
		final var old = Binding.parse(cached.goal);
		if (!old.matches(player))
		{
			final var updated = new Binding(old.rootRevision(), old.actorObjectId(), old.classId(), old.classIndex(), player.getActiveWeaponInstance().getObjectId(), old.field(), old.retryAfterEpochMillis());
			save(id, context.goal(), cached, equipmentState(cached.goal, cached.goal.constraints(), updated.encode()));
		}
		return owned ? terminal(id, context.goal(), cached, true, "supplies.equipment.owned_equipped") : null;
	}

	private static PhantomGoal equipmentState(PhantomGoal goal, Map<String, Long> constraints, String binding)
	{
		return new PhantomGoal(goal.goalId(), goal.goalType(), goal.status(), goal.subject(), goal.target(), goal.requiredAmount(), goal.currentAmount(), goal.acquisitionMethod(), goal.validSources(), goal.selectedAnchor(), goal.purposeKey(), goal.priority(), goal.riskBudget(), goal.expenseBudget(), goal.deadlineEpochMillis(), constraints, goal.reasonKey(), goal.revision(), binding);
	}

	private boolean cancelled(PhantomStepContext context, Binding binding, Player player, long deadline)
	{
		return _state != State.RUNNING || context.cancellationToken().isCancelled() || System.currentTimeMillis() >= deadline || !matches(cached(context.profileId()).goal, player) || player.isAlikeDead() || player.isInParty() || player.isChangingClass() || player.isTeleporting();
	}

	private PhantomStepResult alternative(long profileId, PhantomGoal root, Cached cached, String reason, boolean returning)
	{
		if (PhantomInventoryMaintenanceIntent.isMaintenance(cached.goal)) { return returning ? terminal(profileId, root, cached, false, reason) : maintenanceReturn(profileId, root, cached, reason); }
		cleanup(profileId);
		if (PhantomSupplyIntentStore.social(cached.goal)) { return terminal(profileId, root, cached, false, reason); }
		final var intent = cached.goal;
		final var receipt = _receipts.find(profileId).map(PhantomCommerceReceiptStore.VersionedReceipt::receipt).orElse(null);
		if (receipt != null && !receipt.state().terminal()) { return terminal(profileId, root, cached, false, "supplies.commerce.pending_refuses_alternative"); }
		final long next = intent.constraints().getOrDefault("source.index", 0L) + 1;
		if (!returning && next < intent.validSources().size())
		{
			final long amount = Long.parseLong(intent.validSources().get((int) next).key().split(":", -1)[5]);
			final var constraints = new LinkedHashMap<>(intent.constraints()); constraints.put("source.index", next);
			final var replacement = new PhantomGoal(intent.goalId(), intent.goalType(), intent.status(), intent.subject(), intent.target(), amount, 0, intent.acquisitionMethod(), intent.validSources(), intent.selectedAnchor(), intent.purposeKey(), intent.priority(), intent.riskBudget(), intent.expenseBudget(), intent.deadlineEpochMillis(), constraints, reason, Math.addExact(intent.revision(), 1), intent.payloadText());
			save(profileId, root, cached, replacement);
			return retry("supplies.native.alternative_source");
		}
		return terminal(profileId, root, cached, false, reason);
	}

	private PhantomStepResult terminal(long profileId, PhantomGoal root, Cached cached, boolean complete, String reason)
	{
		cleanup(profileId);
		if (PhantomSupplyIntentStore.upgrade(cached.goal) && (_upgrades == null || !_upgrades.settleAutomatic(profileId, cached.goal, System.currentTimeMillis()))) { return retry("gear.upgrade.settlement_required"); }
		if (!complete && _offline != null && PhantomSupplyIntentStore.social(cached.goal) && cached.goal.status() == PhantomGoalStatus.ACTIVE)
		{
			final var cancellation = _offline.cancel(profileId, cached.goal);
			if (cancellation.status() != org.l2jmobius.gameserver.phantoms.economy.PhantomMultipartyEconomyService.StepStatus.SUCCESS) { return retry("supplies.offline.cancel_pending"); }
		}
		final var goal = cached.goal; final var old = Binding.parse(goal);
		final var binding = new Binding(old.rootRevision(), old.actorObjectId(), old.classId(), old.classIndex(), old.weaponObjectId(), old.field(), System.currentTimeMillis() + TimeUnit.SECONDS.toMillis((long) _policy.retrySeconds() * (complete ? 1 : 4)));
		final var terminal = new PhantomGoal(goal.goalId(), goal.goalType(), complete ? PhantomGoalStatus.COMPLETED : PhantomGoalStatus.FAILED, goal.subject(), goal.target(), goal.requiredAmount(), complete ? goal.requiredAmount() : 0, goal.acquisitionMethod(), goal.validSources(), goal.selectedAnchor(), goal.purposeKey(), goal.priority(), goal.riskBudget(), goal.expenseBudget(), goal.deadlineEpochMillis(), goal.constraints(), reason, Math.addExact(goal.revision(), 1), binding.encode());
		save(profileId, root, cached, terminal);
		if (complete && PhantomInventoryMaintenanceIntent.isMaintenance(goal)) { _completedMaintenance.increment(); }
		releaseDemand(profileId);
		return PhantomStepResult.of(complete ? Type.SUCCESS : Type.REPLAN, reason);
	}

	private synchronized Cached cached(long profileId)
	{
		var cached = _cache.get(profileId);
		if (cached != null && (PhantomSupplyIntentStore.social(cached.goal) || PhantomSupplyIntentStore.upgrade(cached.goal)))
		{
			final var current = _store.intent(profileId).orElse(null);
			if (current != null && current.rowVersion() != cached.row) { cached.goal = current.goal(); cached.row = current.rowVersion(); cached.offer = null; cached.saOffer = null; }
		}
		if (cached == null)
		{
			final var stored = _store.intent(profileId).orElse(null);
			cached = new Cached(stored == null ? null : stored.goal(), stored == null ? -1 : stored.rowVersion());
			if (_cache.size() >= _policy.maximumProfiles()) { _cache.remove(_cache.keySet().iterator().next()); }
			_cache.put(profileId, cached);
		}
		return cached;
	}
	private void save(long profileId, PhantomGoal root, Cached cached, PhantomGoal goal)
	{
		try { final var stored = _store.saveIntent(profileId, root, cached.row, goal); cached.goal = stored.goal(); cached.row = stored.rowVersion(); cached.offer = null; cached.saOffer = null; }
		catch (RuntimeException exception) { synchronized (this) { _cache.remove(profileId); } throw exception; }
	}
	private static PhantomStepResult retry(String reason) { return PhantomStepResult.retry(500, reason); }

	/** Returns a terminal route reason; pending native work remains in this same Decision step. */
	private String navigate(long profileId, Player player, Trip trip, PhantomStepContext context, Binding binding)
	{
		final long now = context.logicalNowNanos();
		if (trip.walkBudget != null && trip.walkBudget.expired(now)) { return "supplies.navigation.walk_budget"; }
		if (now < trip.retryAt) { trip.reason = "supplies.navigation.cooldown"; return null; }
		if (trip.plan == null)
		{
			if (trip.requestId == 0)
			{
				trip.origin = PhantomNativeTravelActions.point(player);
				trip.requestDeadline = now + _navigation.policy().defaultRequestDeadlineNanos();
				trip.requestDestination = trip.destination();
				final var nativeOptions = PhantomNativeTravelActions.snapshot(player, _travel.legs(), Math.max(0, (trip.deadline - now) / 1_000_000));
				final var suppliedOptions = new PhantomTravelStrategy.Options(nativeOptions.legs(), nativeOptions.speed(), nativeOptions.adena(), 0, nativeOptions.classIndex(), nativeOptions.level(), nativeOptions.epochMinute(), nativeOptions.gatekeeperAllowed(), "supplies.no_return_scroll", null, 0, nativeOptions.remainingMillis(), nativeOptions.blockedEdges());
				final var options = income(cached(profileId).goal) ? incomeTravelOptions(suppliedOptions) : suppliedOptions;
				final var request = new PhantomNavigationRequest(profileId, trip.origin, trip.requestDestination, now, trip.requestDeadline, _navigation.policy().maximumRouteDistance());
				final var submission = trip.walkBudget == null ? _navigation.submitTravelPlan(request, options) : _navigation.submitWalkEpisode(request, trip.walkBudget.visited());
				trip.requestId = submission.requestId();
				if (submission.immediateResult() != null)
				{
					_navigation.consume(trip.requestId);
					return acceptRoute(profileId, trip, submission.immediateResult(), now);
				}
				if (submission.status() != PhantomNavigationService.SubmissionStatus.ACCEPTED || trip.requestId <= 0) { clearRoute(profileId, trip); trip.retryAt = now + TimeUnit.MILLISECONDS.toNanos(500); }
				trip.reason = "supplies.navigation.requested"; return null;
			}
			final var result = _navigation.consume(trip.requestId).orElse(null);
			if (result == null) { trip.reason = "supplies.navigation.pending"; return now >= trip.requestDeadline ? "supplies.navigation.deadline" : null; }
			final String failure = acceptRoute(profileId, trip, result, now);
			if (failure != null || trip.plan == null) { return failure; }
		}
		if (trip.stage >= trip.plan.stages().size()) { trip.reason = "supplies.navigation.arrived"; return null; }
		final var stage = trip.plan.stages().get(trip.stage);
		if (cancelled(context, binding, player, trip.intentDeadline)) { return "supplies.navigation.cancelled"; }
		if (stage.mode() == PhantomTravelStrategy.Mode.GK)
		{
			if (income(cached(profileId).goal) && PhantomNormalGatekeeperTravel.phantomMaximumFee(stage.gatekeeper(), player.getClassIndex(), player.getLevel()) != 0) { return "income.navigation.paid_gk_unsupported"; }
			final var receipt = PhantomNativeTravelActions.gatekeeper(player, stage.gatekeeper());
			final String evidence = "supplies.native_gatekeeper_" + receipt.status().name().toLowerCase(java.util.Locale.ROOT) + ";fee=" + receipt.fee() + ";adena=" + receipt.adenaBefore() + "->" + receipt.adenaAfter() + ";from=" + receipt.before() + ";to=" + receipt.after();
			cached(profileId).gatekeeper = evidence; trip.reason = evidence;
			if (receipt.status() != PhantomNativeTravelActions.Status.ARRIVED) { return evidence; }
			trip.stage++; trip.waypoint = 0; trip.issued = null; return null;
		}
		if (stage.mode() != PhantomTravelStrategy.Mode.WALK) { return "supplies.navigation.unsupported_native_stage"; }
		final var current = PhantomNativeTravelActions.point(player);
		while (trip.waypoint + 1 < stage.points().size() && current.distanceTo(stage.points().get(trip.waypoint)) <= _navigation.arrivalRadius() && _native.canWalkDirect(current, stage.points().get(trip.waypoint + 1))) { trip.waypoint++; }
		final var waypoint = stage.points().get(trip.waypoint);
		final boolean lastWaypoint = trip.waypoint + 1 == stage.points().size();
		final boolean reached = lastWaypoint && trip.walkBudget != null ? current.equals(waypoint)
			: current.distanceTo(waypoint) <= (lastWaypoint ? _navigation.arrivalRadius() : Math.min(4, _navigation.arrivalRadius()));
		if (reached)
		{
			if (lastWaypoint)
			{
				stopOwnedMove(trip);
				if (trip.walkBudget != null && !trip.walkBudget.checkpoint(current, now)) { return "supplies.navigation.checkpoint_rejected"; }
				persistTrip(profileId, trip, now, false);
				trip.stage++; trip.waypoint = 0;
			}
			else { trip.waypoint++; }
			trip.reason = "supplies.native.waypoint"; return null;
		}
		if (player.isMovementDisabled() || player.getMoveSpeed() <= 0) { return "supplies.native.movement_disabled"; }
		if (!player.isMoving())
		{
			if (!_native.canWalkDirect(current, waypoint))
			{
				cached(profileId).navigationRefusal = "from=" + current + ";to=" + waypoint + ";stage=" + trip.stage + ";waypoint=" + trip.waypoint + ";replan=" + trip.segmentReplans;
				if (++trip.segmentReplans > 3) { return "supplies.native.segment_changed"; }
				persistTrip(profileId, trip, now, false);
				clearRoute(profileId, trip); trip.retryAt = now + _navigation.policy().pathfindingCooldownMillis() * 1_000_000L; trip.reason = "supplies.native.segment_replan"; return null;
			}
			if (cancelled(context, binding, player, trip.intentDeadline)) { return "supplies.navigation.cancelled"; }
			player.getAI().setIntention(Intention.MOVE_TO, new Location(waypoint.x(), waypoint.y(), waypoint.z()));
			if (!player.isMoving()) { return "supplies.native.move_rejected"; }
			trip.issued = new PhantomNavigationPoint(player.getXdestination(), player.getYdestination(), player.getZdestination(), 0);
			if (!_native.canWalkDirect(current, trip.issued)) { stopOwnedMove(trip); return "supplies.native.issued_segment_unproven"; }
		}
		trip.reason = "supplies.native.walking"; return null;
	}

	private String acceptRoute(long profileId, Trip trip, PhantomNavigationResult result, long now)
	{
		if (Set.of(PhantomNavigationResult.Status.COOLDOWN, PhantomNavigationResult.Status.PROFILE_BUSY, PhantomNavigationResult.Status.QUEUE_BACKPRESSURE).contains(result.status()))
		{
			clearRoute(profileId, trip); trip.retryAt = now + TimeUnit.MILLISECONDS.toNanos(500); return null;
		}
		if (result.route() == null)
		{
			cached(profileId).navigationRefusal = "status=" + result.status() + ";origin=" + trip.origin + ";requested=" + trip.requestDestination + ";destination=" + trip.destination()
				+ ";actual=" + PhantomNativeTravelActions.point(trip.player) + ";approach=" + trip.destinationIndex + ";local=" + trip.localAttempt + ";stage=" + trip.stage + ";waypoint=" + trip.waypoint + ";remainingMs=" + Math.max(0, (trip.deadline - now) / 1_000_000);
			if (trip.walkBudget == null && trip.player.getMoveSpeed() > 0 && trip.origin.distanceTo(trip.destination()) <= _navigation.policy().maximumRouteDistance()
				&& Set.of(PhantomNavigationResult.Status.NO_PATH, PhantomNavigationResult.Status.ROUTE_OBSTRUCTED, PhantomNavigationResult.Status.ROUTE_BUDGET_EXCEEDED).contains(result.status()))
			{
				if (!walkFitsRemaining(trip.origin, trip.destination(), trip.player.getMoveSpeed(), Math.max(0, (trip.deadline - now) / 1_000_000))) { return "supplies.navigation.walk_deadline"; }
				// Reuse the existing native detour search and budget; retries never replace this Trip's clock/visited set.
				trip.walkBudget = new NativeWalkBudget(trip.origin, trip.destination(), trip.startedNanos, trip.player.getMoveSpeed(), _navigation.policy());
				clearRoute(profileId, trip);
				trip.retryAt = now + TimeUnit.MILLISECONDS.toNanos(_navigation.policy().pathfindingCooldownMillis());
				trip.reason = "supplies.navigation.walk_episode"; return null;
			}
			return "supplies.navigation." + result.status().name().toLowerCase(java.util.Locale.ROOT);
		}
		if (result.route().mode() == org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRoute.Mode.DIRECT_UNVERIFIED_NO_GEODATA) { return "supplies.navigation.unverified"; }
		PhantomTravelStrategy.Candidate plan;
		if (trip.walkBudget == null) { plan = _navigation.consumeTravelPlan(trip.requestId).orElse(null); }
		else
		{
			if (!result.route().origin().equals(trip.origin)) { return "supplies.navigation.plan_identity"; }
			if (trip.player.getMoveSpeed() <= 0) { return "supplies.native.movement_disabled"; }
			plan = nativeWalkPlan(result.route(), trip.origin, trip.requestDestination, trip.player.getMoveSpeed(), Math.max(0, (trip.deadline - now) / 1_000_000), trip.walkBudget, now);
			if (plan == null) { return "supplies.navigation.travel_budget"; }
		}
		final var endpoint = trip.walkBudget == null ? trip.requestDestination : result.route().destination();
		if (plan == null || !plan.stages().getFirst().from().equals(trip.origin) || !plan.stages().getLast().to().equals(endpoint)) { return "supplies.navigation.plan_identity"; }
		trip.plan = plan; trip.stage = 0; trip.waypoint = 0; trip.reason = "supplies.navigation.ready";
		persistTrip(profileId, trip, now, false); return null;
	}

	public static PhantomTravelStrategy.Candidate nativeWalkPlan(PhantomNavigationRoute route, PhantomNavigationPoint origin, PhantomNavigationPoint destination,
		double speed, long remainingMillis, NativeWalkBudget budget, long now)
	{
		if (route == null || route.mode() == PhantomNavigationRoute.Mode.DIRECT_UNVERIFIED_NO_GEODATA || !route.origin().equals(origin)
			|| budget == null && !route.destination().equals(destination) || !Double.isFinite(speed) || speed <= 0 || remainingMillis < 0) { return null; }
		if (!walkFitsRemaining(origin, destination, speed, remainingMillis)) { return null; }
		final long millis = (long) Math.ceil(1000 * route.totalDistance() / speed);
		if (millis > remainingMillis) { return null; }
		if (budget != null && !budget.admit(route, now)) { return null; }
		return new PhantomTravelStrategy.Candidate("walk.checkpoint", List.of(new PhantomTravelStrategy.Stage(PhantomTravelStrategy.Mode.WALK, origin, route.destination(), route.waypoints(), null, millis, 0, 0)));
	}
	static boolean walkFitsRemaining(PhantomNavigationPoint origin, PhantomNavigationPoint destination, double speed, long remainingMillis)
	{
		if (origin == null || destination == null || origin.instanceId() != destination.instanceId() || !Double.isFinite(speed) || speed <= 0 || remainingMillis < 0) { return false; }
		// A proven checkpoint cannot make the remaining whole WALK faster than its straight chord.
		final double minimumMillis = Math.ceil(1000 * origin.distanceTo(destination) / speed);
		return Double.isFinite(minimumMillis) && minimumMillis <= remainingMillis;
	}

	private Optional<PhantomNavigationPoint> returnDestination(PhantomNavigationPoint field)
	{
		final var geo = GeoEngine.getInstance();
		if (!geo.hasGeo(field.x(), field.y())) { return Optional.empty(); }
		final int z = geo.getHeight(field.x(), field.y(), field.z());
		return Math.abs((long) z - field.z()) <= _navigation.arrivalRadius() ? Optional.of(new PhantomNavigationPoint(field.x(), field.y(), z, 0)) : Optional.empty();
	}

	static int nextLocalCheckpoint(int attempted, List<PhantomNavigationPoint> checkpoints, PhantomNavigationPoint failed)
	{
		// The full travel search has already spent its budget on this exact endpoint.
		// Try a genuinely different leg; exhaustion returns to the existing source/approach policy.
		for (int index = attempted + 1; index < checkpoints.size(); index++)
		{
			if (!checkpoints.get(index).equals(failed)) { return index; }
		}
		return -1;
	}

	private List<PhantomNavigationPoint> approaches(Player player, WorldObject merchant)
	{
		final var geo = GeoEngine.getInstance(); final var result = new ArrayList<PhantomNavigationPoint>();
		final int interactionDistance = merchant instanceof Player owner && owner.getPrivateStoreType() == org.l2jmobius.gameserver.model.actor.enums.player.PrivateStoreType.MANUFACTURE ? 150 : Npc.INTERACTION_DISTANCE;
		final int interactionMargin = interactionDistance - _navigation.arrivalRadius() - 16;
		if (interactionMargin < 0) { return List.of(); }
		for (int radius : new int[] {0, Math.min(64, interactionMargin), Math.min(112, interactionMargin)})
		{
			for (int direction = 0; direction < (radius == 0 ? 1 : 8); direction++)
			{
				final double angle = direction * Math.PI / 4;
				final int x = merchant.getX() + (int) Math.round(radius * Math.cos(angle)), y = merchant.getY() + (int) Math.round(radius * Math.sin(angle));
				if (!geo.hasGeo(x, y)) { continue; }
				final int z = geo.getHeight(x, y, merchant.getZ());
				if (merchant.calculateDistance3D(x, y, z) <= interactionMargin) { final var point = new PhantomNavigationPoint(x, y, z, 0); if (!result.contains(point)) { result.add(point); } }
			}
		}
		result.sort(Comparator.comparingDouble((PhantomNavigationPoint point) -> player.calculateDistance3D(point.x(), point.y(), point.z())).thenComparingInt(PhantomNavigationPoint::x).thenComparingInt(PhantomNavigationPoint::y));
		return List.copyOf(result);
	}

	private static Source source(PhantomGoal goal)
	{
		final long index = goal.constraints().getOrDefault("source.index", -1L);
		final var expected = new HashSet<>(Set.of("source.index"));
		if (goal.constraints().keySet().containsAll(org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.KEYS)) { expected.addAll(org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.KEYS); }
		if (goal.constraints().containsKey("equipment.weapon"))
		{
			if (goal.constraints().get("equipment.weapon") <= 0 || goal.constraints().get("equipment.weapon") > Integer.MAX_VALUE || goal.constraints().getOrDefault("equipment.reserve", -1L) < 0) { throw new IllegalArgumentException("Invalid prospective equipment supply."); }
			expected.addAll(Set.of("equipment.weapon", "equipment.reserve"));
		}
		if (goal.constraints().containsKey("equipment.object")) { if (goal.constraints().get("equipment.object") <= 0 || goal.constraints().get("equipment.object") > Integer.MAX_VALUE) { throw new IllegalArgumentException("Invalid equipment witness."); } expected.add("equipment.object"); }
		if (!PhantomCommerceDecision.MAINTAIN_SUPPLIES.equals(goal.goalType()) || !ACTION.equals(goal.purposeKey()) || goal.target() == null || !"item".equals(goal.target().namespace()) || goal.validSources().isEmpty() || goal.validSources().size() > 3 || !goal.constraints().keySet().equals(expected) || !org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.valid(goal) || index < 0 || index >= goal.validSources().size()) { throw new IllegalArgumentException("Invalid bounded NPC supply intent."); }
		final var ref = goal.validSources().get((int) index); final var fields = ref.key().split(":", -1);
		if (!"supply.npc".equals(ref.namespace()) || fields.length != 6 || Integer.parseInt(fields[0]) != index) { throw new IllegalArgumentException("Invalid selected NPC supply source."); }
		final var source = new Source(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]), Integer.parseInt(fields[3]), Integer.parseInt(fields[4]), Long.parseLong(fields[5]));
		if (source.npcId <= 0 || source.objectId <= 0 || source.listId <= 0 || source.itemId <= 0 || source.count <= 0 || source.count > 600 || source.itemId != Integer.parseInt(goal.target().key())) { throw new IllegalArgumentException("Invalid NPC supply source facts."); }
		return source;
	}
	private static Merchant merchant(Source source)
	{
		return World.getInstance().findObject(source.objectId) instanceof Merchant npc && npc.getId() == source.npcId && npc.getInstanceId() == 0 && npc.isSpawned() && !npc.isAlikeDead() ? npc : null;
	}

	private void clearRoute(long profileId, Trip trip)
	{
		if (trip.requestId > 0) { _navigation.cancel(profileId, trip.requestId); }
		stopOwnedMove(trip); trip.requestId = 0; trip.plan = null; trip.stage = 0; trip.waypoint = 0;
	}
	private void cleanup(long profileId)
	{
		cancelRetreat(profileId);
		final Trip trip; synchronized (this) { trip = _trips.get(profileId); }
		if (trip != null)
		{
			final var child = _store.intent(profileId).map(PhantomGoalStore.StoredGoal::goal).orElse(null);
			persistTrip(profileId, trip, System.nanoTime(), child != null && org.l2jmobius.gameserver.phantoms.decision.PhantomJourneyLifetime.paused(child));
			clearRoute(profileId, trip); synchronized (this) { _trips.remove(profileId, trip); }
		}
	}
	private void persistTrip(long profileId, Trip trip, long now, boolean paused)
	{
		final var child = _store.intent(profileId).map(PhantomGoalStore.StoredGoal::goal).orElse(null);
		if (child == null || child.revision() != trip.revision) { return; }
		final var binding = Binding.parse(child);
		if (binding.actorObjectId() != trip.player.getObjectId() || binding.classId() != trip.player.getActiveClass() || binding.classIndex() != trip.player.getClassIndex()) { return; }
		_store.saveRouteProgress(profileId, child, routeProgress(child, trip, now, System.currentTimeMillis(), paused), trip.executionStamp);
	}
	private static PhantomSupplyIntentStore.RouteProgress routeProgress(PhantomGoal child, Trip trip, long now, long wall, boolean paused)
	{
		final var binding = Binding.parse(child);
		return new PhantomSupplyIntentStore.RouteProgress(child.goalId(), child.revision(), child.constraints().getOrDefault("journey.started", 0L), binding.actorObjectId(), binding.classId(), binding.classIndex(), trip.returning,
			trip.destinations, trip.destinationIndex, trip.segmentReplans, trip.localAttempt, Math.min(TimeUnit.DAYS.toNanos(1), Math.max(0, now - trip.startedNanos)),
			Math.max(0, trip.deadline - now), wall, paused, trip.walkBudget == null ? null : trip.walkBudget.suspend(now));
	}
	private void cancelRetreat(long profileId)
	{
		final Retreat owned; synchronized (this) { owned = _retreats.get(profileId); }
		if (_survival == null || owned == null) { return; }
		final var current = _survival.find(profileId).orElse(null);
		if (current != null && current.generation() == owned.generation() && _survival.matchesContentSession(profileId, owned.target(), owned.owner()))
		{
			_survival.cancelContentSession(profileId, owned.generation(), owned.target(), owned.owner());
			if (_survival.consumeContentTerminal(profileId, owned.generation(), owned.target(), owned.owner()).isEmpty()) { return; }
		}
		synchronized (this) { _retreats.remove(profileId, owned); }
	}
	private static void stopOwnedMove(Trip trip)
	{
		final Player player = trip.player; final var issued = trip.issued;
		if (issued != null) { org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.cancelWalk(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNativeTravelActions.OwnedWalk(player, trip.owner, issued)); }
		trip.issued = null;
	}

	public String reason(long profileId) { synchronized (this) { final var trip = _trips.get(profileId); final var cached = cached(profileId); final String reason = trip == null ? Optional.ofNullable(cached.goal).map(PhantomGoal::reasonKey).orElse("") : trip.reason; return cached.navigationRefusal.isEmpty() ? reason : reason + ";native_refusal=" + cached.navigationRefusal; } }
	public String gatekeeperEvidence(long profileId) { return cached(profileId).gatekeeper; }
	public void beginStop()
	{
		final List<Map.Entry<Long, Trip>> trips;
		final List<Long> profiles;
		synchronized (this) { if (_state == State.STOPPED) { return; } _state = State.STOPPING; trips = new ArrayList<>(_trips.entrySet()); profiles = new ArrayList<>(_retreats.keySet()); }
		for (long id : profiles) { cancelRetreat(id); }
		for (var entry : trips)
		{
			synchronized (this) { if (_active.contains(entry.getKey())) { continue; } }
			cleanup(entry.getKey());
		}
		for (long id : acceptedProfiles()) { releaseDemand(id); }
	}
	public boolean finishStop() { beginStop(); synchronized (this) { if (!_active.isEmpty() || !_retreats.isEmpty() || !_trips.isEmpty()) { return false; } _cache.clear(); _state = State.STOPPED; return true; } }
	@Override public void beforeMaterialize(long profileId, int characterObjectId) { cleanup(profileId); synchronized (this) { _cache.remove(profileId); } }
	@Override public void afterPlayerLoad(long profileId, Player player) { }
	@Override public void materializeSucceeded(long profileId, int characterObjectId)
	{
		final var player = World.getInstance().getPlayer(characterObjectId);
		if (player != null)
		{
			PhantomStarterShotService.afterLoad(_profiles, profileId, player);
			PhantomStarterShotService.grantIfNeeded(_profiles, profileId, player);
		}
	}
	@Override public void materializeAborted(long profileId, int characterObjectId) { beforeMaterialize(profileId, characterObjectId); }
	@Override public void beforeStore(long profileId, Player player)
	{
		synchronized (this) { if (_active.contains(profileId)) { throw new IllegalStateException("Supply handler remains active before STORE."); } }
		if (!_store.sourceMayComplete(profileId))
		{
			synchronized (this) { if (_trips.containsKey(profileId) || _retreats.containsKey(profileId)) { throw new IllegalStateException("Foreign execution owner still has uncheckpointed Source controllers."); } _cache.remove(profileId); }
			releaseDemand(profileId); return;
		}
		final var root = _roots.load(profileId).map(PhantomGoalStore.StoredGoal::goal).orElse(null);
		final var child = cached(profileId).goal;
		if (PhantomSupplyIntentStore.upgrade(child) && (_upgrades == null || !_upgrades.settleAutomatic(profileId, child, System.currentTimeMillis()))) { throw new IllegalStateException("Native gear upgrade remains uncertain before STORE."); }
		cleanup(profileId);
		if (root != null) { _store.checkpointBeforeStore(profileId, root, System.currentTimeMillis()); }
		synchronized (this) { if (_retreats.containsKey(profileId)) { throw new IllegalStateException("Supply survival cleanup is still pending before STORE."); } }
		releaseDemand(profileId); synchronized (this) { _cache.remove(profileId); }
	}
	@Override public void afterStore(long profileId, Player player) { }

	private static final class Cached
	{
		private volatile PhantomGoal goal, offer, saOffer;
		private volatile long row;
		private String facts = "";
		private volatile String gatekeeper = "";
		private volatile String navigationRefusal = "";
		private String equipmentFacts = "";
		private boolean equipmentRequired;
		private int farmGearItem;
		private long farmGearUntil;
		private volatile GearMaterials gearMaterials;
		private long nextEquipmentCheck;
		private long nextSaCheck;
		private PhantomGoal equipmentOffer;
		private long nextCheck;
		private long nextMaintenanceCheck;
		private PhantomGoal maintenanceOffer;
		private boolean maintenancePressure;
		private Cached(PhantomGoal value, long version) { goal = value; row = version; }
	}
	private static final class Trip
	{
		private final Player player;
		private final PlayerNativeWork.Owner owner;
		private final org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionAdmission.Stamp executionStamp;
		private final long revision, startedNanos, deadline, intentDeadline;
		private final boolean returning;
		private final List<PhantomNavigationPoint> destinations;
		private int destinationIndex, stage, waypoint, segmentReplans, localAttempt = -1;
		private long requestId, requestDeadline, retryAt;
		private PhantomNavigationPoint origin, issued, requestDestination;
		private PhantomTravelStrategy.Candidate plan;
		private NativeWalkBudget walkBudget;
		private String reason = "supplies.navigation.new";
		private Trip(Player actor, long childRevision, boolean returnTrip, List<PhantomNavigationPoint> points, long started, long legDeadline, long durableDeadline)
		{
			player = actor; owner = actor.getNativeWorkOwner(); revision = childRevision; returning = returnTrip; destinations = points; startedNanos = started; deadline = legDeadline; intentDeadline = durableDeadline;
			executionStamp = owner instanceof org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope scope ? scope.currentExecutionStamp() : null;
		}
		private PhantomNavigationPoint destination() { return destinations.get(destinationIndex); }
	}
	private record Source(int npcId, int objectId, int listId, int itemId, long count) { }
	private record Retreat(int target, long generation, String owner) { }

	private record Choice(int npcId, int objectId, int listId, int itemId, long count, double distance, long price, long fees)
	{
		private double deliveredUnitCost() { return price + fees / (double) count; }
	}
	private enum State { NEW, RUNNING, STOPPING, STOPPED }
}
