/*
 * Copyright (c) 2013 L2jMobius
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR
 * IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package org.l2jmobius.gameserver.phantoms.navigation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.LongSupplier;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.phantoms.PhantomMetrics;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationBackend.CapabilitySnapshot;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationResult.Status;
import org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRoute.Mode;

/**
 * Inert, bounded direct-first local route planner. It never owns or moves an actor.
 */
public final class PhantomNavigationService
{
	public enum ServiceState
	{
		NEW,
		RUNNING,
		STOPPING,
		STOPPED
	}

	public enum SubmissionStatus
	{
		ACCEPTED,
		COMPLETED,
		REJECTED
	}

	public enum RequestState
	{
		DIRECT_CHECK,
		QUEUED,
		IN_FLIGHT,
		TERMINAL
	}

	public enum CancelStatus
	{
		CANCELLED_QUEUED,
		CANCELLATION_REQUESTED,
		STALE,
		NOT_FOUND
	}

	public enum BeginStopResult
	{
		STARTED,
		ALREADY_STOPPING,
		ALREADY_STOPPED
	}

	@FunctionalInterface
	public interface Dispatcher
	{
		boolean dispatch(Runnable worker);
	}

	private final Object _monitor = new Object();
	private final Object _dispatchGate = new Object();
	private final PhantomNavigationPolicy _policy;
	private final PhantomNavigationBackend _backend;
	private volatile PhantomGeoTrainer _geoTrainer;
	private final Dispatcher _dispatcher;
	private final LongSupplier _clock;
	private final PhantomMetrics _metrics;
	private final PhantomNavigationProgressTracker _progressTracker;
	private final ArrayBlockingQueue<RequestEntry> _queue;
	private final Map<Long, RequestEntry> _activeByRequest = new LinkedHashMap<>();
	private final Map<Long, RequestEntry> _activeByProfile = new LinkedHashMap<>();
	private final Set<RequestEntry> _geoProbes = new HashSet<>(2);
	private final LinkedHashMap<Long, PhantomNavigationResult> _completed = new LinkedHashMap<>();
	private final LinkedHashMap<Long, PhantomTravelStrategy.Candidate> _completedTravelPlans = new LinkedHashMap<>();
	private final LinkedHashMap<CacheKey, CacheEntry> _cache = new LinkedHashMap<>(16, 0.75f, true);
	private final LinkedHashMap<Long, Long> _cooldowns = new LinkedHashMap<>(16, 0.75f, true);
	private final List<WorkerClaim> _workerClaims = new ArrayList<>(2);
	private ServiceState _state = ServiceState.NEW;
	private long _requestSequence;
	private int _workers;
	private int _peakQueue;
	private int _peakWorkers;
	private int _peakCache;

	public PhantomNavigationService(PhantomMetrics metrics)
	{
		this(
			PhantomNavigationPolicy.productionDefaults(),
			new L2jNavigationBackend(),
			worker -> ThreadPool.schedule(worker, 0) != null,
			System::nanoTime,
			metrics);
	}

	public PhantomNavigationService(PhantomNavigationPolicy policy, PhantomNavigationBackend backend, Dispatcher dispatcher, LongSupplier clock, PhantomMetrics metrics)
	{
		_policy = Objects.requireNonNull(policy, "policy");
		_backend = Objects.requireNonNull(backend, "backend");
		_dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
		_clock = Objects.requireNonNull(clock, "clock");
		_metrics = Objects.requireNonNull(metrics, "metrics");
		_progressTracker = new PhantomNavigationProgressTracker(policy, metrics);
		_queue = new ArrayBlockingQueue<>(policy.maximumQueuedRequests());
	}

	public boolean start()
	{
		synchronized (_monitor)
		{
			if (_state != ServiceState.NEW)
			{
				return false;
			}
			_state = ServiceState.RUNNING;
			return true;
		}
	}

	public Submission submit(PhantomNavigationRequest request)
	{
		return submit(request, false, null);
	}

	/** Opt-in visible WALK: same queue, workers, cancellation and limits as ordinary navigation. */
	public Submission submitWalkCorridor(PhantomNavigationRequest request)
	{
		return submit(request, true, null);
	}

	/** Same local corridor and limits, with a directed, arrival-proven detour before stock search. */
	public Submission submitLearningWalk(PhantomNavigationRequest request, Set<PhantomWalkCorridorPlanner.Edge> blocked)
	{
		if (blocked.size() > 16) { throw new IllegalArgumentException("Too many learning WALK exclusions."); }
		return submit(request, true, false, null, Set.of(), Set.copyOf(blocked), true, false, null, new ItineraryWalk(List.of(), true));
	}

	public boolean canWalkNow(PhantomNavigationPoint from, PhantomNavigationPoint to)
	{
		return from.instanceId() == to.instanceId() && from.distanceTo(to) <= _policy.maximumRouteDistance() && _backend.canWalkDirect(from, to);
	}
	/** Opt-in hierarchical WALK. A successful route ends at its factual local checkpoint. */
	public Submission submitWalkEpisode(PhantomNavigationRequest request)
	{
		return submit(request, true, true, null);
	}
	public Submission submitWalkEpisode(PhantomNavigationRequest request, java.util.Set<PhantomNavigationPoint> visited)
	{
		if (visited.size() > 64) { throw new IllegalArgumentException("Too many physical episode checkpoints."); }
		return submit(request, true, true, null, java.util.Set.copyOf(visited));
	}

	public void startRouteLearning(java.nio.file.Path datapack, org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery topology)
	{
		synchronized (_monitor)
		{
			if (_state == ServiceState.RUNNING && _geoTrainer == null) { _geoTrainer = PhantomGeoTrainer.start(datapack, this, topology); }
		}
	}

	public PhantomRouteLearning routeLearning()
	{
		final var trainer = _geoTrainer;
		return trainer == null ? null : trainer.memory();
	}

	public PhantomPhysicalGeoScout installPhysicalScout(java.util.function.Function<PhantomPhysicalGeoScout.Settings, PhantomPhysicalGeoScout> factory)
	{
		final var trainer = _geoTrainer;
		return trainer == null ? null : trainer.installPhysicalScout(factory);
	}

	public Submission submitSoloWalk(PhantomNavigationRequest request, boolean episode, java.util.Set<PhantomNavigationPoint> visited, java.util.Set<PhantomWalkCorridorPlanner.Edge> blocked)
	{
		if (visited.size() > 64 || blocked.size() > 16) { throw new IllegalArgumentException("Too many physical WALK checkpoints or exclusions."); }
		return submit(request, true, episode, null, java.util.Set.copyOf(visited), java.util.Set.copyOf(blocked), true, false);
	}

	boolean canProbeGeo()
	{
		synchronized (_monitor)
		{
			return _state == ServiceState.RUNNING && _queue.isEmpty() && _workers < _policy.maximumConcurrentPathfinders()
				&& _activeByRequest.size() == _geoProbes.size();
		}
	}

	Submission submitGeoProbe(PhantomNavigationRequest request)
	{
		return submit(request, true, false, null, java.util.Set.of(), java.util.Set.of(), false, true);
	}

	Submission submitScoutWalk(PhantomNavigationRequest request, java.util.Set<PhantomNavigationPoint> visited, java.util.Set<PhantomWalkCorridorPlanner.Edge> blocked)
	{
		return submit(request, true, true, null, java.util.Set.copyOf(visited), java.util.Set.copyOf(blocked), true, true);
	}
	public Submission submitTravelPlan(PhantomNavigationRequest request, PhantomTravelStrategy.Options options)
	{
		return submit(request, true, Objects.requireNonNull(options, "options"));
	}

