/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.activity;

import java.util.Objects;
import java.util.function.LongPredicate;
import java.util.function.LongUnaryOperator;
import java.util.function.LongFunction;

import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService;
import org.l2jmobius.gameserver.phantoms.population.PhantomPresenceRegistry;
import org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder;
import org.l2jmobius.gameserver.phantoms.topology.PhantomHumanLocalityControl;

/** Gates scheduler materialization on the existing durable background cursor. */
public final class PhantomReconcileFirstActivityPort implements PhantomActivityMaterializationPort
{
	private final PhantomActivityMaterializationPort _delegate;
	private volatile LongPredicate _reconcile;
	private volatile LongFunction<TransitionOutcome> _readiness;
	private volatile LongPredicate _retainNativeVisible;
	private volatile LongPredicate _reclaimSoft;
	private volatile LongPredicate _currentRequestDemand;
	private volatile LongFunction<SoftReclaimSelection> _softCandidate;
	private volatile LongPredicate _populationRequestAdmission = _ -> true;
	private volatile LongPredicate _historicalReclaimDemand = _ -> false;
	private volatile LongPredicate _farmAssessment = _ -> false;
	private final java.util.concurrent.ConcurrentHashMap<Long, Long> _farmCapacityWaits = new java.util.concurrent.ConcurrentHashMap<>();
	private volatile LongFunction<PhantomPhysicalDemand> _physicalDemand = _ -> null;
	private volatile LongPredicate _scoutAdmission = _ -> false;
	public void installPhysicalDemand(LongFunction<PhantomPhysicalDemand> demand) { _physicalDemand = Objects.requireNonNull(demand); }
	public void installScoutAdmission(LongPredicate eligible) { _scoutAdmission = Objects.requireNonNull(eligible); }
	private boolean coordinatedDemand(long profileId, boolean online, boolean admitted)
	{
		final var demand = _physicalDemand.apply(profileId);
		return demand != null && demand.ordinaryAdmission(online, admitted, System.currentTimeMillis());
	}

	private PhantomPhysicalDemand scoutDemand(long profileId, boolean online)
	{
		final var demand = _physicalDemand.apply(profileId);
		return demand != null && demand.sourceEpoch() > 0 && demand.scoutAdmission(profileId, online, System.currentTimeMillis()) ? demand : null;
	}

	public PhantomReconcileFirstActivityPort(PhantomActivityMaterializationPort delegate)
	{
		_delegate = Objects.requireNonNull(delegate, "Materialization delegate must not be null.");
	}

	public synchronized void install(LongPredicate reconcile)
	{
		if ((_reconcile != null) || (_readiness != null))
		{
			throw new IllegalStateException("Materialization reconciliation can only be installed once.");
		}
		_reconcile = Objects.requireNonNull(reconcile, "Materialization reconciliation must not be null.");
	}

	public synchronized void installReadiness(LongFunction<TransitionOutcome> readiness)
	{
		if ((_reconcile != null) || (_readiness != null))
		{
			throw new IllegalStateException("Materialization reconciliation can only be installed once.");
		}
		_readiness = Objects.requireNonNull(readiness);
	}

	public void installPopulationReadiness(PhantomPresenceRegistry presence, PhantomHumanLocalityControl locality, PhantomPopulationEcologyService ecology)
	{
		installPopulationReadiness(presence, locality, ecology, _ -> false);
	}

	public void installPopulationReadiness(PhantomPresenceRegistry presence, PhantomHumanLocalityControl locality, PhantomPopulationEcologyService ecology, LongPredicate acceptedJourney)
	{
		installPopulationReadiness(presence, locality, ecology, acceptedJourney, _ -> true);
	}

	public void installPopulationReadiness(PhantomPresenceRegistry presence, PhantomHumanLocalityControl locality, PhantomPopulationEcologyService ecology, LongPredicate acceptedJourney, LongPredicate admitted)
	{
		installPopulationReadiness(presence, locality, ecology, acceptedJourney, admitted, _ -> false);
	}

