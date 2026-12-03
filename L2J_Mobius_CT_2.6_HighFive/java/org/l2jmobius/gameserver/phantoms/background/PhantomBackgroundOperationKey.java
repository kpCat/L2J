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
package org.l2jmobius.gameserver.phantoms.background;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Hashes;

public record PhantomBackgroundOperationKey(long profileId, int characterObjectId, long goalId, long goalRevision, long activityGeneration, long tickSequence, ActionKind actionKind, int targetNpcId, String anchorId, int modelVersion, Hashes hashes, AcquisitionIdentity acquisition, HistoricalIdentity historical, String travelLegId)
{
	public PhantomBackgroundOperationKey(long profileId, int characterObjectId, long goalId, long goalRevision, long activityGeneration, long tickSequence, ActionKind actionKind, int targetNpcId, String anchorId, int modelVersion, Hashes hashes, AcquisitionIdentity acquisition, HistoricalIdentity historical)
	{
		this(profileId, characterObjectId, goalId, goalRevision, activityGeneration, tickSequence, actionKind, targetNpcId, anchorId, modelVersion, hashes, acquisition, historical, "");
	}

	public PhantomBackgroundOperationKey(long profileId, int characterObjectId, long goalId, long goalRevision, long activityGeneration, long tickSequence, ActionKind actionKind, int targetNpcId, String anchorId, int modelVersion, Hashes hashes)
	{
		this(profileId, characterObjectId, goalId, goalRevision, activityGeneration, tickSequence, actionKind, targetNpcId, anchorId, modelVersion, hashes, null, null, "");
	}

	public PhantomBackgroundOperationKey(long profileId, int characterObjectId, long goalId, long goalRevision, long activityGeneration, long tickSequence, ActionKind actionKind, int targetNpcId, String anchorId, int modelVersion, Hashes hashes, AcquisitionIdentity acquisition)
	{
		this(profileId, characterObjectId, goalId, goalRevision, activityGeneration, tickSequence, actionKind, targetNpcId, anchorId, modelVersion, hashes, acquisition, null, "");
	}

	public PhantomBackgroundOperationKey
	{
		if ((profileId <= 0) || (characterObjectId <= 0) || (goalId <= 0) || (goalRevision < 0) || (activityGeneration < 0) || (tickSequence < 0) || (targetNpcId < 0) || (modelVersion < 1))
		{
			throw new IllegalArgumentException("Invalid background operation identity.");
		}
		Objects.requireNonNull(actionKind, "actionKind");
		Objects.requireNonNull(anchorId, "anchorId");
		Objects.requireNonNull(hashes, "hashes");
		travelLegId = Objects.requireNonNull(travelLegId, "travelLegId");
		if ((actionKind == ActionKind.HISTORICAL_OFFSCREEN_TRAVEL || actionKind == ActionKind.HISTORICAL_OFFSCREEN_CANCEL) && (activityGeneration != 0 || tickSequence != PhantomOffscreenOutdoorTravel.RECEIPT_TICK))
		{
			throw new IllegalArgumentException("Offscreen travel requires its typed historical receipt tag.");
		}
		if (!travelLegId.isEmpty() && (((actionKind != ActionKind.TRAVEL) && (actionKind != ActionKind.HISTORICAL_TRAVEL)) || !travelLegId.matches("leg[.][0-9a-f]{24}")))
		{
			throw new IllegalArgumentException("Invalid NORMAL GK travel leg identity.");
		}
		final boolean acquisitionAction = (actionKind == ActionKind.ACQUISITION_DEATH_DROP) || (actionKind == ActionKind.ACQUISITION_SPOIL_SWEEP) || (actionKind == ActionKind.ACQUISITION_MANOR_CROP) || (actionKind == ActionKind.ACQUISITION_QUEST_COLLECTION) || (actionKind == ActionKind.ACQUISITION_TRAVEL);
		final boolean historicalAction = (actionKind == ActionKind.HISTORICAL_FARM) || (actionKind == ActionKind.HISTORICAL_TRAVEL) || (actionKind == ActionKind.HISTORICAL_DEAD_IDLE) || (actionKind == ActionKind.HISTORICAL_IDLE) || (actionKind == ActionKind.HISTORICAL_OFFSCREEN_TRAVEL) || (actionKind == ActionKind.HISTORICAL_OFFSCREEN_CANCEL) || (actionKind == ActionKind.HISTORICAL_REST);
		if (((acquisition != null) != acquisitionAction) || ((historical != null) != historicalAction) || ((acquisition != null) && (historical != null)))
		{
			throw new IllegalArgumentException("Background operation identity does not match its action family.");
		}
	}

