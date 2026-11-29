/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.combat;

import java.util.Objects;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.TacticalWalk;

public record PhantomCombatRequest(long profileId, int targetObjectId, PhantomCombatMode mode, boolean useShotsIfAvailable, boolean lootAfterVictory, long timeoutMillis, PhantomCancellationToken planOwnershipToken, LearningScope learningScope, PartyRoles partyRoles, PhantomCancellationToken receiptCancellation, Runnable walkRetreatUnavailable, TacticalWalk retreatWalk)
{
	public enum LearningScope { NONE, SOLO, PARTY, PVP }

	public record PartyRoles(Set<Integer> members, int tanks, int healers, int damage)
	{
		public PartyRoles
		{
			members = Set.copyOf(members);
		}
	}

	public PhantomCombatRequest(long profileId, int targetObjectId, PhantomCombatMode mode, boolean useShotsIfAvailable, boolean lootAfterVictory, long timeoutMillis, PhantomCancellationToken planOwnershipToken)
	{
		this(profileId, targetObjectId, mode, useShotsIfAvailable, lootAfterVictory, timeoutMillis, planOwnershipToken, LearningScope.NONE, null, () -> true);
	}

	public PhantomCombatRequest(long profileId, int targetObjectId, PhantomCombatMode mode, boolean useShotsIfAvailable, boolean lootAfterVictory, long timeoutMillis,
		PhantomCancellationToken planOwnershipToken, LearningScope learningScope, PartyRoles partyRoles, PhantomCancellationToken receiptCancellation)
	{
		this(profileId, targetObjectId, mode, useShotsIfAvailable, lootAfterVictory, timeoutMillis, planOwnershipToken, learningScope, partyRoles, receiptCancellation, null);
	}

	public PhantomCombatRequest(long profileId, int targetObjectId, PhantomCombatMode mode, boolean useShotsIfAvailable, boolean lootAfterVictory,
		long timeoutMillis, PhantomCancellationToken planOwnershipToken, LearningScope learningScope, PartyRoles partyRoles,
		PhantomCancellationToken receiptCancellation, Runnable walkRetreatUnavailable)
	{
		this(profileId, targetObjectId, mode, useShotsIfAvailable, lootAfterVictory, timeoutMillis, planOwnershipToken,
			learningScope, partyRoles, receiptCancellation, walkRetreatUnavailable, null);
	}

	public PhantomCombatRequest
	{
		if ((profileId <= 0) || (targetObjectId <= 0) || (timeoutMillis < 1000) || (timeoutMillis > PhantomCombatPolicy.MAXIMUM_TIMEOUT_MILLIS))
		{
			throw new IllegalArgumentException("Invalid combat request.");
		}
		Objects.requireNonNull(mode, "mode");
		Objects.requireNonNull(planOwnershipToken, "planOwnershipToken");
		Objects.requireNonNull(learningScope, "learningScope");
		Objects.requireNonNull(receiptCancellation, "receiptCancellation");
		if (retreatWalk != null && (!retreatWalk.retreat() || retreatWalk.pvp() || retreatWalk.targetObjectId() != targetObjectId
			|| useShotsIfAvailable || lootAfterVictory || learningScope != LearningScope.NONE))
		{
			throw new IllegalArgumentException("Invalid planned Party retreat walk.");
		}
	}

	public boolean sameOperation(PhantomCombatRequest other)
	{
		return (other != null) && (profileId == other.profileId) && (targetObjectId == other.targetObjectId) && (mode == other.mode) && (useShotsIfAvailable == other.useShotsIfAvailable) && (lootAfterVictory == other.lootAfterVictory) && (timeoutMillis == other.timeoutMillis) && (planOwnershipToken == other.planOwnershipToken) && (learningScope == other.learningScope) && Objects.equals(partyRoles, other.partyRoles) && Objects.equals(retreatWalk, other.retreatWalk);
	}
}