	public void installPopulationReadiness(PhantomPresenceRegistry presence, PhantomHumanLocalityControl locality, PhantomPopulationEcologyService ecology, LongPredicate acceptedJourney, LongPredicate admitted, LongPredicate backgroundNativeRequest)
	{
		installPopulationReadiness(presence, locality, ecology, acceptedJourney, admitted, backgroundNativeRequest, _ -> false);
	}

	public void installPopulationReadiness(PhantomPresenceRegistry presence, PhantomHumanLocalityControl locality, PhantomPopulationEcologyService ecology,
		LongPredicate acceptedJourney, LongPredicate admitted, LongPredicate backgroundNativeRequest, LongPredicate farmAssessment)
	{
		Objects.requireNonNull(acceptedJourney);
		Objects.requireNonNull(admitted);
		Objects.requireNonNull(backgroundNativeRequest);
		_farmAssessment = Objects.requireNonNull(farmAssessment);
		installReadiness(profileId ->
		{
			final var recorder = PhantomRuntimeFlightRecorder.getInstance();
			final boolean online = presence.isOnline(profileId);
			final boolean continuation = acceptedJourney.test(profileId);
			final boolean maintenance = online && farmAssessment.test(profileId);
			// An accepted finite owner finishes through the same gate after a cold load as while live.
			// Calendar/locality still control new demand; the delegate still owns all capacity checks.
			final boolean ordinaryLocal = continuation || maintenance || online && locality.isLocal(profileId);
			final boolean background = online && backgroundNativeRequest.test(profileId);
			final boolean coordinated = coordinatedDemand(profileId, online, admitted.test(profileId));
			final var scout = scoutDemand(profileId, online);
			final boolean local = ordinaryLocal || background || coordinated || scout != null;
			if (!local)
			{
				recorder.record(profileId, online ? "READY_NOT_LOCAL" : "READY_PRESENCE_OFFLINE", online ? "ONLINE" : "OFFLINE", "DEFERRED", "presence.no_current_local_demand", 0, 0, 0);
				if (ecology != null) { ecology.withdrawMaterializationDue(profileId); }
				return TransitionOutcome.deferred("presence.no_current_local_demand");
			}
			MaterializationRequest request = MaterializationRequest.normal();
			if (ecology != null)
			{
				final var due = ecology.requestMaterializationDue(profileId, maintenance);
				recorder.record(profileId, "READY_ECOLOGY_DUE", "LOCAL", due.complete() ? "COMPLETE" : "INCOMPLETE", due.reason(), 0, 0, 0);
				if (!due.complete()) { recorder.record(profileId, "READY_ECOLOGY_DEFER", "LOCAL", "DEFERRED", due.reason(), 0, 0, 0); }
				if (!due.complete()) { return TransitionOutcome.deferred(due.reason()); }
				request = due.request();
			}
			// A Background request carries only its exact historical prerequisite, never NORMAL admission.
			if (!ordinaryLocal && !coordinated && scout == null && request.kind() != MaterializationRequest.Kind.NATIVE_CONTEXT_HANDOFF)
			{
				return TransitionOutcome.deferred("presence.background_native_handoff_required");
			}
			// An exact bounded historical handoff supplies the prerequisite for ordinary admission.
			// NORMAL work still requires final population admission; lifecycle validates the original claim.
			if (!continuation && !maintenance && !admitted.test(profileId) && scout == null && request.kind() != MaterializationRequest.Kind.NATIVE_CONTEXT_HANDOFF)
			{
				return TransitionOutcome.deferred("population.not_admitted");
			}
			final boolean nativeHandoff = request.kind() == MaterializationRequest.Kind.NATIVE_CONTEXT_HANDOFF;
			final boolean currentOnline = presence.isOnline(profileId);
			if (scout != null)
			{
				final var currentScout = scoutDemand(profileId, currentOnline);
				if (currentScout == null || currentScout.sourceEpoch() != scout.sourceEpoch()) { return TransitionOutcome.deferred("population.scout_reservation_changed"); }
				// Native-context work belongs to its historical owner, which needs the ordinary execution lane.
				if (nativeHandoff) { return TransitionOutcome.deferred("population.scout_yield_native_context"); }
				return _scoutAdmission.test(profileId) ? TransitionOutcome.success(MaterializationRequest.physicalScout(scout.sourceEpoch()))
					: TransitionOutcome.deferred("population.scout_preparation_pending");
			}
			final boolean currentAdmitted = admitted.test(profileId);
			final boolean currentLocal = continuation || maintenance && currentOnline && farmAssessment.test(profileId)
				|| (nativeHandoff || currentAdmitted) && (locality.isCurrentLocal(profileId) || coordinatedDemand(profileId, currentOnline, currentAdmitted))
				|| nativeHandoff && currentOnline && backgroundNativeRequest.test(profileId);
			recorder.record(profileId, currentLocal ? "READY_PASS" : "READY_CURRENT_LOCAL_FALSE", "LOCAL", currentLocal ? "SUCCESS" : "DEFERRED", currentLocal ? "" : "presence.committed_position_not_local", 0, 0, 0);
			return currentLocal ? TransitionOutcome.success(request) : TransitionOutcome.deferred("presence.committed_position_not_local");
		});
		_populationRequestAdmission = profileId -> acceptedJourney.test(profileId) || admitted.test(profileId);
	}