	public Submission submitCrossRegionTravel(PhantomNavigationRequest request, PhantomTravelStrategy.Options options)
	{
		return submit(request, true, false, Objects.requireNonNull(options), Set.of(), Set.of(), false, false, null, new ItineraryWalk(List.of()));
	}

	/** Releases a bounded WALK window. Its destination may be short of the caller's goal. */
	public Submission submitCrossRegionWalk(PhantomNavigationRequest request, Set<PhantomNavigationPoint> visited, Set<PhantomWalkCorridorPlanner.Edge> blocked)
	{
		if (visited.size() > 64 || blocked.size() > 16) { throw new IllegalArgumentException("Too many WALK checkpoints or exclusions."); }
		return submit(request, true, true, null, Set.copyOf(visited), Set.copyOf(blocked), true, false, null, new ItineraryWalk(List.of()));
	}

	public Submission submitItinerarySection(PhantomNavigationRequest request, List<PhantomNavigationPoint> points, Set<PhantomWalkCorridorPlanner.Edge> blocked)
	{
		if (points.isEmpty() || points.size() > _policy.maximumWaypoints() || !points.getLast().equals(request.destination()) || blocked.size() > 16)
		{
			throw new IllegalArgumentException("Invalid WALK itinerary section.");
		}
		return submit(request, true, false, null, Set.of(), Set.copyOf(blocked), true, false, null, new ItineraryWalk(List.copyOf(points)));
	}

	/** Common submission boundary for a group's first route and each replacement section. */
	public Submission submitPartyRoute(PhantomNavigationRequest request, boolean farmWalk, boolean segmented,
		List<PhantomNavigationPoint> section, Set<PhantomNavigationPoint> visited, Set<PhantomWalkCorridorPlanner.Edge> blocked)
	{
		if (!section.isEmpty()) { return submitItinerarySection(request, section, blocked); }
		if (segmented) { return submitCrossRegionWalk(request, visited, blocked); }
		return farmWalk ? submitWalkCorridor(request) : submit(request);
	}

	public Submission submitFarmSwim(PhantomNavigationRequest request, PhantomFarmSwimRoute.Geometry geometry, double speed, long availableMillis)
	{
		return submit(request, true, true, null, Set.of(), Set.of(), false, false,
			new SwimSearch(Objects.requireNonNull(geometry), speed, availableMillis));
	}
	public Optional<PhantomTravelStrategy.Candidate> consumeTravelPlan(long requestId)
	{
		synchronized (_monitor) { return Optional.ofNullable(_completedTravelPlans.remove(requestId)); }
	}

	private Submission submit(PhantomNavigationRequest request, boolean walkCorridor, PhantomTravelStrategy.Options travelOptions)
	{
		return submit(request, walkCorridor, false, travelOptions);
	}
	private Submission submit(PhantomNavigationRequest request, boolean walkCorridor, boolean walkEpisode, PhantomTravelStrategy.Options travelOptions)
	{
		return submit(request, walkCorridor, walkEpisode, travelOptions, java.util.Set.of());
	}
	private Submission submit(PhantomNavigationRequest request, boolean walkCorridor, boolean walkEpisode, PhantomTravelStrategy.Options travelOptions, java.util.Set<PhantomNavigationPoint> visited)
	{
		return submit(request, walkCorridor, walkEpisode, travelOptions, visited, java.util.Set.of(), false, false);
	}

	private Submission submit(PhantomNavigationRequest request, boolean walkCorridor, boolean walkEpisode, PhantomTravelStrategy.Options travelOptions,
		java.util.Set<PhantomNavigationPoint> visited, java.util.Set<PhantomWalkCorridorPlanner.Edge> blocked, boolean soloWalk, boolean geoProbe)
	{
		return submit(request, walkCorridor, walkEpisode, travelOptions, visited, blocked, soloWalk, geoProbe, null);
	}

	private Submission submit(PhantomNavigationRequest request, boolean walkCorridor, boolean walkEpisode, PhantomTravelStrategy.Options travelOptions,
		java.util.Set<PhantomNavigationPoint> visited, java.util.Set<PhantomWalkCorridorPlanner.Edge> blocked, boolean soloWalk, boolean geoProbe, SwimSearch swim)
	{
		return submit(request, walkCorridor, walkEpisode, travelOptions, visited, blocked, soloWalk, geoProbe, swim, null);
	}

	private Submission submit(PhantomNavigationRequest request, boolean walkCorridor, boolean walkEpisode, PhantomTravelStrategy.Options travelOptions,
		java.util.Set<PhantomNavigationPoint> visited, java.util.Set<PhantomWalkCorridorPlanner.Edge> blocked, boolean soloWalk, boolean geoProbe,
		SwimSearch swim, ItineraryWalk itinerary)
	{
		Objects.requireNonNull(request, "request");
		final RequestEntry entry;
		synchronized (_monitor)
		{
			if (_state != ServiceState.RUNNING)
			{
				_metrics.recordNavigationSubmissionRejected();
				return rejected(request.profileId(), Status.SERVICE_NOT_RUNNING);
			}
			if (geoProbe && !canProbeGeo()) { return rejected(request.profileId(), Status.QUEUE_BACKPRESSURE); }
			if (_activeByProfile.containsKey(request.profileId()))
			{
				_metrics.recordNavigationSubmissionRejected();
				return rejected(request.profileId(), Status.PROFILE_BUSY);
			}
			if (_activeByProfile.size() >= _policy.maximumTrackedProfiles())
			{
				_metrics.recordNavigationSubmissionRejected();
				return rejected(request.profileId(), Status.QUEUE_BACKPRESSURE);
			}
			final long requestId = nextRequestIdLocked();
			if (requestId == 0)
			{
				_metrics.recordNavigationSubmissionRejected();
				return rejected(request.profileId(), Status.BACKEND_FAILURE);
			}
			entry = new RequestEntry(requestId, request, walkCorridor, walkEpisode, travelOptions, visited, blocked, soloWalk, geoProbe, swim, itinerary);
			_activeByRequest.put(requestId, entry);
			_activeByProfile.put(request.profileId(), entry);
			if (geoProbe) { _geoProbes.add(entry); }
			else if (!_geoProbes.isEmpty())
			{
				// Cancel queued probes before they can run and let in-flight GeoData yield cooperatively.
				for (var probe : List.copyOf(_geoProbes)) { cancel(probe._request.profileId(), probe._requestId); }
			}
		}
		return processDirect(entry);
	}

	public CancelResult cancel(long profileId, long requestId)
	{
		synchronized (_monitor)
		{
			final RequestEntry entry = _activeByRequest.get(requestId);
			if (entry == null)
			{
				return new CancelResult(CancelStatus.NOT_FOUND, null);
			}
			if (entry._request.profileId() != profileId)
			{
				return new CancelResult(CancelStatus.STALE, snapshotLocked(entry));
			}
			entry._cancellation.cancel();
			if ((entry._state == RequestState.QUEUED) && _queue.remove(entry))
			{
				_metrics.recordNavigationDequeued();
				final PhantomNavigationResult result = result(entry, Status.CANCELLED, null, false, _clock.getAsLong());
				completeLocked(entry, result, true);
				_metrics.recordNavigationPathCancelled();
				return new CancelResult(CancelStatus.CANCELLED_QUEUED, snapshot(result));
			}
			return new CancelResult(CancelStatus.CANCELLATION_REQUESTED, snapshotLocked(entry));
		}
	}