	public String digest()
	{
		try
		{
			final MessageDigest digest = MessageDigest.getInstance("SHA-256");
			final String canonical;
			if (historical != null)
			{
				canonical = "HISTORICAL_BACKGROUND_V1|" + profileId + "|" + characterObjectId + "|" + goalId + "|" + goalRevision + "|" + actionKind + "|" + targetNpcId + "|" + anchorId + "|" + modelVersion + "|" + historical.requestId() + "|" + historical.catchupGeneration() + "|" + historical.intervalOrdinal() + "|" + historical.fromEpochMinute() + "|" + historical.nextEpochMinute() + "|" + historical.planIdentity() + "|" + hashes.knowledge() + "|" + hashes.topology() + "|" + hashes.progression() + "|" + hashes.commerce() + (travelLegId.isEmpty() ? "" : "|" + travelLegId);
			}
			else if (acquisition != null)
			{
				canonical = "ACQUISITION_BACKGROUND_V3|" + profileId + "|" + characterObjectId + "|" + goalId + "|" + goalRevision + "|" + activityGeneration + "|" + tickSequence + "|" + actionKind + "|" + targetNpcId + "|" + anchorId + "|" + modelVersion + "|" + acquisition.sourceId() + "|" + acquisition.expectedAcquisitionRowVersion() + "|" + acquisition.targetItemId() + "|" + acquisition.catalogHash() + "|" + acquisition.backgroundHash() + "|" + acquisition.methodBindingHash() + "|" + acquisition.expectedResourceCount() + "|" + hashes.knowledge() + "|" + hashes.topology() + "|" + hashes.progression() + "|" + hashes.commerce();
			}
			else
			{
				canonical = profileId + "|" + characterObjectId + "|" + goalId + "|" + goalRevision + "|" + activityGeneration + "|" + tickSequence + "|" + actionKind + "|" + targetNpcId + "|" + anchorId + "|" + modelVersion + "|" + hashes.knowledge() + "|" + hashes.topology() + "|" + hashes.progression() + "|" + hashes.commerce() + (travelLegId.isEmpty() ? "" : "|" + travelLegId);
			}
			return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException exception)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	public record AcquisitionIdentity(String sourceId, long expectedAcquisitionRowVersion, int targetItemId, String catalogHash, String backgroundHash, String methodBindingHash, long expectedResourceCount)
	{
		public AcquisitionIdentity(String sourceId, long expectedAcquisitionRowVersion, int targetItemId, String catalogHash, String backgroundHash)
		{
			this(sourceId, expectedAcquisitionRowVersion, targetItemId, catalogHash, backgroundHash, "0".repeat(64), 0);
		}

		public AcquisitionIdentity
		{
			if ((sourceId == null) || !sourceId.matches("[0-9a-f]{64}") || (expectedAcquisitionRowVersion < 0) || (targetItemId <= 0) || (catalogHash == null) || !catalogHash.matches("[0-9a-f]{64}") || (backgroundHash == null) || !backgroundHash.matches("[0-9a-f]{64}") || (methodBindingHash == null) || !methodBindingHash.matches("[0-9a-f]{64}") || (expectedResourceCount < 0))
			{
				throw new IllegalArgumentException("Invalid acquisition background operation identity.");
			}
		}
	}

	public record HistoricalIdentity(String requestId, long catchupGeneration, long intervalOrdinal, long fromEpochMinute, long nextEpochMinute, String planIdentity)
	{
		public HistoricalIdentity
		{
			if ((requestId == null) || !requestId.matches("[0-9a-f]{64}") || (catchupGeneration < 1) || (intervalOrdinal < 0) || (fromEpochMinute < 0) || (nextEpochMinute != Math.addExact(fromEpochMinute, 1)) || (planIdentity == null) || !planIdentity.matches("[0-9a-f]{64}"))
			{
				throw new IllegalArgumentException("Invalid historical Background operation identity.");
			}
		}
	}

	public enum ActionKind
	{
		TRAVEL,
		FARM,
		RECOVER,
		HISTORICAL_TRAVEL,
		HISTORICAL_FARM,
		HISTORICAL_DEAD_IDLE,
		HISTORICAL_IDLE,
		ACQUISITION_DEATH_DROP,
		ACQUISITION_SPOIL_SWEEP,
		ACQUISITION_MANOR_CROP,
		ACQUISITION_QUEST_COLLECTION,
		ACQUISITION_TRAVEL,
		HISTORICAL_OFFSCREEN_TRAVEL,
		HISTORICAL_OFFSCREEN_CANCEL,
		HISTORICAL_REST
	}
}