	public synchronized void installRetention(LongPredicate retainNativeVisible)
	{
		if (_retainNativeVisible != null)
		{
			throw new IllegalStateException("Native visibility retention can only be installed once.");
		}
		_retainNativeVisible = Objects.requireNonNull(retainNativeVisible, "Native visibility retention must not be null.");
	}

	public synchronized void installSoftReclamation(LongUnaryOperator candidate, LongPredicate reclaimable)
	{
		Objects.requireNonNull(candidate);
		installSoftReclamationEpochs(profileId -> new SoftReclaimSelection(candidate.applyAsLong(profileId), 0), reclaimable);
	}

	public synchronized void installSoftReclamationEpochs(LongFunction<SoftReclaimSelection> candidate, LongPredicate reclaimable)
	{
		installSoftReclamationEpochs(candidate, reclaimable, _ -> true);
	}

	public synchronized void installSoftReclamationEpochs(LongFunction<SoftReclaimSelection> candidate, LongPredicate reclaimable, LongPredicate currentRequestDemand)
	{
		installSoftReclamationEpochs(candidate, reclaimable, currentRequestDemand, _ -> false);
	}

	public synchronized void installSoftReclamationEpochs(LongFunction<SoftReclaimSelection> candidate, LongPredicate reclaimable, LongPredicate currentRequestDemand, LongPredicate historicalDemand)
	{
		if (_softCandidate != null)
		{
			throw new IllegalStateException("Soft reclamation can only be installed once.");
		}
		_reclaimSoft = Objects.requireNonNull(reclaimable);
		_currentRequestDemand = Objects.requireNonNull(currentRequestDemand);
		_historicalReclaimDemand = Objects.requireNonNull(historicalDemand);
		_softCandidate = Objects.requireNonNull(candidate);
	}

	@Override
	public TransitionOutcome materialize(long profileId)
	{
		final var readiness = _readiness;
		if (readiness != null)
		{
			final var gate = readiness.apply(profileId);
			if (gate.outcome() != Outcome.SUCCESS) { _farmCapacityWaits.remove(profileId); return gate; }
			final var outcome = _delegate.materialize(profileId, gate.request());
			if (gate.request().kind() == MaterializationRequest.Kind.NORMAL && outcome.reason().equals("materialization.wait_capacity") && _farmAssessment.test(profileId))
			{
				final long now = System.nanoTime();
				_farmCapacityWaits.values().removeIf(deadline -> now - deadline >= 0);
				if (_farmCapacityWaits.size() < 8 || _farmCapacityWaits.containsKey(profileId))
				{
					_farmCapacityWaits.put(profileId, now + java.util.concurrent.TimeUnit.SECONDS.toNanos(4));
				}
			}
			else { _farmCapacityWaits.remove(profileId); }
			return outcome;
		}
		final LongPredicate reconcile = _reconcile;
		return ((reconcile != null) && reconcile.test(profileId)) ? _delegate.materialize(profileId) : TransitionOutcome.deferred();
	}