	public Optional<RequestSnapshot> find(long requestId)
	{
		synchronized (_monitor)
		{
			final RequestEntry active = _activeByRequest.get(requestId);
			if (active != null)
			{
				return Optional.of(snapshotLocked(active));
			}
			final PhantomNavigationResult terminal = _completed.get(requestId);
			return terminal == null ? Optional.empty() : Optional.of(snapshot(terminal));
		}
	}

	public Optional<PhantomNavigationResult> consume(long requestId)
	{
		synchronized (_monitor)
		{
			return Optional.ofNullable(_completed.remove(requestId));
		}
	}

	public int arrivalRadius()
	{
		return _policy.arrivalRadius();
	}

	public ServiceSnapshot snapshot()
	{
		synchronized (_monitor)
		{
			return new ServiceSnapshot(
				_state,
				_activeByRequest.size(),
				_queue.size(),
				_policy.maximumQueuedRequests(),
				_peakQueue,
				_workers,
				_policy.maximumConcurrentPathfinders(),
				_peakWorkers,
				_cache.size(),
				_policy.maximumCacheEntries(),
				_peakCache,
				_completed.size(),
				_cooldowns.size(),
				_progressTracker.activeAttempts());
		}
	}

	public PhantomNavigationPolicy policy()
	{
		return _policy;
	}

	public PhantomNavigationProgressTracker progressTracker()
	{
		return _progressTracker;
	}

	public BeginStopResult beginStop()
	{
		synchronized (_dispatchGate)
		{
			synchronized (_monitor)
			{
				if (_state == ServiceState.STOPPED)
				{
					return BeginStopResult.ALREADY_STOPPED;
				}
				if (_state == ServiceState.STOPPING)
				{
					return BeginStopResult.ALREADY_STOPPING;
				}
				_state = ServiceState.STOPPING;
				if (_geoTrainer != null) { _geoTrainer.beginStop(); }
				RequestEntry queued;
				while ((queued = _queue.poll()) != null)
				{
					_metrics.recordNavigationDequeued();
					queued._cancellation.cancel();
					completeLocked(queued, result(queued, Status.CANCELLED, null, false, _clock.getAsLong()), true);
					_metrics.recordNavigationPathCancelled();
				}
				for (RequestEntry active : List.copyOf(_activeByRequest.values()))
				{
					active._cancellation.cancel();
				}
				for (WorkerClaim claim : List.copyOf(_workerClaims))
				{
					if (!claim._accepted)
					{
						releaseWorkerClaimLocked(claim);
					}
				}
				_progressTracker.cancelAll();
				return BeginStopResult.STARTED;
			}
		}
	}

	public boolean finishStop()
	{
		synchronized (_monitor)
		{
			if (_state == ServiceState.STOPPED)
			{
				return false;
			}
			if ((_state != ServiceState.STOPPING) && (_state != ServiceState.NEW))
			{
				_metrics.recordNavigationFinishStopFailure();
				return false;
			}
			if ((_workers != 0) || !_workerClaims.isEmpty() || !_activeByRequest.isEmpty() || !_queue.isEmpty() || (_geoTrainer != null && !_geoTrainer.stopped()))
			{
				_metrics.recordNavigationFinishStopFailure();
				return false;
			}
			_cache.clear();
			_cooldowns.clear();
			_completed.clear();
			_completedTravelPlans.clear();
			_state = ServiceState.STOPPED;
			return true;
		}
	}

