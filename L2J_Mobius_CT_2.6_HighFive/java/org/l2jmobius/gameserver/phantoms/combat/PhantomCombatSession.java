/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashSet;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.CleanupState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionRequest;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3.StockAuditAuthority;

public final class PhantomCombatSession
{
	final PhantomCombatRequest _request;
	final PhantomPvpCombatRequest _pvpRequest;
	final PhantomRaidCombatRequest _raidRequest;
	final PhantomSiegeCombatRequest _siegeRequest;
	final long _generation;
	final long _startedLogicalNanos;
	final PhantomCombatThreatTable _threatTable;
	final Set<Integer> _rememberedLootIds = new HashSet<>();
	PhantomCombatActorLease _actorLease;
	StockAuditAuthority _stockAudit;
	PhantomCombatLoadout _loadout;
	boolean _contentBasicMelee;
	boolean _raidAttackIssued;
	volatile boolean _raidReleaseRequested;
	boolean _retreatOnly;
	volatile ExternalActionRequest _partySupportYield;
	long _retreatStartedNanos;
	PhantomCombatPhase _phase = PhantomCombatPhase.RESERVED;
	PhantomCombatResult _result = PhantomCombatResult.ACTIVE;
	long _lastPulseLogicalNanos;
	long _contentProgressNanos;
	double _contentBestHp = Double.POSITIVE_INFINITY;
	double _contentBestDistance = Double.POSITIVE_INFINITY;
	long _lootStartedLogicalNanos;
	int _nextSkill;
	long _partyAreaRetryAfter;
	int _lootPickupsIssued;
	int _lootAcquiredByActor;
	int _lootAcquiredByParty;
	int _lootLostWithoutAcquisition;
	LootCandidate _lootAttempt;
	PhantomOwnedAction _ownedAction;
	boolean _startInProgress = true;
	boolean _processing;
	CleanupState _cleanupState = CleanupState.NONE;
	int _cleanupAttempts;
	int _cleanupFailures;
	boolean _metricsCounted;

	PhantomCombatSession(PhantomCombatRequest request, long generation, long startedLogicalNanos, int maximumThreatEntries)
	{
		_request = request;
		_pvpRequest = null;
		_raidRequest = null;
		_siegeRequest = null;
		_generation = generation;
		_startedLogicalNanos = startedLogicalNanos;
		_lastPulseLogicalNanos = startedLogicalNanos;
		_threatTable = new PhantomCombatThreatTable(maximumThreatEntries);
		_ownedAction = new PhantomOwnedAction(generation, request.targetObjectId(), null, 0);
	}

	PhantomCombatSession(PhantomPvpCombatRequest request, long generation, long startedLogicalNanos, int maximumThreatEntries)
	{
		_pvpRequest = request;
		_raidRequest = null;
		_siegeRequest = null;
		_request = request.leaseRequest();
		_generation = generation;
		_startedLogicalNanos = startedLogicalNanos;
		_lastPulseLogicalNanos = startedLogicalNanos;
		_threatTable = new PhantomCombatThreatTable(maximumThreatEntries);
		_ownedAction = new PhantomOwnedAction(generation, request.targetObjectId(), null, 0);
	}


	PhantomCombatSession(PhantomRaidCombatRequest request, long generation, long startedLogicalNanos, int maximumThreatEntries)
	{
		_raidRequest = request;
		_pvpRequest = null;
		_siegeRequest = null;
		_request = request.leaseRequest();
		_generation = generation;
		_startedLogicalNanos = startedLogicalNanos;
		_lastPulseLogicalNanos = startedLogicalNanos;
		_threatTable = new PhantomCombatThreatTable(maximumThreatEntries);
		_ownedAction = new PhantomOwnedAction(generation, request.targetObjectId(), null, 0);
	}
	PhantomCombatSession(PhantomSiegeCombatRequest request, long generation, long startedLogicalNanos, int maximumThreatEntries)
	{
		_siegeRequest = request;
		_pvpRequest = null;
		_raidRequest = null;
		_request = request.leaseRequest();
		_generation = generation;
		_startedLogicalNanos = startedLogicalNanos;
		_lastPulseLogicalNanos = startedLogicalNanos;
		_threatTable = new PhantomCombatThreatTable(maximumThreatEntries);
		_ownedAction = new PhantomOwnedAction(generation, request.targetObjectId(), null, 0);
	}

	PhantomCombatSessionSnapshot snapshot()
	{
		return new PhantomCombatSessionSnapshot(_request.profileId(), _generation, _request.targetObjectId(), _request.mode(), _phase, _result, _startedLogicalNanos, _lastPulseLogicalNanos, _loadout == null ? 0 : _loadout.selectedSkills().size(), _threatTable.size(), _rememberedLootIds.size(), _lootPickupsIssued);
	}
}