	@Override
	public TransitionOutcome dematerialize(long profileId)
	{
		final LongPredicate retainNativeVisible = _retainNativeVisible;
		return ((retainNativeVisible != null) && retainNativeVisible.test(profileId)) ? TransitionOutcome.deferred() : _delegate.dematerialize(profileId);
	}

	@Override
	public long softReclaimCandidate(long requestingProfileId)
	{
		return softReclaimSelection(requestingProfileId).profileId();
	}

	@Override
	public SoftReclaimSelection softReclaimSelection(long requestingProfileId)
	{
		if (!_historicalReclaimDemand.test(requestingProfileId) && !_populationRequestAdmission.test(requestingProfileId)
			&& !farmCapacityWait(requestingProfileId)) { return SoftReclaimSelection.none(); }
		final var candidate = _softCandidate;
		final var selected = candidate == null ? SoftReclaimSelection.none() : candidate.apply(requestingProfileId);
		return selected == null || selected.profileId() <= 0 ? SoftReclaimSelection.none() : new SoftReclaimSelection(selected.profileId(), selected.materializedAtNanos(), requestingProfileId);
	}

	public boolean farmCapacityWait(long profileId)
	{
		final Long deadline = _farmCapacityWaits.get(profileId);
		return deadline != null && System.nanoTime() - deadline < 0 && _farmAssessment.test(profileId);
	}

	@Override
	public TransitionOutcome reclaimSoft(long profileId)
	{
		final LongPredicate reclaimable = _reclaimSoft;
		return ((reclaimable != null) && reclaimable.test(profileId)) ? _delegate.dematerialize(profileId) : TransitionOutcome.deferred();
	}

	@Override
	public TransitionOutcome reclaimSoft(long profileId, long expectedEpoch)
	{
		// Epoch zero is retained only for the pre-existing scalar scheduler test seam.
		if (expectedEpoch == 0) { return reclaimSoft(profileId); }
		final LongPredicate reclaimable = _reclaimSoft;
		return ((reclaimable != null) && reclaimable.test(profileId)) ? _delegate.reclaimSoft(profileId, expectedEpoch) : TransitionOutcome.deferred();
	}

	@Override
	public TransitionOutcome reclaimSoft(long profileId, long expectedEpoch, long requestingProfileId)
	{
		final LongPredicate demand = _currentRequestDemand;
		if (!_historicalReclaimDemand.test(requestingProfileId)
			&& !farmCapacityWait(requestingProfileId)
			&& (demand == null || !_populationRequestAdmission.test(requestingProfileId) || !demand.test(requestingProfileId)))
		{ return TransitionOutcome.deferred("materialization.soft_request_demand_stale"); }
		if (expectedEpoch == 0) { return reclaimSoft(profileId); }
		final LongPredicate reclaimable = _reclaimSoft;
		final var outcome = ((reclaimable != null) && reclaimable.test(profileId)) ? _delegate.reclaimSoft(profileId, expectedEpoch, requestingProfileId) : TransitionOutcome.deferred();
		if (outcome.outcome() == Outcome.SUCCESS) { _farmCapacityWaits.remove(requestingProfileId); }
		return outcome;
	}

	@Override
	public TransitionOutcome retryCleanup(long profileId)
	{
		return _delegate.retryCleanup(profileId);
	}

	@Override
	public boolean isMaterialized(long profileId)
	{
		return _delegate.isMaterialized(profileId);
	}

	@Override
	public boolean hasLifecycleOwnership(long profileId)
	{
		return _delegate.hasLifecycleOwnership(profileId);
	}
}