	private Submission processDirect(RequestEntry entry)
	{
		final long cancellationGeneration = entry._initialCancellationGeneration;
		synchronized (_monitor)
		{
			if (!isCurrentLocked(entry))
			{
				return completedOrCancelledLocked(entry);
			}
			if ((_state != ServiceState.RUNNING) || entry._cancellation.changedSince(cancellationGeneration))
			{
				return completeSubmissionLocked(entry, Status.CANCELLED, null, false, true);
			}
		}
		final long preflightLogicalNow = _clock.getAsLong();
		if (entry._cancellation.changedSince(cancellationGeneration))
		{
			return completeSubmission(entry, Status.CANCELLED, null, false);
		}
		if (deadlineExpired(entry._request, preflightLogicalNow))
		{
			return completeSubmission(entry, Status.DEADLINE_EXPIRED, null, false);
		}
		final double directDistance = entry._request.origin().distanceTo(entry._request.destination());
		if (!Double.isFinite(directDistance) || (entry._travelOptions == null && !(entry._walkEpisode && entry._itinerary != null) && directDistance > routeDistanceBudget(entry._request)))
		{
			entry._proof = new PhantomNavigationResult.BudgetProof(PhantomNavigationResult.LimitKind.PATH_DISTANCE, requestKind(entry), entry._request.origin(), entry._request.destination(), routeDistanceBudget(entry._request), Double.isFinite(directDistance) ? directDistance : -1, _policy.maximumWaypoints(), -1, -1, -1, -1, -1, -1, entry._request.destination(), entry._request.destination());
			_metrics.recordNavigationRouteBudgetRejected();
			return completeSubmission(entry, Status.ROUTE_BUDGET_EXCEEDED, null, false);
		}

		final CapabilitySnapshot capability;
		final boolean direct;
		try
		{
			capability = Objects.requireNonNull(_backend.capability(entry._request.origin(), entry._request.destination()), "Backend capability must not be null.");
			entry._capability = capability;
			direct = entry._swim == null && entry._travelOptions == null && (entry._itinerary == null || entry._itinerary.points().isEmpty())
				&& (!entry._walkEpisode || directDistance <= PhantomNativeTravelActions.LOCAL_WALK_DISTANCE)
				&& canMove(entry, entry._request.origin(), entry._request.destination());
		}
		catch (Throwable throwable)
		{
			return completeSubmission(entry, Status.BACKEND_FAILURE, null, false);
		}
		if (entry._cancellation.changedSince(cancellationGeneration))
		{
			return completeSubmission(entry, Status.CANCELLED, null, false);
		}
		final long logicalNow = _clock.getAsLong();
		if (deadlineExpired(entry._request, logicalNow))
		{
			return completeSubmission(entry, Status.DEADLINE_EXPIRED, null, false);
		}
		if (direct && entry._travelOptions == null)
		{
			final Status status;
			final Mode mode;
			if ((capability.mode() == PhantomNavigationCapability.GEODATA_DIRECT_ONLY) || (capability.mode() == PhantomNavigationCapability.GEODATA_PATHFINDING))
			{
				status = Status.DIRECT_VALIDATED;
				mode = Mode.DIRECT_VALIDATED;
			}
			else
			{
				status = Status.DIRECT_UNVERIFIED_NO_GEODATA;
				mode = Mode.DIRECT_UNVERIFIED_NO_GEODATA;
			}
			try
			{
				final PhantomNavigationRoute route = new PhantomNavigationRoute(mode, entry._request.origin(), entry._request.destination(), List.of(entry._request.destination()), capability, logicalNow, false, 1, routeDistanceBudget(entry._request));
				if (status == Status.DIRECT_VALIDATED)
				{
					_metrics.recordNavigationDirectValidated();
				}
				else
				{
					_metrics.recordNavigationDirectUnverified();
				}
				return completeSubmission(entry, status, route, false);
			}
			catch (IllegalArgumentException e)
			{
				_metrics.recordNavigationRouteBudgetRejected();
				return completeSubmission(entry, Status.ROUTE_BUDGET_EXCEEDED, null, false);
			}
		}

		switch (capability.mode())
		{
			case NO_GEODATA, PARTIAL_GEODATA:
				return completeSubmission(entry, Status.NO_GEODATA, null, false);
			case GEODATA_DIRECT_ONLY:
				return completeSubmission(entry, Status.PATHFINDING_DISABLED, null, false);
			case GEODATA_PATHFINDING:
				break;
			default:
				return completeSubmission(entry, Status.BACKEND_FAILURE, null, false);
		}

		if (entry._travelOptions == null && !entry._walkEpisode && entry._request.origin().distanceTo(entry._request.destination()) > _policy.maximumLocalStraightDistance())
		{
			entry._proof = new PhantomNavigationResult.BudgetProof(PhantomNavigationResult.LimitKind.CHORD_DISTANCE, requestKind(entry), entry._request.origin(), entry._request.destination(), _policy.maximumLocalStraightDistance(), entry._request.origin().distanceTo(entry._request.destination()), _policy.maximumWaypoints(), -1, -1, -1, -1, -1, -1, entry._request.destination(), entry._request.destination());
			_metrics.recordNavigationRouteBudgetRejected();
			return completeSubmission(entry, Status.ROUTE_BUDGET_EXCEEDED, null, false);
		}

		final PhantomNavigationRoute cached = entry._walkCorridor ? null : findRevalidatedCache(entry, logicalNow);
		if (cached != null)
		{
			return completeSubmission(entry, Status.PATH_FOUND, cached, true);
		}
		if (entry._cancellation.changedSince(cancellationGeneration))
		{
			return completeSubmission(entry, Status.CANCELLED, null, false);
		}
		final long afterCache = _clock.getAsLong();
		if (deadlineExpired(entry._request, afterCache))
		{
			return completeSubmission(entry, Status.DEADLINE_EXPIRED, null, false);
		}

		WorkerClaim workerClaim = null;
		synchronized (_monitor)
		{
			if (!isCurrentLocked(entry))
			{
				return completedOrCancelledLocked(entry);
			}
			if (_state != ServiceState.RUNNING)
			{
				return completeSubmissionLocked(entry, Status.CANCELLED, null, false, true);
			}
			if (entry._geoProbe && !canProbeGeo()) { return completeSubmissionLocked(entry, Status.QUEUE_BACKPRESSURE, null, false, true); }
			final Long cooldownUntil = entry._geoProbe ? null : _cooldowns.get(entry._request.profileId());
			if ((cooldownUntil != null) && (cooldownUntil > afterCache))
			{
				_metrics.recordNavigationCooldownRejected();
				return completeSubmissionLocked(entry, Status.COOLDOWN, null, false, true);
			}
			if (cooldownUntil != null)
			{
				_cooldowns.remove(entry._request.profileId());
			}
			entry._state = RequestState.QUEUED;
			if (!_queue.offer(entry))
			{
				_metrics.recordNavigationSubmissionRejected();
				final PhantomNavigationResult result = result(entry, Status.QUEUE_BACKPRESSURE, null, false, afterCache);
				completeLocked(entry, result, false);
				return new Submission(SubmissionStatus.REJECTED, entry._requestId, entry._capability.mode(), result);
			}
			_metrics.recordNavigationQueued();
			markSubmissionAcceptedLocked(entry);
			_peakQueue = Math.max(_peakQueue, _queue.size());
			if (_workers < _policy.maximumConcurrentPathfinders())
			{
				workerClaim = claimWorkerLocked();
			}
		}

		if (workerClaim != null)
		{
			final Submission dispatchResult = dispatchClaimedWorker(entry, workerClaim);
			if (dispatchResult != null)
			{
				return dispatchResult;
			}
		}
		synchronized (_monitor)
		{
			final PhantomNavigationResult completed = _completed.get(entry._requestId);
			if (completed != null)
			{
				return new Submission(SubmissionStatus.COMPLETED, entry._requestId, entry._capability.mode(), completed);
			}
			return new Submission(SubmissionStatus.ACCEPTED, entry._requestId, entry._capability.mode(), null);
		}
	}

	private PhantomNavigationRoute findRevalidatedCache(RequestEntry entry, long logicalNow)
	{
		final CacheKey key = new CacheKey(entry._request.origin(), entry._request.destination(), entry._capability);
		final CacheEntry cached;
		synchronized (_monitor)
		{
			cached = _cache.get(key);
			if (cached == null)
			{
				_metrics.recordNavigationCacheMiss();
				return null;
			}
			if ((logicalNow - cached._createdLogicalNanos) >= _policy.cacheTtlNanos())
			{
				_cache.remove(key);
				_metrics.recordNavigationCacheMiss();
				_metrics.recordNavigationCacheInvalidated();
				return null;
			}
		}

		final Status validationStatus = validateSegments(entry, cached._route.waypoints(), entry._initialCancellationGeneration, true);
		if (validationStatus != Status.PATH_FOUND)
		{
			if ((validationStatus != Status.CANCELLED) && (validationStatus != Status.DEADLINE_EXPIRED))
			{
				synchronized (_monitor)
				{
					if (_cache.get(key) == cached)
					{
						_cache.remove(key);
					}
					_metrics.recordNavigationCacheInvalidated();
					_metrics.recordNavigationCacheMiss();
				}
			}
			return null;
		}
		synchronized (_monitor)
		{
			if ((_cache.get(key) != cached) || !entry._capability.equals(cached._route.geodataCapability()))
			{
				_metrics.recordNavigationCacheMiss();
				return null;
			}
			_metrics.recordNavigationCacheHit();
			return cached._route;
		}
	}

	private Submission dispatchClaimedWorker(RequestEntry entry, WorkerClaim claim)
	{
		synchronized (_dispatchGate)
		{
			synchronized (_monitor)
			{
				if (!claim._owned)
				{
					return currentSubmissionLocked(entry);
				}
				if ((_state != ServiceState.RUNNING) || _queue.isEmpty())
				{
					releaseWorkerClaimLocked(claim);
					return currentSubmissionLocked(entry);
				}
			}

			boolean dispatched = false;
			try
			{
				dispatched = _dispatcher.dispatch(() -> drainQueue(claim));
			}
			catch (Throwable throwable)
			{
				dispatched = false;
			}

			synchronized (_monitor)
			{
				if (dispatched)
				{
					if (claim._owned)
					{
						claim._accepted = true;
					}
					return null;
				}
				releaseWorkerClaimLocked(claim);
				if (isCurrentLocked(entry) && (entry._state == RequestState.QUEUED) && !hasAcceptedWorkerLocked() && _queue.remove(entry))
				{
					_metrics.recordNavigationDequeued();
					return completeSubmissionLocked(entry, Status.BACKEND_FAILURE, null, false, true);
				}
				return currentSubmissionLocked(entry);
			}
		}
	}

	private void drainQueue(WorkerClaim claim)
	{
		try
		{
			synchronized (_monitor)
			{
				if (!claim._owned)
				{
					return;
				}
				claim._accepted = true;
			}
			while (true)
			{
				final RequestEntry entry;
				final long cancellationGeneration;
				synchronized (_monitor)
				{
					entry = _queue.poll();
					if (entry == null)
					{
						releaseWorkerClaimLocked(claim);
						return;
					}
					_metrics.recordNavigationDequeued();
					if (!isCurrentLocked(entry) || (entry._state != RequestState.QUEUED))
					{
						continue;
					}
					final long logicalNow = _clock.getAsLong();
					if ((_state != ServiceState.RUNNING) || entry._cancellation.changedSince(0))
					{
						completeLocked(entry, result(entry, Status.CANCELLED, null, false, logicalNow), true);
						_metrics.recordNavigationPathCancelled();
						continue;
					}
					if (deadlineExpired(entry._request, logicalNow))
					{
						completeLocked(entry, result(entry, Status.DEADLINE_EXPIRED, null, false, logicalNow), true);
						_metrics.recordNavigationQueueWaitExpired();
						continue;
					}
					entry._state = RequestState.IN_FLIGHT;
					cancellationGeneration = entry._cancellation.generation();
					_metrics.recordNavigationPathAttempt();
				}

				List<PhantomNavigationPoint> backendPath = null;
				Status corridorStatus = null;
				ValidatedPath validated = null;
				Throwable failure = null;
				try
				{
					if (entry._swim != null)
					{
						final var swim = entry._swim;
						entry._swimPlan = PhantomFarmSwimRoute.plan(entry._request.origin(), entry._request.destination(),
							swim.geometry(), swim.speed(), swim.availableMillis(), () -> interruption(entry, cancellationGeneration) != Status.PATH_FOUND);
						validated = new ValidatedPath(entry._swimPlan == null ? Status.NO_PATH : Status.SWIM_FOUND, null);
					}
					if (entry._soloWalk)
					{
						if (entry._itinerary != null && _backend instanceof L2jNavigationBackend nativeBackend)
						{
							var points = entry._itinerary.points();
							if (entry._walkEpisode)
							{
								final var sections = nativeBackend.learnedSections(entry._request, entry._cancellation, _policy, _clock, routeLearning(), entry._blockedEdges, 100);
								points = sections.isEmpty() || entry._episodeVisited.contains(sections.getFirst().to()) ? List.of() : sections.getFirst().points();
								if (!points.isEmpty()) { entry._selectedPlan = new PhantomTravelStrategy.Candidate("learned.walk", sections, true); }
							}
							if (!points.isEmpty())
							{
								if (entry._walkEpisode) { entry._episodeDestination = points.getLast(); }
								final var origin = entry._request.origin();
								validated = validateBackendPath(entry, points, cancellationGeneration, (from, to) -> nativeBackend.canWalkLearnedFromStage(from, to, origin));
								if (entry._walkEpisode && validated._status != Status.PATH_FOUND)
								{
									validated = null;
									entry._episodeDestination = null;
									entry._selectedPlan = null;
								}
							}
						}
						if (validated == null) { validated = learnedPath(entry, cancellationGeneration); }
					}
					if (validated == null && entry._travelOptions != null)
					{
						final var nativeBackend = _backend instanceof L2jNavigationBackend nativeValue ? nativeValue : new L2jNavigationBackend();
						final var budget = new PhantomWalkCorridorPlanner.Budget();
						final var memory = _backend instanceof L2jNavigationBackend ? routeLearning() : null;
						final boolean far = entry._request.origin().distanceTo(entry._request.destination()) > _policy.maximumLocalStraightDistance();
						var itinerary = entry._itinerary != null && far
							? nativeBackend.planItinerary(entry._request, entry._cancellation, _policy, _clock, entry._travelOptions, memory) : null;
						final var stock = itinerary == null ? nativeBackend.planTravel(entry._request, entry._cancellation, _policy, _clock, entry._travelOptions, _backend, memory, budget) : null;
						if (stock != null && stock.candidate() == null && entry._itinerary != null && !far)
						{
							itinerary = nativeBackend.planItinerary(entry._request, entry._cancellation, _policy, _clock, entry._travelOptions, memory);
						}
						final var planned = itinerary == null ? stock : new L2jNavigationBackend.TravelPlan(Status.PATH_FOUND, itinerary);
						corridorStatus = planned.status(); entry._selectedPlan = planned.candidate();
						backendPath = entry._selectedPlan == null ? null : entry._selectedPlan.stages().getFirst().points();
						if (itinerary != null && _backend instanceof L2jNavigationBackend)
						{
							validated = validateBackendPath(entry, backendPath, cancellationGeneration,
								(from, to) -> nativeBackend.canWalkLearnedFromStage(from, to, entry._request.origin()));
							if (validated._status == Status.ROUTE_OBSTRUCTED)
							{
								final var proof = validated._proof;
								final var excluded = new java.util.HashSet<>(entry._travelOptions.blockedEdges());
								final var failedFrom = proof.failedSegment() == 0 ? entry._request.origin() : backendPath.get(proof.failedSegment() - 1);
								if (excluded.size() < 16 && excluded.add(new PhantomWalkCorridorPlanner.Edge(failedFrom, proof.failedPoint())))
								{
									final var options = entry._travelOptions;
									final var retry = new PhantomTravelStrategy.Options(options.legs(), options.speed(), options.adena(), options.scrolls(),
										options.classIndex(), options.level(), options.epochMinute(), options.gatekeeperAllowed(), options.returnUnavailableReason(),
										options.returnLanding(), options.returnMillis(), options.remainingMillis(), excluded);
									entry._selectedPlan = nativeBackend.planItinerary(entry._request, entry._cancellation, _policy, _clock, retry, memory);
									if (entry._selectedPlan != null)
									{
										validated = validateBackendPath(entry, entry._selectedPlan.stages().getFirst().points(), cancellationGeneration,
											(from, to) -> nativeBackend.canWalkLearnedFromStage(from, to, entry._request.origin()) && !excluded.contains(new PhantomWalkCorridorPlanner.Edge(from, to)));
									}
								}
							}
						}
						final var directWalk = budget.directWalk();
						if ((corridorStatus == Status.NO_PATH || corridorStatus == Status.ROUTE_BUDGET_EXCEEDED) && directWalk != null
							&& (directWalk.status() == PhantomWalkCorridorPlanner.Status.NO_ROUTE_WITHIN_BUDGET || directWalk.status() == PhantomWalkCorridorPlanner.Status.SEARCH_LIMIT))
						{
							final boolean limited = directWalk.status() == PhantomWalkCorridorPlanner.Status.SEARCH_LIMIT;
							entry._proof = PhantomNavigationResult.BudgetProof.context(limited ? PhantomNavigationResult.LimitKind.SEARCH_LIMIT
								: PhantomNavigationResult.LimitKind.NO_PATH_WITHIN_SEARCH, requestKind(entry), entry._request, _policy)
								.search(directWalk);
						}
					}
					else if (validated == null && entry._walkCorridor && (!entry._geoProbe || entry._soloWalk))
					{
						final var nativeBackend = _backend instanceof L2jNavigationBackend nativeValue ? nativeValue : new L2jNavigationBackend();
						final var corridor = nativeBackend.findSoloWalk(entry._request, entry._cancellation, _policy, _clock, _backend,
							entry._blockedEdges, entry._walkEpisode, entry._episodeVisited);
						backendPath = corridor.points();
						entry._proof = PhantomNavigationResult.BudgetProof.context(corridor.status() == PhantomWalkCorridorPlanner.Status.SEARCH_LIMIT ? PhantomNavigationResult.LimitKind.SEARCH_LIMIT
							: corridor.status() == PhantomWalkCorridorPlanner.Status.NO_ROUTE_WITHIN_BUDGET ? PhantomNavigationResult.LimitKind.NO_PATH_WITHIN_SEARCH : PhantomNavigationResult.LimitKind.NONE,
							requestKind(entry), entry._request, _policy).search(corridor);
						if (entry._walkEpisode && corridor.status() == PhantomWalkCorridorPlanner.Status.FOUND && !backendPath.isEmpty()) { entry._episodeDestination = backendPath.getLast(); }
						corridorStatus = switch (corridor.status())
						{
							case FOUND -> Status.PATH_FOUND;
							case SEARCH_LIMIT -> Status.ROUTE_BUDGET_EXCEEDED;
							case CANCELLED -> Status.CANCELLED;
							case DEADLINE_EXPIRED -> Status.DEADLINE_EXPIRED;
							case NO_ROUTE_WITHIN_BUDGET -> Status.NO_PATH;
						};
					}
					else if (validated == null) { backendPath = _backend.findPath(entry._request, entry._cancellation); }
				}
				catch (Throwable throwable)
				{
					failure = throwable;
				}
				if (failure == null)
				{
					try
					{
						if (validated == null) { validated = corridorStatus != null && corridorStatus != Status.PATH_FOUND ? new ValidatedPath(corridorStatus, null) : validateBackendPath(entry, backendPath, cancellationGeneration); }
						if (validated._proof.kind() != PhantomNavigationResult.LimitKind.UNKNOWN)
						{ entry._proof = validated._proof.submission(entry._request, requestKind(entry)).search(entry._proof); }
					}
					catch (Throwable throwable)
					{
						failure = throwable;
					}
				}
				final long completedLogicalNanos = _clock.getAsLong();
				synchronized (_monitor)
				{
					if (!isCurrentLocked(entry))
					{
						continue;
					}
					if (entry._cancellation.changedSince(cancellationGeneration))
					{
						completeLocked(entry, result(entry, Status.CANCELLED, null, false, completedLogicalNanos), true);
						_metrics.recordNavigationPathCancelled();
						continue;
					}
					if (deadlineExpired(entry._request, completedLogicalNanos))
					{
						if (!entry._geoProbe) { setCooldownLocked(entry._request.profileId(), completedLogicalNanos); }
						completeLocked(entry, result(entry, Status.DEADLINE_EXPIRED, null, false, completedLogicalNanos), true);
						_metrics.recordNavigationPathTimedOut();
						continue;
					}
					if (failure != null)
					{
						if (!entry._geoProbe) { setCooldownLocked(entry._request.profileId(), completedLogicalNanos); }
						completeLocked(entry, result(entry, Status.BACKEND_FAILURE, null, false, completedLogicalNanos), true);
						_metrics.recordNavigationPathFailed();
						continue;
					}
					if (validated._status == Status.SWIM_FOUND)
					{
						completeLocked(entry, result(entry, Status.SWIM_FOUND, null, false, completedLogicalNanos), true);
						_metrics.recordNavigationPathSucceeded();
						continue;
					}
					if (validated._status != Status.PATH_FOUND)
					{
						if (!entry._geoProbe) { setCooldownLocked(entry._request.profileId(), completedLogicalNanos); }
						completeLocked(entry, result(entry, validated._status, null, false, completedLogicalNanos), true);
						if (validated._status == Status.NO_PATH)
						{
							_metrics.recordNavigationPathNoPath();
						}
						else if (validated._status == Status.ROUTE_BUDGET_EXCEEDED)
						{
							_metrics.recordNavigationPathFailed();
							_metrics.recordNavigationRouteBudgetRejected();
						}
						else
						{
							_metrics.recordNavigationPathFailed();
						}
						continue;
					}
					if (!entry._walkCorridor) { putCacheLocked(entry, validated._route, completedLogicalNanos); }
					completeLocked(entry, result(entry, Status.PATH_FOUND, validated._route, false, completedLogicalNanos), true);
					_metrics.recordNavigationPathSucceeded();
				}
			}
		}
		finally
		{
			synchronized (_monitor)
			{
				releaseWorkerClaimLocked(claim);
			}
		}
	}

	private ValidatedPath learnedPath(RequestEntry entry, long cancellationGeneration)
	{
		final var memory = routeLearning();
		if (memory == null || !(_backend instanceof L2jNavigationBackend nativeBackend) || entry._request.origin().instanceId() != 0) { return null; }
		final var origin = entry._request.origin();
		final java.util.function.BiPredicate<PhantomNavigationPoint, PhantomNavigationPoint> geometry = entry._geoProbe ? nativeBackend::canWalkLearned
			: (from, to) -> nativeBackend.canWalkLearnedFromStage(from, to, origin);
		final java.util.function.BiPredicate<PhantomNavigationPoint, PhantomNavigationPoint> walk = (from, to) -> permitsSegment(entry, from, to) && geometry.test(from, to);
		final java.util.function.BooleanSupplier interrupted = () -> interruption(entry, cancellationGeneration) != Status.PATH_FOUND;
		final var points = entry._itinerary != null && entry._itinerary.provenOnly()
			? memory.provenTravelWalk(entry._request, _policy, entry._blockedEdges, System.currentTimeMillis(), walk, interrupted)
			: memory.route(entry._request, _policy, entry._walkEpisode, entry._episodeVisited, entry._blockedEdges, System.currentTimeMillis(), walk, interrupted);
		if (points.isEmpty()) { return null; }
		if (entry._walkEpisode) { entry._episodeDestination = points.getLast(); }
		final var validated = validateBackendPath(entry, points, cancellationGeneration, geometry);
		if (validated._status == Status.PATH_FOUND) { return validated; }
		entry._episodeDestination = null;
		return null;
	}

	private ValidatedPath validateBackendPath(RequestEntry entry, List<PhantomNavigationPoint> backendPath, long cancellationGeneration)
	{
		return validateBackendPath(entry, backendPath, cancellationGeneration, (from, to) -> entry._geoProbe && !entry._soloWalk && _backend instanceof L2jNavigationBackend backend
			? backend.canWalkLearned(from, to) : _backend.canWalkDirect(from, to));
	}

	private ValidatedPath validateBackendPath(RequestEntry entry, List<PhantomNavigationPoint> backendPath, long cancellationGeneration,
		java.util.function.BiPredicate<PhantomNavigationPoint, PhantomNavigationPoint> walkGeometry)
	{
		final double maximumDistance = routeDistanceBudget(entry._request);
		final var destination = entry._episodeDestination != null ? entry._episodeDestination : entry._selectedPlan == null ? entry._request.destination() : entry._selectedPlan.stages().getFirst().to();
		if (entry._selectedPlan != null && entry._request.origin().equals(destination))
		{
			final var status = interruption(entry, cancellationGeneration);
			return new ValidatedPath(status, status == Status.PATH_FOUND ? new PhantomNavigationRoute(Mode.COMPUTED, destination, destination, List.of(destination), entry._capability, _clock.getAsLong(), false, _policy.maximumWaypoints(), maximumDistance) : null);
		}
		final var validation = PhantomNativeRouteContract.normalize(entry._request.origin(), destination, backendPath, _policy, maximumDistance,
			(from, to) -> permitsSegment(entry, from, to) && (entry._walkCorridor ? walkGeometry.test(from, to) : _backend.canMoveDirect(from, to)),
			() -> interruption(entry, cancellationGeneration));
		final Status validationStatus = validation.status();
		if (validationStatus != Status.PATH_FOUND)
		{
			if (validationStatus == Status.ROUTE_OBSTRUCTED) { _metrics.recordNavigationComputedRouteObstructed(); }
			return new ValidatedPath(validationStatus, null, validation.proof());
		}
		final var waypoints = validation.waypoints();
		try
		{
			return new ValidatedPath(
				Status.PATH_FOUND,
				new PhantomNavigationRoute(Mode.COMPUTED, entry._request.origin(), destination, waypoints, entry._capability, _clock.getAsLong(), !entry._walkCorridor, _policy.maximumWaypoints(), maximumDistance), validation.proof());
		}
		catch (IllegalArgumentException e)
		{
			return new ValidatedPath(Status.BACKEND_FAILURE, null);
		}
	}

	private Status validateSegments(RequestEntry entry, List<PhantomNavigationPoint> waypoints, long cancellationGeneration, boolean cacheRevalidation)
	{
		final Status result = PhantomNativeRouteContract.validateSegments(entry._request.origin(), waypoints, (from,to) -> canMove(entry, from, to), () -> interruption(entry, cancellationGeneration));
		if (result == Status.ROUTE_OBSTRUCTED)
		{
			if (cacheRevalidation) { _metrics.recordNavigationCacheRouteObstructed(); }
			else { _metrics.recordNavigationComputedRouteObstructed(); }
		}
		return result;
	}

	private Status interruption(RequestEntry entry, long cancellationGeneration)
	{
		return entry._cancellation.changedSince(cancellationGeneration) ? Status.CANCELLED : deadlineExpired(entry._request, _clock.getAsLong()) ? Status.DEADLINE_EXPIRED : Status.PATH_FOUND;
	}

	private WorkerClaim claimWorkerLocked()
	{
		final WorkerClaim claim = new WorkerClaim();
		_workerClaims.add(claim);
		_workers++;
		_peakWorkers = Math.max(_peakWorkers, _workers);
		_metrics.recordNavigationWorkerStarted();
		return claim;
	}

	private void releaseWorkerClaimLocked(WorkerClaim claim)
	{
		if (!claim._owned)
		{
			return;
		}
		claim._owned = false;
		_workerClaims.remove(claim);
		if (_workers <= 0)
		{
			throw new IllegalStateException("Navigation worker ownership became inconsistent.");
		}
		_workers--;
		_metrics.recordNavigationWorkerStopped();
	}

	private boolean hasAcceptedWorkerLocked()
	{
		for (WorkerClaim claim : _workerClaims)
		{
			if (claim._owned && claim._accepted)
			{
				return true;
			}
		}
		return false;
	}

	private Submission currentSubmissionLocked(RequestEntry entry)
	{
		final PhantomNavigationResult completed = _completed.get(entry._requestId);
		if (completed != null)
		{
			return new Submission(SubmissionStatus.COMPLETED, entry._requestId, entry._capability == null ? PhantomNavigationCapability.UNKNOWN : entry._capability.mode(), completed);
		}
		if (isCurrentLocked(entry))
		{
			return new Submission(SubmissionStatus.ACCEPTED, entry._requestId, entry._capability == null ? PhantomNavigationCapability.UNKNOWN : entry._capability.mode(), null);
		}
		return completedOrCancelledLocked(entry);
	}

	private void putCacheLocked(RequestEntry entry, PhantomNavigationRoute route, long logicalNow)
	{
		_cache.put(new CacheKey(entry._request.origin(), entry._request.destination(), entry._capability), new CacheEntry(route, logicalNow));
		while (_cache.size() > _policy.maximumCacheEntries())
		{
			_cache.remove(_cache.keySet().iterator().next());
			_metrics.recordNavigationCacheEvicted();
		}
		_peakCache = Math.max(_peakCache, _cache.size());
	}

	private void setCooldownLocked(long profileId, long logicalNow)
	{
		_cooldowns.put(profileId, saturatingAdd(logicalNow, _policy.pathfindingCooldownNanos()));
		while (_cooldowns.size() > _policy.maximumTrackedProfiles())
		{
			_cooldowns.remove(_cooldowns.keySet().iterator().next());
		}
	}

	private Submission completeSubmission(RequestEntry entry, Status status, PhantomNavigationRoute route, boolean fromCache)
	{
		synchronized (_monitor)
		{
			return completeSubmissionLocked(entry, status, route, fromCache, true);
		}
	}

	private Submission completeSubmissionLocked(RequestEntry entry, Status status, PhantomNavigationRoute route, boolean fromCache, boolean retain)
	{
		if (!isCurrentLocked(entry))
		{
			return completedOrCancelledLocked(entry);
		}
		markSubmissionAcceptedLocked(entry);
		final long completedLogicalNanos = _clock.getAsLong();
		final boolean successful = (status == Status.DIRECT_VALIDATED) || (status == Status.DIRECT_UNVERIFIED_NO_GEODATA) || (status == Status.PATH_FOUND);
		if (successful && ((_state != ServiceState.RUNNING) || entry._cancellation.changedSince(entry._initialCancellationGeneration)))
		{
			status = Status.CANCELLED;
			route = null;
			fromCache = false;
		}
		else if (successful && deadlineExpired(entry._request, completedLogicalNanos))
		{
			status = Status.DEADLINE_EXPIRED;
			route = null;
			fromCache = false;
		}
		final PhantomNavigationResult result = result(entry, status, route, fromCache, completedLogicalNanos);
		completeLocked(entry, result, retain);
		return new Submission(SubmissionStatus.COMPLETED, entry._requestId, entry._capability == null ? PhantomNavigationCapability.UNKNOWN : entry._capability.mode(), result);
	}

	private void completeLocked(RequestEntry entry, PhantomNavigationResult result, boolean retain)
	{
		_activeByRequest.remove(entry._requestId, entry);
		_activeByProfile.remove(entry._request.profileId(), entry);
		if (entry._geoProbe) { _geoProbes.remove(entry); }
		entry._state = RequestState.TERMINAL;
		entry._terminalResult = result;
		if (retain)
		{
			_completed.put(entry._requestId, result);
			if (result.route() != null && entry._selectedPlan != null)
			{
				_completedTravelPlans.put(entry._requestId, entry._selectedPlan);
				while (_completedTravelPlans.size() > _policy.maximumTrackedProfiles()) { _completedTravelPlans.remove(_completedTravelPlans.keySet().iterator().next()); }
			}
			while (_completed.size() > _policy.maximumTrackedProfiles())
			{
				final long oldest = _completed.keySet().iterator().next();
				_completed.remove(oldest); _completedTravelPlans.remove(oldest);
			}
		}
	}

	private Submission completedOrCancelledLocked(RequestEntry entry)
	{
		final PhantomNavigationResult completed = _completed.get(entry._requestId);
		if (completed != null)
		{
			return new Submission(SubmissionStatus.COMPLETED, entry._requestId, entry._capability == null ? PhantomNavigationCapability.UNKNOWN : entry._capability.mode(), completed);
		}
		final PhantomNavigationResult cancelled = result(entry, Status.CANCELLED, null, false, _clock.getAsLong());
		return new Submission(SubmissionStatus.COMPLETED, entry._requestId, entry._capability == null ? PhantomNavigationCapability.UNKNOWN : entry._capability.mode(), cancelled);
	}

	private PhantomNavigationResult result(RequestEntry entry, Status status, PhantomNavigationRoute route, boolean fromCache, long logicalNow)
	{
		final var proof = entry._proof.origin() == null ? PhantomNavigationResult.BudgetProof.context(PhantomNavigationResult.LimitKind.UNKNOWN, requestKind(entry), entry._request, _policy) : entry._proof;
		return new PhantomNavigationResult(status, entry._request.profileId(), entry._requestId, entry._capability, route, fromCache, Math.max(0, logicalNow), proof,
			status == Status.SWIM_FOUND ? entry._swimPlan : null);
	}

	private Submission rejected(long profileId, Status status)
	{
		final PhantomNavigationResult result = new PhantomNavigationResult(status, profileId, 0, null, null, false, Math.max(0, _clock.getAsLong()));
		return new Submission(SubmissionStatus.REJECTED, 0, PhantomNavigationCapability.UNKNOWN, result);
	}

	private boolean isCurrentLocked(RequestEntry entry)
	{
		return (_activeByRequest.get(entry._requestId) == entry) && (_activeByProfile.get(entry._request.profileId()) == entry);
	}

	private void markSubmissionAcceptedLocked(RequestEntry entry)
	{
		if (!entry._submissionCounted)
		{
			entry._submissionCounted = true;
			_metrics.recordNavigationSubmissionAccepted();
		}
	}

	private long nextRequestIdLocked()
	{
		if (_requestSequence == Long.MAX_VALUE)
		{
			return 0;
		}
		return ++_requestSequence;
	}

	private double routeDistanceBudget(PhantomNavigationRequest request)
	{
		return Math.min(request.maximumRouteDistance(), _policy.maximumRouteDistance());
	}

	private static boolean deadlineExpired(PhantomNavigationRequest request, long logicalNow)
	{
		return logicalNow >= request.deadlineLogicalNanos();
	}

	private static long saturatingAdd(long left, long right)
	{
		return left > (Long.MAX_VALUE - right) ? Long.MAX_VALUE : left + right;
	}

	private static RequestSnapshot snapshotLocked(RequestEntry entry)
	{
		return new RequestSnapshot(entry._request.profileId(), entry._requestId, entry._state, entry._capability == null ? PhantomNavigationCapability.UNKNOWN : entry._capability.mode(), entry._terminalResult == null ? null : entry._terminalResult.status());
	}

	private static RequestSnapshot snapshot(PhantomNavigationResult result)
	{
		return new RequestSnapshot(result.profileId(), result.requestId(), RequestState.TERMINAL, result.capability() == null ? PhantomNavigationCapability.UNKNOWN : result.capability().mode(), result.status());
	}

	public record Submission(SubmissionStatus status, long requestId, PhantomNavigationCapability initialCapability, PhantomNavigationResult immediateResult)
	{
	}

	public record CancelResult(CancelStatus status, RequestSnapshot snapshot)
	{
	}

	public record RequestSnapshot(long profileId, long requestId, RequestState state, PhantomNavigationCapability capability, Status resultStatus)
	{
	}

	public record ServiceSnapshot(ServiceState state, int activeRequests, int queuedRequests, int queueCapacity, int peakQueuedRequests, int currentWorkers, int maximumWorkers, int peakWorkers, int cacheEntries, int cacheCapacity, int peakCacheEntries, int completedResults, int cooldownProfiles, int trackedProgressAttempts)
	{
		public static ServiceSnapshot inactive()
		{
			return new ServiceSnapshot(ServiceState.STOPPED, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		}
	}

	private boolean canMove(RequestEntry entry, PhantomNavigationPoint from, PhantomNavigationPoint to)
	{
		return permitsSegment(entry, from, to) && (entry._geoProbe && !entry._soloWalk && _backend instanceof L2jNavigationBackend backend ? backend.canWalkLearned(from, to)
			: entry._walkCorridor ? _backend.canWalkDirect(from, to) : _backend.canMoveDirect(from, to));
	}

	private static boolean permitsSegment(RequestEntry entry, PhantomNavigationPoint from, PhantomNavigationPoint to)
	{
		final var edge = new PhantomWalkCorridorPlanner.Edge(from, to);
		return entry._request.permitsWalkSegment(from, to) && !entry._blockedEdges.contains(edge)
			&& (entry._travelOptions == null || !entry._travelOptions.blockedEdges().contains(edge));
	}

	private static String requestKind(RequestEntry entry) { return entry._swim != null ? "FARM_SWIM" : entry._travelOptions != null ? "TRAVEL" : entry._walkEpisode ? "EPISODE" : entry._walkCorridor ? "CORRIDOR" : "PATH"; }
	private record SwimSearch(PhantomFarmSwimRoute.Geometry geometry, double speed, long availableMillis) { }
	private record ItineraryWalk(List<PhantomNavigationPoint> points, boolean provenOnly)
	{
		private ItineraryWalk(List<PhantomNavigationPoint> points) { this(points, false); }
	}
	private static final class RequestEntry
	{
		private PhantomNavigationResult.BudgetProof _proof = PhantomNavigationResult.BudgetProof.unknown();
		private final long _requestId;
		private final PhantomNavigationRequest _request;
		private final boolean _walkCorridor;
		private final boolean _walkEpisode;
		private PhantomNavigationPoint _episodeDestination;
		private final java.util.Set<PhantomNavigationPoint> _episodeVisited;
		private final java.util.Set<PhantomWalkCorridorPlanner.Edge> _blockedEdges;
		private final boolean _soloWalk;
		private final boolean _geoProbe;
		private final PhantomTravelStrategy.Options _travelOptions;
		private final SwimSearch _swim;
		private final ItineraryWalk _itinerary;
		private PhantomTravelStrategy.Candidate _selectedPlan;
		private PhantomFarmSwimRoute.Plan _swimPlan;
		private final PhantomNavigationCancellationToken _cancellation = new PhantomNavigationCancellationToken();
		private final long _initialCancellationGeneration = _cancellation.generation();
		private RequestState _state = RequestState.DIRECT_CHECK;
		private CapabilitySnapshot _capability;
		private PhantomNavigationResult _terminalResult;
		private boolean _submissionCounted;

		private RequestEntry(long requestId, PhantomNavigationRequest request, boolean walkCorridor, boolean walkEpisode, PhantomTravelStrategy.Options travelOptions,
			java.util.Set<PhantomNavigationPoint> visited, java.util.Set<PhantomWalkCorridorPlanner.Edge> blocked, boolean soloWalk, boolean geoProbe, SwimSearch swim, ItineraryWalk itinerary)
		{
			_requestId = requestId;
			_request = request;
			_walkCorridor = walkCorridor;
			_walkEpisode = walkEpisode;
			_episodeVisited = visited;
			_blockedEdges = blocked;
			_soloWalk = soloWalk;
			_geoProbe = geoProbe;
			_travelOptions = travelOptions;
			_swim = swim;
			_itinerary = itinerary;
		}
	}

	private record CacheKey(PhantomNavigationPoint origin, PhantomNavigationPoint destination, CapabilitySnapshot capability)
	{
	}

	private static final class CacheEntry
	{
		private final PhantomNavigationRoute _route;
		private final long _createdLogicalNanos;

		private CacheEntry(PhantomNavigationRoute route, long createdLogicalNanos)
		{
			_route = route;
			_createdLogicalNanos = createdLogicalNanos;
		}
	}

	private static final class WorkerClaim
	{
		private boolean _owned = true;
		private boolean _accepted;
	}

	private record ValidatedPath(Status _status, PhantomNavigationRoute _route, PhantomNavigationResult.BudgetProof _proof)
	{
		private ValidatedPath(Status status, PhantomNavigationRoute route) { this(status, route, PhantomNavigationResult.BudgetProof.unknown()); }
	}
}
