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
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongPredicate;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.actor.enums.creature.Race;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.AutoGetSkill;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Identity;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.InventoryFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemLocation;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ItemObject;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Position;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Progress;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Receipt;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.State;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Vitals;
import org.l2jmobius.gameserver.phantoms.background.PhantomOwnedStoreIntent.RawDeadVitals;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionGoalSpec;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.Phase;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.ReceiptKind;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.TerminalResult;
import org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionStateCodec;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateCodec;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyConflictPort;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.Reservation;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.ResourceKind;

/**
 * The only writer for durable background farming state. One MariaDB transaction
 * guards the profile link, exact goal, state, canonical character, subclass,
 * auto-get skills and item objects in stable order.
 */
public final class PhantomBackgroundTransaction
{
	private static final int QUERY_TIMEOUT_SECONDS = 5;
	public static final String FARM_SETTLEMENT_COMPONENT = "background.farm.settlement";
	private static final String LOCK_PROFILE = "SELECT character_object_id FROM phantom_profiles WHERE profile_id = ? FOR UPDATE";
	private static final String LOCK_COMPONENT = "SELECT component_schema_version, row_version, payload FROM phantom_profile_components WHERE profile_id = ? AND component_type = ? FOR UPDATE";
	private static final String INSERT_COMPONENT = "INSERT INTO phantom_profile_components (profile_id, component_type, component_schema_version, payload) VALUES (?, ?, ?, ?)";
	private static final String UPDATE_COMPONENT = "UPDATE phantom_profile_components SET component_schema_version = ?, payload = ?, row_version = row_version + 1 WHERE profile_id = ? AND component_type = ? AND row_version = ?";
	private static final String LOCK_CHARACTER = "SELECT level, exp, expBeforeDeath, sp, curHp, maxHp, curMp, maxMp, curCp, maxCp, x, y, z, heading, classid, race, vitality_points FROM characters WHERE charId = ? FOR UPDATE";
	private static final String LOCK_SUBCLASS = "SELECT level, exp, sp, class_id FROM character_subclasses WHERE charId = ? AND class_index = ? FOR UPDATE";
	private static final String UPDATE_MAIN = "UPDATE characters SET level = ?, exp = ?, expBeforeDeath = ?, sp = ?, curHp = ?, curMp = ?, curCp = ?, x = ?, y = ?, z = ?, heading = ? WHERE charId = ?";
	private static final String UPDATE_LEGACY_VOLATILE = "UPDATE characters SET curHp = ?, curMp = ?, curCp = ?, x = ?, y = ?, z = ?, heading = ? WHERE charId = ?";
	private static final String UPDATE_SUBCLASS = "UPDATE character_subclasses SET level = ?, exp = ?, sp = ? WHERE charId = ? AND class_index = ?";
	private static final String LOCK_SKILLS = "SELECT skill_id, skill_level FROM character_skills WHERE charId = ? AND class_index = ? ORDER BY skill_id FOR UPDATE";
	private static final String LOCK_SKILL_EXACT = "SELECT skill_level FROM character_skills WHERE charId = ? AND class_index = ? AND skill_id = ? FOR UPDATE";
	private static final String INSERT_SKILL = "INSERT INTO character_skills (charId, skill_id, skill_level, class_index) VALUES (?, ?, ?, ?)";
	private static final String UPDATE_SKILL = "UPDATE character_skills SET skill_level = ? WHERE charId = ? AND skill_id = ? AND class_index = ? AND skill_level = ?";
	private static final String DELETE_SKILL = "DELETE FROM character_skills WHERE charId = ? AND skill_id = ? AND class_index = ? AND skill_level = ?";
	private static final String LOCK_ITEMS = "SELECT object_id, item_id, count, loc FROM items WHERE owner_id = ? AND loc IN ('INVENTORY', 'PAPERDOLL') ORDER BY object_id FOR UPDATE";
	private static final String UPDATE_ITEM = "UPDATE items SET count = ? WHERE object_id = ? AND owner_id = ? AND item_id = ? AND loc = ? AND count = ?";
	private static final String DELETE_ITEM = "DELETE FROM items WHERE object_id = ? AND owner_id = ? AND item_id = ? AND loc = ? AND count = ?";
	private static final String INSERT_ITEM = "INSERT INTO items (owner_id, item_id, count, loc, loc_data, enchant_level, object_id, custom_type1, custom_type2, mana_left, time) VALUES (?, ?, ?, 'INVENTORY', 0, 0, ?, 0, 0, ?, -1)";
	private static final String LOCK_QUEST_ROWS = "SELECT var, value FROM character_quests WHERE charId = ? AND name = ? ORDER BY var FOR UPDATE";

	private final ConnectionProvider _connections;
	private final ObjectIdAllocator _ids;
	private final FaultInjector _faultInjector;
	private final PhantomBackgroundStateCodec _stateCodec;
	private final PhantomGoalStateCodec _goalCodec;
	private final PhantomAcquisitionStateCodec _acquisitionCodec;
	private final PhantomBackgroundCatchupStateCodec _catchupCodec = new PhantomBackgroundCatchupStateCodec();
	private final AtomicReference<ItemConflictWitness> _firstItemConflict = new AtomicReference<>();
	private final java.util.concurrent.atomic.AtomicBoolean _ownedStoreBackendFailureReported = new java.util.concurrent.atomic.AtomicBoolean();
	// Optional diagnostic publication from the existing JDBC owner; no exporter retains a connection or Player.
	private static volatile Consumer<Map<String, String>> _commitWitnessObserver;
	private static volatile LongPredicate _commitWitnessProfiles;
	private static final ThreadLocal<CommitWitnessScope> ACTIVE_COMMIT_WITNESS = new ThreadLocal<>();
	private static final AtomicLong COMMIT_WITNESS_SEQUENCE = new AtomicLong();

	private static final class CommitWitnessScope implements AutoCloseable
	{
		private final CommitWitnessScope _previous = ACTIVE_COMMIT_WITNESS.get();
		private final Consumer<Map<String, String>> _observer;
		private final String _producer;
		private final List<Map<String, String>> _writes = new ArrayList<>();
		private final Map<String, String> _facts = new LinkedHashMap<>();
		private String _failure = "";
		private CommitWitnessScope(String producer, Consumer<Map<String, String>> observer)
		{
			_producer = producer; _observer = observer; ACTIVE_COMMIT_WITNESS.set(this);
		}
		private static CommitWitnessScope open(String producer)
		{
			final var observer = _commitWitnessObserver;
			return observer == null ? null : new CommitWitnessScope(producer, observer);
		}
		private void publish()
		{
			try
			{
				final long sequence = COMMIT_WITNESS_SEQUENCE.incrementAndGet(); final long committed = System.nanoTime();
				if (!_failure.isEmpty()) { try { _observer.accept(Map.of("producer", _producer, "commitOutcome", "SUCCESS", "captureFailure", _failure, "proofGap", "true", "transactionSequence", Long.toString(sequence))); } catch (Throwable ignored) { } }
				for (int index = 0; index < _writes.size(); index++)
				{
					final Map<String, String> record = new LinkedHashMap<>(_writes.get(index)); record.putAll(_facts);
					record.put("producer", _producer); record.put("commitOutcome", "SUCCESS"); record.put("commitNanos", Long.toString(committed));
					record.put("transactionSequence", Long.toString(sequence)); record.put("writeIndex", Integer.toString(index)); record.put("captureFailure", _failure);
					try { _observer.accept(Map.copyOf(record)); } catch (Throwable ignored) { /* Publication cannot undo the successful JDBC commit. */ }
				}
			}
			finally { _writes.clear(); _facts.clear(); }
		}
		@Override public void close() { _writes.clear(); _facts.clear(); if (_previous == null) { ACTIVE_COMMIT_WITNESS.remove(); } else { ACTIVE_COMMIT_WITNESS.set(_previous); } }
	}

	private static void commitWithWitness(Connection connection) throws SQLException
	{
		connection.commit();
		final var witness = ACTIVE_COMMIT_WITNESS.get();
		if (witness != null) { try { witness.publish(); } catch (Throwable ignored) { /* Diagnostic capture must not alter business outcome. */ } }
	}

	private static void witnessWrite(Identity identity, String component, LockedComponent before, byte[] payload)
	{
		final var witness = ACTIVE_COMMIT_WITNESS.get(); if (witness == null) { return; }
		try
		{
			if ((_commitWitnessProfiles != null) && !_commitWitnessProfiles.test(identity.profileId())) { return; }
			final Map<String, String> facts = new LinkedHashMap<>();
			facts.put("profileId", Long.toString(identity.profileId())); facts.put("objectId", Integer.toString(identity.characterObjectId())); facts.put("classIndex", Integer.toString(identity.classIndex()));
			facts.put("componentName", component); facts.put("beforeRowVersion", before == null ? "ABSENT" : Long.toString(before.rowVersion()));
			facts.put("beforePayloadSha256", before == null ? "ABSENT" : payloadDigest(before.payload())); facts.put("afterRowVersion", Long.toString(nextVersion(before)));
			facts.put("afterPayloadSha256", payloadDigest(payload)); facts.put("afterPayloadBase64", Base64.getEncoder().encodeToString(payload));
			facts.put("canonicalChecked", "false"); witness._writes.add(Map.copyOf(facts));
		}
		catch (Throwable failure) { witness._failure = failure.getClass().getName(); }
	}

	private static void witnessIntent(PhantomOwnedStoreIntent intent, boolean afterMatched, boolean contextMatched)
	{
		final var witness = ACTIVE_COMMIT_WITNESS.get(); if (witness == null) { return; }
		try
		{
			if ((_commitWitnessProfiles != null) && !_commitWitnessProfiles.test(intent.after().identity().profileId())) { return; }
			witness._facts.put("nativeEpoch", Long.toString(intent.materializedAtNanos())); witness._facts.put("receiptSha256", payloadDigest(intent.encode()));
			witness._facts.put("receiptBase64", Base64.getEncoder().encodeToString(intent.encode())); witness._facts.put("nativeAfterMatched", Boolean.toString(afterMatched)); witness._facts.put("nativeContextMatched", Boolean.toString(contextMatched));
		}
		catch (Throwable failure) { witness._failure = failure.getClass().getName(); }
	}

	private void witnessCanonical(PhantomBackgroundState checked, Canonical canonical, List<ItemRow> items, Map<Integer, Integer> skills)
	{
		final var witness = ACTIVE_COMMIT_WITNESS.get(); if (witness == null) { return; }
		try
		{
			if ((_commitWitnessProfiles != null) && !_commitWitnessProfiles.test(checked.identity().profileId())) { return; }
			witness._facts.put("canonicalChecked", "true"); witness._facts.put("canonicalEncoder", "durableMatches/ownedCanonicalFactsMatch/canonicalVitals");
			witness._facts.put("canonicalFacts", canonical.toString()); witness._facts.put("inventoryScope", "FULL"); witness._facts.put("inventoryCount", Integer.toString(items.size()));
			witness._facts.put("inventorySha256", inventoryFacts(items, checked.inventory()).canonicalHash()); witness._facts.put("skillsSha256", ownedSkillsHash(skills));
			witness._facts.put("checkedStateSha256", payloadDigest(_stateCodec.encode(checked)));
			witness._facts.put("canonical.level", Integer.toString(canonical.level())); witness._facts.put("canonical.exp", Long.toString(canonical.experience())); witness._facts.put("canonical.sp", Long.toString(canonical.skillPoints())); witness._facts.put("canonical.expBeforeDeath", Long.toString(canonical.experienceBeforeDeath()));
			witness._facts.put("canonical.hp", Double.toString(canonical.vitals().currentHp())); witness._facts.put("canonical.maxHp", Double.toString(canonical.vitals().maximumHp())); witness._facts.put("canonical.mp", Double.toString(canonical.vitals().currentMp())); witness._facts.put("canonical.maxMp", Double.toString(canonical.vitals().maximumMp())); witness._facts.put("canonical.cp", Double.toString(canonical.vitals().currentCp())); witness._facts.put("canonical.maxCp", Double.toString(canonical.vitals().maximumCp()));
			witness._facts.put("canonical.x", Integer.toString(canonical.position().x())); witness._facts.put("canonical.y", Integer.toString(canonical.position().y())); witness._facts.put("canonical.z", Integer.toString(canonical.position().z())); witness._facts.put("canonical.heading", Integer.toString(canonical.position().heading())); witness._facts.put("canonical.classId", Integer.toString(canonical.classId())); witness._facts.put("canonical.race", Integer.toString(canonical.raceOrdinal())); witness._facts.put("canonical.vitality", Integer.toString(canonical.vitalityPoints()));
		}
		catch (Throwable failure) { witness._failure = failure.getClass().getName(); }
	}

	public PhantomBackgroundTransaction()
	{
		this(DatabaseFactory::getConnection, ObjectIdAllocator.production(), FaultInjector.none(), new PhantomBackgroundStateCodec(), new PhantomGoalStateCodec(), new PhantomAcquisitionStateCodec());
	}

	public PhantomBackgroundTransaction(ConnectionProvider connections, ObjectIdAllocator ids, FaultInjector faultInjector)
	{
		this(connections, ids, faultInjector, new PhantomBackgroundStateCodec(), new PhantomGoalStateCodec(), new PhantomAcquisitionStateCodec());
	}

	PhantomBackgroundTransaction(ConnectionProvider connections, ObjectIdAllocator ids, FaultInjector faultInjector, PhantomBackgroundStateCodec stateCodec, PhantomGoalStateCodec goalCodec)
	{
		this(connections, ids, faultInjector, stateCodec, goalCodec, new PhantomAcquisitionStateCodec());
	}

	PhantomBackgroundTransaction(ConnectionProvider connections, ObjectIdAllocator ids, FaultInjector faultInjector, PhantomBackgroundStateCodec stateCodec, PhantomGoalStateCodec goalCodec, PhantomAcquisitionStateCodec acquisitionCodec)
	{
		_connections = Objects.requireNonNull(connections, "connections");
		_ids = Objects.requireNonNull(ids, "ids");
		_faultInjector = Objects.requireNonNull(faultInjector, "faultInjector");
		_stateCodec = Objects.requireNonNull(stateCodec, "stateCodec");
		_goalCodec = Objects.requireNonNull(goalCodec, "goalCodec");
		_acquisitionCodec = Objects.requireNonNull(acquisitionCodec, "acquisitionCodec");
	}

	/** SELECT-only witness for native persistence when optional first lineage was refused. */
	public void verifyNativeOnlyStore(long profileId, int objectId, org.l2jmobius.gameserver.model.actor.Player.OwnedStoreSnapshot expected, String inventoryHash)
	{
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), objectId);
				final var actual = lockCanonical(connection, new Identity(profileId, objectId, expected.classIndex(), expected.classId(), expected.race()), true);
				final String actualInventory = PhantomBackgroundInventoryHash.compute(lockItems(connection, objectId).stream().map(item -> new PhantomBackgroundInventoryHash.CanonicalItem(item.objectId(), item.itemId(), item.count(), item.location())).toList());
				if (actual.level() != expected.level() || actual.experience() != expected.experience() || actual.skillPoints() != expected.skillPoints() || actual.experienceBeforeDeath() != expected.experienceBeforeDeath() || actual.classId() != expected.classId() || actual.raceOrdinal() != expected.race() || actual.position().x() != expected.x() || actual.position().y() != expected.y() || actual.position().z() != expected.z() || actual.position().heading() != expected.heading() || actual.vitalityPoints() != expected.vitalityPoints() || !actualInventory.equals(inventoryHash))
				{
					throw new IllegalStateException("OWNED_STORE_NATIVE_ONLY_SQL_MISMATCH");
				}
			}
			finally { connection.rollback(); }
		}
		catch (SQLException failure) { throw new IllegalStateException("OWNED_STORE_NATIVE_ONLY_SQL_FAILURE", failure); }
	}

	public EligibilityResult readAcquisitionEligibility(long profileId, int characterObjectId, int classIndex, int activeClassId, List<Integer> requestedSkillIds, String progressionHash, PhantomBackgroundState.Hashes expectedBackgroundHashes)
	{
		final List<Integer> requested = requestedSkillIds == null ? List.of() : requestedSkillIds.stream().distinct().sorted().toList();
		if ((profileId <= 0) || (characterObjectId <= 0) || (classIndex < 0) || (activeClassId < 0) || requested.isEmpty() || (requested.size() > 8) || requested.stream().anyMatch(skillId -> skillId <= 0) || (progressionHash == null) || !progressionHash.matches("[0-9A-Fa-f]{64}") || (expectedBackgroundHashes == null))
		{
			return EligibilityResult.rejected(Status.PROGRESSION_CONFLICT);
		}
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				final LockedComponent component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final PhantomBackgroundState state = decodeState(component);
				final Identity identity = state.identity();
				if ((identity.characterObjectId() != characterObjectId) || (identity.classIndex() != classIndex) || (identity.activeClassId() != activeClassId) || !state.hashes().equals(expectedBackgroundHashes))
				{
					throw new StateConflict(Status.PROGRESSION_CONFLICT);
				}
				lockCanonical(connection, identity);
				final Map<Integer, Integer> levels = new LinkedHashMap<>();
				for (int skillId : requested)
				{
					levels.put(skillId, lockExactSkill(connection, identity, skillId));
				}
				connection.rollback();
				return new EligibilityResult(Status.SUCCESS, new AcquisitionEligibilitySnapshot(profileId, characterObjectId, classIndex, activeClassId, levels, progressionHash, state.hashes()));
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return EligibilityResult.rejected(failure instanceof StateConflict conflict ? conflict._status : Status.BACKEND_FAILURE);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return EligibilityResult.rejected(Status.BACKEND_FAILURE);
		}
	}

	public AcquisitionInventoryResult readAcquisitionInventoryCounts(long profileId, int characterObjectId, int classIndex, int activeClassId, List<Integer> exactItemIds, PhantomBackgroundState.Hashes expectedBackgroundHashes)
	{
		final List<Integer> requested = exactItemIds == null ? List.of() : List.copyOf(exactItemIds);
		if ((profileId <= 0) || (characterObjectId <= 0) || (classIndex < 0) || (activeClassId < 0) || requested.isEmpty() || (requested.size() > 128) || requested.stream().anyMatch(itemId -> itemId == null || itemId <= 0) || !requested.equals(requested.stream().distinct().sorted().toList()) || (expectedBackgroundHashes == null))
		{
			return AcquisitionInventoryResult.rejected(Status.PROGRESSION_CONFLICT);
		}
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				final LockedComponent component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final PhantomBackgroundState state = decodeState(component);
				final Identity identity = state.identity();
				if ((identity.characterObjectId() != characterObjectId) || (identity.classIndex() != classIndex) || (identity.activeClassId() != activeClassId) || !state.hashes().equals(expectedBackgroundHashes))
				{
					throw new StateConflict(Status.PROGRESSION_CONFLICT);
				}
				lockCanonical(connection, identity);
				final Map<Integer, Long> counts = readExactInventoryCounts(connection, characterObjectId, requested);
				connection.rollback();
				return new AcquisitionInventoryResult(Status.SUCCESS, new AcquisitionInventorySnapshot(profileId, characterObjectId, classIndex, activeClassId, counts, state.hashes()));
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return AcquisitionInventoryResult.rejected(failure instanceof StateConflict conflict ? conflict._status : Status.BACKEND_FAILURE);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return AcquisitionInventoryResult.rejected(Status.BACKEND_FAILURE);
		}
	}

	public AcquisitionQuestRowsResult readAcquisitionQuestRows(long profileId, int characterObjectId, int classIndex, int activeClassId, List<String> exactQuestNames, PhantomBackgroundState.Hashes expectedBackgroundHashes)
	{
		final List<String> requested = exactQuestNames == null ? List.of() : List.copyOf(exactQuestNames);
		if ((profileId <= 0) || (characterObjectId <= 0) || (classIndex < 0) || (activeClassId < 0) || requested.isEmpty() || (requested.size() > 4) || requested.stream().anyMatch(name -> (name == null) || name.isBlank() || (name.length() > 96)) || !requested.equals(requested.stream().distinct().sorted().toList()) || (expectedBackgroundHashes == null))
		{
			return AcquisitionQuestRowsResult.rejected(Status.ACQUISITION_CONFLICT);
		}
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				final PhantomBackgroundState state = decodeState(requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE)));
				final Identity identity = state.identity();
				if ((identity.characterObjectId() != characterObjectId) || (identity.classIndex() != classIndex) || (identity.activeClassId() != activeClassId) || !state.hashes().equals(expectedBackgroundHashes))
				{
					throw new StateConflict(Status.ACQUISITION_CONFLICT);
				}
				lockCanonical(connection, identity);
				final Map<String, Map<String, String>> rows = new LinkedHashMap<>();
				for (String questName : requested)
				{
					rows.put(questName, lockQuestRows(connection, characterObjectId, questName));
				}
				connection.rollback();
				return new AcquisitionQuestRowsResult(Status.SUCCESS, new AcquisitionQuestRowsSnapshot(profileId, characterObjectId, classIndex, activeClassId, rows, state.hashes()));
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return AcquisitionQuestRowsResult.rejected(failure instanceof StateConflict conflict ? conflict._status : Status.BACKEND_FAILURE);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return AcquisitionQuestRowsResult.rejected(Status.BACKEND_FAILURE);
		}
	}

	private Map<Integer, Long> readExactInventoryCounts(Connection connection, int characterObjectId, List<Integer> requested) throws SQLException
	{
		final String placeholders = String.join(",", java.util.Collections.nCopies(requested.size(), "?"));
		final String sql = "SELECT item_id, SUM(count) AS item_count FROM items WHERE owner_id = ? AND loc = 'INVENTORY' AND item_id IN (" + placeholders + ") GROUP BY item_id ORDER BY item_id";
		final Map<Integer, Long> counts = new LinkedHashMap<>();
		requested.forEach(itemId -> counts.put(itemId, 0L));
		try (PreparedStatement statement = prepare(connection, sql))
		{
			statement.setInt(1, characterObjectId);
			for (int index = 0; index < requested.size(); index++)
			{
				statement.setInt(index + 2, requested.get(index));
			}
			try (ResultSet result = statement.executeQuery())
			{
				while (result.next())
				{
					final int itemId = result.getInt("item_id");
					if (!counts.containsKey(itemId))
					{
						throw new SQLException("Inventory query returned an unrequested item.");
					}
					counts.put(itemId, result.getLong("item_count"));
				}
			}
		}
		return Map.copyOf(counts);
	}

	public OwnedStorePreparation prepareOwnedStore(PhantomBackgroundState captured, PhantomGoal goal, long epoch, State target)
	{
		return prepareOwnedStore(captured, goal, epoch, target, null);
	}

	public OwnedStorePreparation prepareOwnedStore(PhantomBackgroundState captured, PhantomGoal goal, long epoch, State target, PhantomNativeContext.Capture nativeCapture)
	{ return prepareOwnedStore(captured, goal, epoch, target, nativeCapture, null); }

	/** A sealed cleanup may repeat preparation once after an acknowledged rollback. */
	public OwnedStorePreparation prepareOwnedStore(PhantomBackgroundState captured, PhantomGoal goal, long epoch, State target,
		PhantomNativeContext.Capture nativeCapture, Runnable revalidateCleanupOwner)
	{ return prepareOwnedStore(captured, goal, epoch, target, nativeCapture, null, revalidateCleanupOwner); }

	/** Retained execution-checkpoint authority is valid only for canonical native persistence, never offscreen execution. */
	public OwnedStorePreparation prepareRetainedNativeStore(PhantomBackgroundState captured, PhantomGoalStateStore.RetainedNativeGoal authority, long epoch, State target, PhantomNativeContext.Capture nativeCapture)
	{ return prepareRetainedNativeStore(captured, authority, epoch, target, nativeCapture, null); }

	OwnedStorePreparation prepareRetainedNativeStore(PhantomBackgroundState captured, PhantomGoalStateStore.RetainedNativeGoal authority,
		long epoch, State target, PhantomNativeContext.Capture nativeCapture, Runnable revalidateCleanupOwner)
	{ return prepareOwnedStore(captured, authority.goal(), epoch, target, nativeCapture, authority, revalidateCleanupOwner); }

	private OwnedStorePreparation prepareOwnedStore(PhantomBackgroundState captured, PhantomGoal goal, long epoch, State target,
		PhantomNativeContext.Capture nativeCapture, PhantomGoalStateStore.RetainedNativeGoal retained, Runnable revalidateCleanupOwner)
	{
		final var preparation = attemptOwnedStorePreparation(captured, goal, epoch, target, nativeCapture, retained);
		if (revalidateCleanupOwner == null || !preparation.rolledBackTimeout() || Thread.currentThread().isInterrupted()) { return preparation; }
		revalidateCleanupOwner.run();
		return attemptOwnedStorePreparation(captured, goal, epoch, target, nativeCapture, retained);
	}

	private OwnedStorePreparation attemptOwnedStorePreparation(PhantomBackgroundState captured, PhantomGoal goal, long epoch, State target,
		PhantomNativeContext.Capture nativeCapture, PhantomGoalStateStore.RetainedNativeGoal retained)
	{
		final long profileId = captured.identity().profileId();
		final int objectId = captured.identity().characterObjectId();
		boolean commitAttempted = false;
		PhantomOwnedStoreIntent preparedIntent = null;
		ItemConflictWitness itemWitness = null;
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("prepareOwnedStore"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), objectId);
				final LockedComponent goalComponent = retained == null ? lockAndValidateGoal(connection, profileId, goal, false) : lockRetainedNativeGoal(connection, profileId, retained);
				final LockedComponent component = lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE);
				if (retained != null && (component == null || nativeCapture == null)) { throw new StateConflict(Status.GOAL_STALE); }
				if (lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE) != null) { throw new StateConflict(Status.STATE_CONFLICT); }
				final var previous = component == null ? null : decodeState(component);
				final boolean classChange = previous != null && !previous.identity().equals(captured.identity());
				if ((previous != null) && ((classChange && (!PhantomOwnedStoreIntent.nativeWarriorTransition(previous, captured) || nativeCapture == null)) || ((previous.state() != State.MATERIALIZED) && (previous.state() != State.READY) && (previous.state() != State.DEAD)))) { throw new StateConflict(Status.STATE_CONFLICT); }
				final Identity beforeIdentity = classChange ? previous.identity() : captured.identity();
				final var contextComponent = lockComponent(connection, profileId, PhantomNativeContext.COMPONENT_TYPE);
				final var previousContext = boundContext(connection, contextComponent, component, beforeIdentity);
				if ((previousContext != null) && (previousContext.phase() == PhantomNativeContext.Phase.PENDING)) { throw new StateConflict(Status.STATE_CONFLICT); }
				final boolean initialNativeCorpse = component == null && contextComponent == null && nativeCapture != null && target == State.DEAD && beforeIdentity.classIndex() == 0 && currentNativeCorpse(objectId, epoch) && nativeCorpseFactsMatch(captured);
				final Canonical canonical = lockCanonical(connection, beforeIdentity, initialNativeCorpse);
				if (canonical.rawDeadVitals() != null && !currentNativeCorpse(objectId, epoch)) { throw new StateConflict(Status.STATE_CONFLICT); }
				if ((previousContext != null) && !previousContext.matchesAfter(canonical.vitalityPoints())) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				final List<ItemRow> items = lockItems(connection, objectId);
				if (classChange) { requireNativeProfessionOwner(connection, previous, captured, goal, items); }
				final Map<Integer, Integer> skills = lockSkills(connection, captured.identity());
				if ((canonical.classId() != beforeIdentity.activeClassId()) || (canonical.raceOrdinal() != captured.identity().raceOrdinal()) || (captured.position().instanceId() != 0)) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				// BEFORE is an exact canonical witness, not an assertion that native skills have already caught up with the stored level.
				final var beforeTemplate = previous == null ? captured : previous;
				final var before = new PhantomBackgroundState(canonical.vitals().currentHp() == 0 ? State.DEAD : State.READY, beforeIdentity, new Progress(canonical.level(), canonical.experience(), canonical.skillPoints(), canonical.experienceBeforeDeath()), canonical.vitals(), new Position(0, canonical.position().x(), canonical.position().y(), canonical.position().z(), canonical.position().heading(), beforeTemplate.position().committedAnchorId()), beforeTemplate.combat(), beforeTemplate.loadout(), inventoryFacts(items, beforeTemplate.inventory()), canonicalAutoGetSkills(beforeIdentity, canonical.level()), beforeTemplate.clock(), beforeTemplate.receipt(), beforeTemplate.hashes());
				final var progress = captured.progress();
				final var intendedCanonical = new Canonical(progress.level(), progress.experience(), progress.skillPoints(), progress.experienceBeforeDeath(), canonicalVitals(captured.vitals()), captured.position(), captured.identity().activeClassId(), captured.identity().raceOrdinal(), nativeCapture == null ? canonical.vitalityPoints() : nativeCapture.vitalityPoints());
				final var after = capturedState(captured, intendedCanonical, items, skills, previous, initialNativeCorpse);
				if (!captured.inventory().canonicalHash().isEmpty() && !captured.inventory().equals(after.inventory())) { throw ownedItemConflict(captured, after, previous, goal, epoch, target, items, component, goalComponent, contextComponent); }
				final var intent = new PhantomOwnedStoreIntent(component == null ? 0 : Math.addExact(component.rowVersion(), 1), epoch, target, previous == null ? "ABSENT" : previous.state().name(), component == null ? "ABSENT" : payloadDigest(component.payload()), ownedSkillsHash(skills), before, after, canonical.rawDeadVitals());
				preparedIntent = intent;
				witnessIntent(intent, false, false);
				final byte[] pendingPayload = _stateCodec.encode(after.withState(State.VERIFY_PENDING));
				writeStateOnly(connection, component, after.withState(State.VERIFY_PENDING));
				final var nativeContext = nativeCapture == null
					? PhantomNativeContext.completed(captured.identity(), canonical.vitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN, intent.preparedRowVersion(), pendingPayload)
					: PhantomNativeContext.pending(captured.identity(), canonical.vitalityPoints(), previousContext == null ? PhantomNativeContext.Eligibility.UNKNOWN : previousContext.afterEligibility(), nativeCapture, intent.preparedRowVersion(), pendingPayload, epoch, intent.encode(), previousContext == null ? null : previousContext.afterPolicy(), previousContext == null ? null : previousContext.afterRest());
				writeNativeContext(connection, contextComponent, nativeContext);
				try (var statement = prepare(connection, INSERT_COMPONENT))
				{
					statement.setLong(1, profileId); statement.setString(2, PhantomOwnedStoreIntent.COMPONENT_TYPE); statement.setInt(3, PhantomOwnedStoreIntent.SCHEMA_VERSION); statement.setBytes(4, intent.encode()); requireOne(statement.executeUpdate(), "owned store prepare");
				}
				_faultInjector.inject(FaultPoint.BEFORE_OWNED_PREPARE_COMMIT);
				commitAttempted = true;
				commitWithWitness(connection);
				_faultInjector.inject(FaultPoint.AFTER_OWNED_PREPARE_COMMIT);
				return new OwnedStorePreparation(Status.SUCCESS, intent);
			}
			catch (Throwable failure)
			{
				boolean rolledBackTimeout = false;
				if (!commitAttempted)
				{
					final int suppressedBefore = itemWitnessSuppressedCount(failure);
					final int failuresBeforeRollback = failure.getSuppressed().length;
					rollback(connection, failure);
					itemWitness = rolledBackItemWitness(failure, suppressedBefore);
					rolledBackTimeout = failure instanceof SQLTimeoutException && failure.getSuppressed().length == failuresBeforeRollback;
				}
				reportOwnedStoreBackendFailure(failure, profileId, commitAttempted);
				return new OwnedStorePreparation(commitAttempted ? Status.COMMIT_OUTCOME_UNKNOWN : failureResult(failure).status(), commitAttempted ? preparedIntent : null, rolledBackTimeout);
			}
		}
		catch (SQLException | RuntimeException failure) { itemWitness = null; reportOwnedStoreBackendFailure(failure, profileId, commitAttempted); return new OwnedStorePreparation(commitAttempted ? Status.COMMIT_OUTCOME_UNKNOWN : failureResult(failure).status(), commitAttempted ? preparedIntent : null); }
		catch (Error failure) { itemWitness = null; throw failure; }
		finally { publishFirstItemWitness(itemWitness); }
	}

	private void reportOwnedStoreBackendFailure(Throwable failure, long profileId, boolean commitAttempted)
	{
		final var status = failureResult(failure).status();
		if (status != Status.BACKEND_FAILURE && status != Status.CANONICAL_MISMATCH || !_ownedStoreBackendFailureReported.compareAndSet(false, true)) { return; }
		try
		{
			final var facts = new StringBuilder("Owned STORE prepare failure profile=").append(profileId).append(" commitAttempted=").append(commitAttempted).append(" status=").append(status).append(" type=").append(failure.getClass().getName());
			if (failure instanceof SQLException sql) { facts.append(" sqlState=").append(sql.getSQLState() != null && sql.getSQLState().matches("[0-9A-Z]{5}") ? sql.getSQLState() : "WITHHELD").append(" vendorCode=").append(sql.getErrorCode()); }
			int frames = 0;
			for (var frame : failure.getStackTrace()) { if (frame.getClassName().startsWith("org.l2jmobius.") && frames++ < 5) { facts.append(" frame=").append(frame); } }
			// Arbitrary exception/driver messages can contain credentials; never publish them.
			System.getLogger(PhantomBackgroundTransaction.class.getName()).log(System.Logger.Level.WARNING, facts.toString());
		}
		catch (Throwable ignored) { /* Diagnostics cannot change transaction or rollback outcome. */ }
	}

	private void requireNativeProfessionOwner(Connection connection, PhantomBackgroundState previous, PhantomBackgroundState captured, PhantomGoal root, List<ItemRow> items) throws SQLException
	{
		final var component = lockComponent(connection, captured.identity().profileId(), "career.intent");
		if (component == null || component.schemaVersion() != 1) { throw new StateConflict(Status.STATE_CONFLICT); }
		final var child = _goalCodec.decode(component.payload());
		if (child.target() != null && "career.native".equals(child.target().namespace()))
		{
			final var saved = lockComponent(connection, captured.identity().profileId(), org.l2jmobius.gameserver.phantoms.progression.PhantomCareerChoice.COMPONENT);
			if (saved == null || saved.schemaVersion() != 1) { throw new StateConflict(Status.STATE_CONFLICT); }
			final var choice = org.l2jmobius.gameserver.phantoms.progression.PhantomCareerChoice.decode(saved.payload());
			final int from = previous.identity().activeClassId(), to = captured.identity().activeClassId();
			if (root.status() != PhantomGoalStatus.ACTIVE || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(root.goalType()) || child.status() != PhantomGoalStatus.ACTIVE
				|| !"class.transfer".equals(child.goalType()) || !"career.autonomous".equals(child.purposeKey()) || !"profession".equals(child.target().key())
				|| child.goalId() != root.goalId() || !child.subject().equals(root.subject()) || child.constraints().getOrDefault("owner.revision", -1L) != root.revision()
				|| child.constraints().getOrDefault("owner.object", -1L) != captured.identity().characterObjectId() || child.constraints().getOrDefault("class.index", -1L) != 0
				|| child.constraints().getOrDefault("class.from", -1L) != from || child.constraints().getOrDefault("class.to", -1L) != to
				|| child.constraints().getOrDefault("career.terminal", -1L) != choice.terminalClass() || choice.nextClass(from) != to
				|| !org.l2jmobius.gameserver.phantoms.progression.PhantomCareerChoice.legalEdge(from, to, choice.female(), 0)) { throw new StateConflict(Status.STATE_CONFLICT); }
			return;
		}
		if (root.status() != PhantomGoalStatus.ACTIVE || !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(root.goalType())
			|| child.status() != PhantomGoalStatus.ACTIVE || !"class.transfer".equals(child.goalType()) || !"career.autonomous".equals(child.purposeKey())
			|| child.goalId() != root.goalId() || !child.subject().equals(root.subject()) || child.target() == null
			|| !"supported.content".equals(child.target().namespace()) || !"class.warrior-q401".equals(child.target().key()) || child.payloadText() == null || !child.payloadText().matches("[0-9a-f]{64}")
			|| child.constraints().getOrDefault("owner.revision", -1L) != root.revision() || child.constraints().getOrDefault("owner.object", -1L) != captured.identity().characterObjectId()
			|| child.constraints().getOrDefault("class.from", -1L) != 0 || child.constraints().getOrDefault("class.to", -1L) != 1 || child.constraints().getOrDefault("class.index", -1L) != 0
			|| !"Completed".equals(lockQuestRows(connection, captured.identity().characterObjectId(), "Q00401_PathOfTheWarrior").get("<state>"))
			|| items.stream().anyMatch(item -> item.itemId() == 1145 && item.count() > 0) || items.stream().filter(item -> item.itemId() == 8869).mapToLong(ItemRow::count).sum() < 15)
		{
			throw new StateConflict(Status.STATE_CONFLICT);
		}
	}

	private Canonical lockOwnedCanonical(Connection connection, PhantomOwnedStoreIntent intent) throws SQLException
	{
		try { return lockCanonical(connection, intent.after().identity(), intent.rawBeforeVitals() != null); }
		catch (StateConflict failure)
		{
			if (!PhantomOwnedStoreIntent.nativeWarriorTransition(intent.before(), intent.after())) { throw failure; }
			return lockCanonical(connection, intent.before().identity());
		}
	}

	private static boolean currentNativeCorpse(int objectId, long epoch)
	{
		final var player = org.l2jmobius.gameserver.model.World.getInstance().getPlayer(objectId);
		if (player == null || org.l2jmobius.gameserver.model.World.getInstance().findObject(objectId) != player || !player.hasHeadlessOutboundSession() || !player.isDead() || player.getParty() != null) { return false; }
		final var owner = player.getNativeWorkOwner();
		return owner != null && owner.isCurrent() && owner.sealed() && owner.epoch() == epoch
			&& org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(objectId) == org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM;
	}

	private static boolean nativeCorpseFactsMatch(PhantomBackgroundState captured)
	{
		final var player = org.l2jmobius.gameserver.model.World.getInstance().getPlayer(captured.identity().characterObjectId());
		return player != null && player.getClassIndex() == captured.identity().classIndex() && player.getActiveClass() == captured.identity().activeClassId() && player.getRace().ordinal() == captured.identity().raceOrdinal()
			&& player.getLevel() == captured.progress().level() && player.getExp() == captured.progress().experience() && player.getSp() == captured.progress().skillPoints() && player.getExpBeforeDeath() == captured.progress().experienceBeforeDeath()
			&& player.getCurrentHp() == 0 && captured.vitals().currentHp() == 0;
	}

	private static boolean exactAbsentLease(Lease lease, int objectId)
	{
		if (lease == null || lease.isClosed() || lease.objectId() != objectId || lease.ownerKind() != PhantomIdentityLeaseRegistry.OwnerKind.BACKGROUND) { return false; }
		final var snapshot = PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(objectId);
		return snapshot != null && snapshot.token() == lease.token() && snapshot.ownerKind() == PhantomIdentityLeaseRegistry.OwnerKind.BACKGROUND && snapshot.state() == PhantomIdentityLeaseRegistry.OwnerState.RESERVED
			&& org.l2jmobius.gameserver.model.World.getInstance().getPlayer(objectId) == null && org.l2jmobius.gameserver.model.World.getInstance().findObject(objectId) == null
			&& !org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId);
	}

	public Result finalizeOwnedStore(long profileId, int objectId, long epoch)
	{
		boolean commitAttempted = false;
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("finalizeOwnedStore"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), objectId);
				final var component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final var intent = lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE);
				if (intent == null) { throw new StateConflict(Status.STATE_CONFLICT); }
				final Result result = resolveOwnedStore(connection, component, intent, profileId, objectId, epoch, false);
				_faultInjector.inject(FaultPoint.BEFORE_OWNED_FINALIZE_COMMIT);
				commitAttempted = true; commitWithWitness(connection);
				_faultInjector.inject(FaultPoint.AFTER_OWNED_FINALIZE_COMMIT);
				return result;
			}
			catch (Throwable failure) { if (!commitAttempted) { rollback(connection, failure); } return commitAttempted ? Result.rejected(Status.COMMIT_OUTCOME_UNKNOWN) : failureResult(failure); }
		}
		catch (SQLException | RuntimeException failure) { return commitAttempted ? Result.rejected(Status.COMMIT_OUTCOME_UNKNOWN) : failureResult(failure); }
	}

	private Result resolveOwnedStore(Connection connection, LockedComponent component, LockedComponent receipt, long profileId, int objectId, long epoch, boolean restart) throws SQLException
	{
		return resolveOwnedStore(connection, component, receipt, profileId, objectId, epoch, restart, null);
	}

	private Result resolveOwnedStore(Connection connection, LockedComponent component, LockedComponent receipt, long profileId, int objectId, long epoch, boolean restart, Lease coldLease) throws SQLException
	{
		if (receipt.schemaVersion() != PhantomOwnedStoreIntent.SCHEMA_VERSION) { throw new StateConflict(Status.STATE_CONFLICT); }
		final var intent = PhantomOwnedStoreIntent.decode(receipt.payload());
		final var current = decodeState(component);
		if ((intent.after().identity().profileId() != profileId) || (intent.after().identity().characterObjectId() != objectId) || (!restart && (intent.materializedAtNanos() != epoch)) || (component.rowVersion() != intent.preparedRowVersion()) || !Arrays.equals(component.payload(), _stateCodec.encode(intent.after().withState(State.VERIFY_PENDING)))) { throw new StateConflict(Status.STATE_CONFLICT); }
		final var scalar = lockComponent(connection, profileId, PhantomNativeContext.COMPONENT_TYPE);
		final var context = boundContext(connection, scalar, component, current.identity());
		final boolean attested = (context != null) && (context.phase() == PhantomNativeContext.Phase.PENDING);
		if (PhantomOwnedStoreIntent.nativeWarriorTransition(intent.before(), intent.after()) && !attested) { throw new StateConflict(Status.STATE_CONFLICT); }
		if (attested && !context.matchesReceipt(intent.preparedRowVersion(), intent.materializedAtNanos(), receipt.payload())) { throw new StateConflict(Status.STATE_CONFLICT); }
		if ((context != null) && !attested && (context.phase() != PhantomNativeContext.Phase.UNKNOWN)) { throw new StateConflict(Status.STATE_CONFLICT); }
		final var canonical = lockOwnedCanonical(connection, intent);
		final var items = lockItems(connection, objectId);
		final var skills = lockSkills(connection, current.identity());
		Canonical checkedCanonical = canonical;
		boolean afterMatches = intent.skillsHash().equals(ownedSkillsHash(skills)) && durableMatches(intent.after(), canonical, items, skills) && (!attested || context.matchesAfter(canonical.vitalityPoints()));
		final boolean beforeMatches = intent.skillsHash().equals(ownedSkillsHash(skills)) && ownedCanonicalFactsMatch(intent.before(), canonical, items, intent.rawBeforeVitals()) && (!attested || context.matchesBefore(canonical.vitalityPoints()));
		if (!afterMatches && !beforeMatches)
		{
			final var inconsistent = current.withState(State.INCONSISTENT);
			writeComponent(connection, component, inconsistent);
			return new Result(Status.OWNED_STORE_CANONICAL_NEITHER, inconsistent);
		}
		if (!restart && !afterMatches) { return Result.rejected(Status.POST_COMMIT_VERIFICATION_FAILED); }
		if (restart && !afterMatches && intent.rawBeforeVitals() != null)
		{
			if (coldLease == null) { return new Result(Status.NATIVE_CONTEXT_REQUIRED, current); }
			if (!attested || scalar == null || scalar.rowVersion() != 0 || receipt.rowVersion() != 0 || !exactAbsentLease(coldLease, objectId)) { throw new StateConflict(Status.STATE_CONFLICT); }
			// The native write never happened. Restore the exact original ABSENT metadata,
			// not a clamped baseline that would contradict the still-raw character row.
			for (var row : List.of(Map.entry(PhantomOwnedStoreIntent.COMPONENT_TYPE, receipt), Map.entry(PhantomNativeContext.COMPONENT_TYPE, scalar), Map.entry(PhantomBackgroundState.COMPONENT_TYPE, component)))
			{
				try (var statement = prepare(connection, "DELETE FROM phantom_profile_components WHERE profile_id=? AND component_type=? AND row_version=?"))
				{
					statement.setLong(1, profileId); statement.setString(2, row.getKey()); statement.setLong(3, row.getValue().rowVersion()); requireOne(statement.executeUpdate(), "raw owned-store absent restore");
				}
			}
			if (!exactAbsentLease(coldLease, objectId)) { throw new StateConflict(Status.STATE_CONFLICT); }
			return Result.rejected(Status.STATE_ABSENT);
		}
		// Class identity is written only by native Player.storeMe, never replayed as a background mutation.
		if (restart && !afterMatches && PhantomOwnedStoreIntent.nativeWarriorTransition(intent.before(), intent.after())) { throw new StateConflict(Status.INCONSISTENT); }
		if (restart && !afterMatches && !durableMatches(intent.before(), canonical, items, skills))
		{
			// Native level-up may have stored its skills before the character base row. Only an exact attested intermediate can be replayed.
			if ((intent.before().progress().level() >= intent.after().progress().level()) || !canonicalAutoGetSkills(intent.after().identity(), intent.after().progress().level()).equals(intent.after().autoGetSkills()) || !inventoryFacts(items, intent.after().inventory()).equals(intent.after().inventory()) || !ownedSkillsMatch(intent.after(), skills)) { throw new StateConflict(Status.PROGRESSION_CONFLICT); }
			final int id = intent.after().identity().characterObjectId();
			final var leaseOwner = org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.getInstance().getOwnerKind(id);
			if ((leaseOwner != org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind.BACKGROUND) && (leaseOwner != org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM)) { throw new StateConflict(Status.STATE_CONFLICT); }
			if ((org.l2jmobius.gameserver.model.World.getInstance().findObject(id) != null) || (org.l2jmobius.gameserver.model.World.getInstance().getPlayer(id) != null) || org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(id)) { throw new StateConflict(Status.STATE_CONFLICT); }
			mutateProgressAndVitals(connection, intent.after().identity(), intent.after().progress(), intent.after().vitals(), intent.after().position());
			if (attested && (context.beforePoints() != context.afterPoints()))
			{
				try (var statement = prepare(connection, "UPDATE characters SET vitality_points=? WHERE charId=? AND vitality_points=?"))
				{
					statement.setInt(1, context.afterPoints()); statement.setInt(2, id); statement.setInt(3, context.beforePoints()); requireOne(statement.executeUpdate(), "owned replay exact vitality");
				}
			}
			storeNativeMaxima(connection, id, intent.after().vitals());
			final var replayed = lockCanonical(connection, intent.after().identity());
			checkedCanonical = replayed;
			afterMatches = durableMatches(intent.after(), replayed, items, skills) && (!attested || context.matchesAfter(replayed.vitalityPoints()));
			if (!afterMatches) { throw new StateConflict(Status.POST_COMMIT_VERIFICATION_FAILED); }
		}
		final var chosen = afterMatches ? intent.after() : intent.before();
		final var completed = chosen.withState(restart ? (chosen.vitals().currentHp() == 0 ? State.DEAD : State.READY) : intent.targetState());
		witnessIntent(intent, afterMatches, attested && (afterMatches ? context.matchesAfter(checkedCanonical.vitalityPoints()) : context.matchesBefore(checkedCanonical.vitalityPoints())));
		witnessCanonical(completed, checkedCanonical, items, skills);
		writeStateOnly(connection, component, completed);
		final var completedContext = attested ? context.complete(afterMatches, nextVersion(component), _stateCodec.encode(completed))
			: PhantomNativeContext.completed(completed.identity(), lockCanonical(connection, completed.identity()).vitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN, nextVersion(component), _stateCodec.encode(completed));
		writeNativeContext(connection, scalar, completedContext);
		try (var statement = prepare(connection, "DELETE FROM phantom_profile_components WHERE profile_id=? AND component_type=? AND row_version=?"))
		{
			statement.setLong(1, profileId); statement.setString(2, PhantomOwnedStoreIntent.COMPONENT_TYPE); statement.setLong(3, receipt.rowVersion()); requireOne(statement.executeUpdate(), "owned store finalize");
		}
		return new Result(Status.SUCCESS, completed);
	}

	/** Bounded retry of exactly this Player's receipt; never replaces another pending operation. */
	public OwnedStorePreparation resumeOwnedStore(PhantomOwnedStoreIntent expected)
	{
		boolean commitAttempted = false;
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("resumeOwnedStore"))
		{
			connection.setAutoCommit(false);
			try
			{
				final var identity = expected.after().identity();
				requireProfileLink(lockProfile(connection, identity.profileId()), identity.characterObjectId());
				final var component = lockComponent(connection, identity.profileId(), PhantomBackgroundState.COMPONENT_TYPE);
				final var receipt = lockComponent(connection, identity.profileId(), PhantomOwnedStoreIntent.COMPONENT_TYPE);
				if (receipt == null)
				{
					final var completed = expected.after().withState(expected.targetState());
					final boolean originalComponent = component == null ? expected.previousState().equals("ABSENT") && (expected.preparedRowVersion() == 0) : (component.rowVersion() == expected.preparedRowVersion() - 1) && expected.previousPayloadHash().equals(payloadDigest(component.payload())) && expected.previousState().equals(decodeState(component).state().name());
					final var contextIdentity = originalComponent ? expected.before().identity() : identity;
					final var canonical = lockOwnedCanonical(connection, expected); final var items = lockItems(connection, identity.characterObjectId()); final var skills = lockSkills(connection, identity);
					final var completedContext = boundContext(connection, lockComponent(connection, identity.profileId(), PhantomNativeContext.COMPONENT_TYPE), component, contextIdentity);
					if ((completedContext != null) && ((completedContext.phase() == PhantomNativeContext.Phase.PENDING) || !completedContext.matchesAfter(canonical.vitalityPoints()))) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
					if (originalComponent && expected.skillsHash().equals(ownedSkillsHash(skills)) && ownedCanonicalFactsMatch(expected.before(), canonical, items, expected.rawBeforeVitals())) { connection.rollback(); return new OwnedStorePreparation(Status.SUCCESS, null); }
					if (component == null) { throw new StateConflict(Status.STATE_CONFLICT); }
					if ((component.rowVersion() != Math.addExact(expected.preparedRowVersion(), 1)) || !Arrays.equals(component.payload(), _stateCodec.encode(completed)) || !expected.skillsHash().equals(ownedSkillsHash(skills)) || !durableMatches(completed, canonical, items, skills)) { throw new StateConflict(Status.STATE_CONFLICT); }
					connection.rollback(); return new OwnedStorePreparation(Status.SUCCESS, null);
				}
				if (component == null) { throw new StateConflict(Status.STATE_CONFLICT); }
				if ((receipt.schemaVersion() != PhantomOwnedStoreIntent.SCHEMA_VERSION) || !Arrays.equals(receipt.payload(), expected.encode())) { throw new StateConflict(Status.STATE_CONFLICT); }
				final var result = resolveOwnedStore(connection, component, receipt, identity.profileId(), identity.characterObjectId(), expected.materializedAtNanos(), false);
				if (result.status() == Status.POST_COMMIT_VERIFICATION_FAILED) { connection.rollback(); return new OwnedStorePreparation(result.status(), expected); }
				commitAttempted = true; commitWithWitness(connection);
				return new OwnedStorePreparation(result.status(), null);
			}
			catch (Throwable failure) { if (!commitAttempted) { rollback(connection, failure); } return new OwnedStorePreparation(commitAttempted ? Status.COMMIT_OUTCOME_UNKNOWN : failureResult(failure).status(), expected); }
		}
		catch (SQLException | RuntimeException failure) { return new OwnedStorePreparation(commitAttempted ? Status.COMMIT_OUTCOME_UNKNOWN : failureResult(failure).status(), expected); }
	}

	private static String ownedSkillsHash(Map<Integer, Integer> skills)
	{
		return payloadDigest(skills.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> entry.getKey() + ":" + entry.getValue() + "\n").collect(java.util.stream.Collectors.joining()).getBytes(StandardCharsets.US_ASCII));
	}

	private static boolean ownedSkillsMatch(PhantomBackgroundState state, Map<Integer, Integer> skills)
	{
		return skillsMatch(state, skills);
	}

	private boolean ownedCanonicalFactsMatch(PhantomBackgroundState state, Canonical canonical, List<ItemRow> items)
	{
		return ownedCanonicalFactsMatch(state, canonical, items, null);
	}

	private boolean ownedCanonicalFactsMatch(PhantomBackgroundState state, Canonical canonical, List<ItemRow> items, RawDeadVitals rawBefore)
	{
		if (!Objects.equals(rawBefore, canonical.rawDeadVitals())) { return false; }
		return (canonical.classId() == state.identity().activeClassId()) && (canonical.raceOrdinal() == state.identity().raceOrdinal()) && new Progress(canonical.level(), canonical.experience(), canonical.skillPoints(), canonical.experienceBeforeDeath()).equals(state.progress()) && vitalsEqual(canonical.vitals(), state.vitals()) && (canonical.position().x() == state.position().x()) && (canonical.position().y() == state.position().y()) && (canonical.position().z() == state.position().z()) && (canonical.position().heading() == state.position().heading()) && inventoryFacts(items, state.inventory()).equals(state.inventory());
	}

	public record OwnedStorePreparation(Status status, PhantomOwnedStoreIntent intent, boolean rolledBackTimeout)
	{
		public OwnedStorePreparation(Status status, PhantomOwnedStoreIntent intent) { this(status, intent, false); }
		public boolean successful() { return status == Status.SUCCESS; }
	}

	public static String payloadDigest(byte[] payload)
	{
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload)); }
		catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
	}

	public Result captureBaseline(PhantomBackgroundState materializedState, PhantomGoal goal)
	{
		return captureBaseline(materializedState, goal, true, null);
	}

	/** Explicit native/fixture attestation; the legacy overload never invents policy eligibility. */
	public Result captureBaseline(PhantomBackgroundState materializedState, PhantomGoal goal, PhantomNativeContext.Capture nativeCapture)
	{
		return captureBaseline(materializedState, goal, true, Objects.requireNonNull(nativeCapture));
	}

	public Result captureLifecycleBaseline(PhantomBackgroundState materializedState, PhantomGoal goal)
	{
		return captureBaseline(materializedState, goal, false, null);
	}

	public Result captureLifecycleBaseline(PhantomBackgroundState materializedState, PhantomGoal goal, PhantomNativeContext.Capture nativeCapture)
	{
		return captureBaseline(materializedState, goal, false, Objects.requireNonNull(nativeCapture));
	}

	private Result captureBaseline(PhantomBackgroundState materializedState, PhantomGoal goal, boolean requireActiveGoal, PhantomNativeContext.Capture nativeCapture)
	{
		return captureBaseline(materializedState, goal, requireActiveGoal, nativeCapture, null, false);
	}

	record NativeStatRefresh(NativeContextResult source, PhantomProfileComponent claim,
		PhantomProfileComponent goal, Map<String, Optional<PhantomProfileComponent>> guards, Map<Integer, Integer> learned,
		java.util.function.BooleanSupplier current, boolean restOnly)
	{
	}

	Result refreshNativeStats(PhantomBackgroundState captured, PhantomGoal goal, PhantomNativeContext.Capture nativeCapture, NativeStatRefresh refresh, boolean verifyOnly)
	{
		return captureBaseline(captured, goal, true, Objects.requireNonNull(nativeCapture), Objects.requireNonNull(refresh), verifyOnly);
	}

	private Result captureBaseline(PhantomBackgroundState materializedState, PhantomGoal goal, boolean requireActiveGoal, PhantomNativeContext.Capture nativeCapture, NativeStatRefresh refresh, boolean verifyOnly)
	{
		Objects.requireNonNull(materializedState, "materializedState");
		Objects.requireNonNull(goal, "goal");
		if (materializedState.state() != State.MATERIALIZED)
		{
			return Result.rejected(Status.STATE_CONFLICT);
		}
		boolean commitAttempted = false;
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open(refresh == null ? "captureBaseline" : "refreshNativeStats"))
		{
			connection.setAutoCommit(false);
			try
			{
				final long profileId = materializedState.identity().profileId();
				final int objectId = materializedState.identity().characterObjectId();
				requireProfileLink(lockProfile(connection, profileId), objectId);
				final LockedComponent goalRow = refresh == null ? lockAndValidateGoal(connection, profileId, goal, requireActiveGoal)
					: lockComponent(connection, profileId, PhantomGoalStateStore.COMPONENT_TYPE);
				final LockedComponent claimRow = refresh == null ? null : lockComponent(connection, profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
				final LockedComponent component = lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE);
				if (lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE) != null) { throw new StateConflict(Status.STATE_CONFLICT); }
				final var scalar = lockComponent(connection, profileId, PhantomNativeContext.COMPONENT_TYPE);
				final var previousContext = boundContext(connection, scalar, component, materializedState.identity());
				if ((previousContext != null) && (previousContext.phase() == PhantomNativeContext.Phase.PENDING)) { throw new StateConflict(Status.STATE_CONFLICT); }
				Canonical canonical = lockCanonical(connection, materializedState.identity());
				final long restLastAccess = refresh != null && refresh.restOnly() ? requireOfflineLastAccess(connection, objectId) : 0;
				if ((previousContext != null) && !previousContext.matchesAfter(canonical.vitalityPoints())) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				final boolean normalization = (refresh == null) && (nativeCapture != null) && (canonical.vitalityPoints() == 0) && (nativeCapture.vitalityPoints() == 1) && ((previousContext == null) || (previousContext.phase() == PhantomNativeContext.Phase.UNKNOWN));
				if ((nativeCapture != null) && (nativeCapture.vitalityPoints() != canonical.vitalityPoints()) && !normalization) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				final List<ItemRow> items = lockItems(connection, materializedState.identity().characterObjectId());
				final Map<Integer, Integer> skills = lockSkills(connection, materializedState.identity());
				if (refresh != null)
				{
					final var source = refresh.source();
					final var rows = source.rows();
					final var expected = materializedState.withState(State.READY);
					final var completed = PhantomNativeContext.completed(expected.identity(), nativeCapture,
						nextVersion(rows.state()), _stateCodec.encode(expected));
					if (completed.equals(previousContext) && scalar.rowVersion() == nextVersion(rows.context())
						&& Arrays.equals(completed.encode(), scalar.payload())
						&& expected.equals(decodeState(component)) && durableMatches(expected, canonical, items, skills)
						&& refresh.learned().equals(skills))
					{
						connection.rollback();
						return new Result(Status.IDEMPOTENT, expected);
					}
					final boolean staleAuthority = !source.state().hashes().equals(expected.hashes());
					if (!rows.matches(component, scalar) || source.canonicalPoints() != canonical.vitalityPoints()
						|| !durableMatches(source.state(), canonical, items, skills, staleAuthority) || !refresh.learned().equals(skills))
					{
						throw new StateConflict(Status.STATE_CONFLICT);
					}
					if (verifyOnly)
					{
						// An exact original pair proves no commit, even if current owners or demand changed.
						connection.rollback();
						return Result.rejected(Status.NATIVE_STATS_BEFORE_VERIFIED);
					}
					if (!sameComponent(goalRow, refresh.goal()) || !Arrays.equals(_goalCodec.encode(goal), goalRow.payload())
						|| !sameComponent(claimRow, refresh.claim())) { throw new StateConflict(Status.CATCHUP_CONFLICT); }
					for (var guard : refresh.guards().entrySet())
					{
						if (!sameComponent(lockComponent(connection, profileId, guard.getKey()), guard.getValue().orElse(null))) { throw new StateConflict(Status.NATIVE_INTENT_PENDING); }
					}
					requireActivityReleased(connection, profileId);
					try (var online = prepare(connection, "SELECT online FROM characters WHERE charId=?"))
					{
						online.setInt(1, objectId);
						try (var row = online.executeQuery()) { if (!row.next() || row.getInt(1) != 0) { throw new StateConflict(Status.STATE_CONFLICT); } }
					}
					if (!refresh.current().getAsBoolean()) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
					if (refresh.restOnly() && (!expected.equals(source.state()) || !source.context().equals(previousContext)
						|| !canonical.vitals().equals(expected.vitals()) || !nativeCapture.policy().equals(source.context().afterPolicy())
						|| nativeCapture.rest() == null || !nativeCapture.rest().currentRates()
						|| nativeCapture.rest().recover(expected.vitals()).equals(expected.vitals())))
					{
						throw new StateConflict(Status.STATE_CONFLICT);
					}
					if (!vitalsEqual(canonical.vitals(), canonicalVitals(materializedState.vitals())))
					{
						storeNativeMaxima(connection, objectId, materializedState.vitals());
						canonical = lockCanonical(connection, materializedState.identity());
					}
					if (!canonical.vitals().equals(expected.vitals())) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				}
				final PhantomBackgroundState captured = capturedState(materializedState, canonical, items, skills, component == null ? null : decodeState(component));
				if (!runtimeProjectionMatches(materializedState, captured)
					|| (refresh != null && !materializedState.withState(State.READY).equals(captured)))
				{
					throw new StateConflict(Status.CANONICAL_MISMATCH);
				}
				witnessCanonical(captured, canonical, items, skills);
				writeStateOnly(connection, component, captured);
				writeNativeContext(connection, scalar, nativeCapture == null || normalization ? PhantomNativeContext.completed(captured.identity(), canonical.vitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN, nextVersion(component), _stateCodec.encode(captured)) : PhantomNativeContext.completed(captured.identity(), nativeCapture, nextVersion(component), _stateCodec.encode(captured)));
				_faultInjector.inject(FaultPoint.BEFORE_CAPTURE_COMMIT);
				if (refresh != null && !refresh.current().getAsBoolean()) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
				if (refresh != null && refresh.restOnly() && (requireOfflineLastAccess(connection, objectId) != restLastAccess
					|| !nativeCapture.rest().currentRates())) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
				commitAttempted = true;
				if (refresh != null) { _faultInjector.inject(FaultPoint.DURING_NATIVE_STATS_COMMIT); }
				commitWithWitness(connection);
				if (refresh != null) { _faultInjector.inject(FaultPoint.AFTER_NATIVE_STATS_COMMIT); }
				return new Result(Status.SUCCESS, captured);
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				if (refresh != null && commitAttempted) { return Result.rejected(Status.COMMIT_OUTCOME_UNKNOWN); }
				return failureResult(failure);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			if (refresh != null && commitAttempted) { return Result.rejected(Status.COMMIT_OUTCOME_UNKNOWN); }
			return failureResult(failure);
		}
	}

	private static void storeNativeMaxima(Connection connection, int objectId, Vitals vitals) throws SQLException
	{
		try (var statement = prepare(connection, "UPDATE characters SET maxHp=?,maxMp=?,maxCp=? WHERE charId=?"))
		{
			statement.setDouble(1, vitals.maximumHp());
			statement.setDouble(2, vitals.maximumMp());
			statement.setDouble(3, vitals.maximumCp());
			statement.setInt(4, objectId);
			requireOne(statement.executeUpdate(), "owned native maxima");
		}
	}

	/** Checked under the profile lock shared with Party's all-member activity CAS. STORE completion is exempt. */
	private void requireActivityReleased(Connection connection, long profileId) throws SQLException
	{
		final var proposal = lockComponent(connection, profileId, org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.ACTIVITY_COMPONENT_TYPE);
		if (proposal != null && (proposal.schemaVersion() != 1 || org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty.ActivityRoot.decode(proposal.payload()).pending()))
		{ throw new StateConflict(Status.STATE_CONFLICT); }
	}
	public Result markMaterialized(long profileId, int characterObjectId)
	{
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("markMaterialized"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				requireActivityReleased(connection, profileId);
				final LockedComponent component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final PhantomBackgroundState current = decodeState(component);
				if ((current.state() != State.READY) && (current.state() != State.DEAD))
				{
					throw new StateConflict(Status.STATE_CONFLICT);
				}
				final Canonical canonical = lockCanonical(connection, current.identity());
				final List<ItemRow> items = lockItems(connection, characterObjectId);
				final Map<Integer, Integer> skills = lockSkills(connection, current.identity());
				verifyCompletedPoints(connection, component, current, canonical);
				if (!durableMatches(current, canonical, items, skills))
				{
					throw new StateConflict(Status.CANONICAL_MISMATCH);
				}
				// Native ownership takes precedence. Only the unpaid virtual future
				// is discarded; the canonical costs, position and receipt stay put.
				final PhantomBackgroundState materialized = current.nativeAdmission();
				witnessCanonical(materialized, canonical, items, skills);
				writeComponent(connection, component, materialized);
				_faultInjector.inject(FaultPoint.BEFORE_MATERIALIZED_COMMIT);
				commitWithWitness(connection);
				return new Result(Status.SUCCESS, materialized);
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return failureResult(failure);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return failureResult(failure);
		}
	}

	public Result abortMaterialization(long profileId, int characterObjectId)
	{
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("abortMaterialization"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				final LockedComponent component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final var ownedReceipt = lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE);
				if (ownedReceipt != null)
				{
					final Result resolved = resolveOwnedStore(connection, component, ownedReceipt, profileId, characterObjectId, 0, true);
					commitWithWitness(connection); return resolved;
				}
				final PhantomBackgroundState current = decodeState(component);
				if (current.state() == State.INCONSISTENT)
				{
					throw new StateConflict(Status.INCONSISTENT);
				}
				final Canonical canonical = lockCanonical(connection, current.identity());
				final Map<Integer, Integer> skills = lockSkills(connection, current.identity());
				final List<ItemRow> items = lockItems(connection, characterObjectId);
				verifyCompletedPoints(connection, component, current, canonical);
				final boolean pendingReceiptMatches = (current.state() != State.VERIFY_PENDING) || current.receipt().expectedAfterHash().equals(expectedAfterHash(current));
				if (!durableMatches(current, canonical, items, skills) || !pendingReceiptMatches)
				{
					final PhantomBackgroundState inconsistent = current.withState(State.INCONSISTENT);
					writeComponent(connection, component, inconsistent);
					commitWithWitness(connection);
					return new Result(Status.INCONSISTENT, inconsistent);
				}
				final PhantomBackgroundState recovered = current.withState(current.vitals().currentHp() == 0 ? State.DEAD : State.READY);
				witnessCanonical(recovered, canonical, items, skills);
				if (current.state() != recovered.state())
				{
					writeComponent(connection, component, recovered);
					commitWithWitness(connection);
				}
				else
				{
					connection.rollback();
				}
				return new Result(Status.SUCCESS, recovered);
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return failureResult(failure);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return failureResult(failure);
		}
	}

	/** One-time repair of a profile attested before the headless autosave producer was removed. */
	public Result recoverAttestedLegacyHeadlessDrift(LegacyHeadlessWitness witness)
	{
		Objects.requireNonNull(witness, "witness");
		return recoverAttestedLegacyVolatile(witness, null);
	}

	/** The second pinned cohort may retain MATERIALIZED or its single fail-closed marker transition. */
	public Result recoverAttestedLegacyMaterializedDrift(LegacyMaterializedWitness witness)
	{
		Objects.requireNonNull(witness, "witness");
		final LegacyHeadlessWitness canonical = new LegacyHeadlessWitness(witness.profileId(), witness.characterObjectId(), witness.materializedRowVersion(), witness.materializedPayloadSha256(), witness.canonicalHp(), witness.canonicalMp(), witness.canonicalCp(), witness.canonicalX(), witness.canonicalY(), witness.canonicalZ(), witness.canonicalHeading());
		return recoverAttestedLegacyVolatile(canonical, witness);
	}

	private Result recoverAttestedLegacyVolatile(LegacyHeadlessWitness witness, LegacyMaterializedWitness materialized)
	{
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("recoverAttestedLegacyVolatile"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, witness.profileId()), witness.characterObjectId());
				final LockedComponent component = requireStateComponent(lockComponent(connection, witness.profileId(), PhantomBackgroundState.COMPONENT_TYPE));
				final String payloadHash = sha256(component.payload());
				final boolean baseMatch = (component.rowVersion() == witness.rowVersion()) && payloadHash.equals(witness.backgroundPayloadSha256());
				final boolean markerMatch = (materialized != null) && (component.rowVersion() == (witness.rowVersion() + 1)) && payloadHash.equals(materialized.inconsistentPayloadSha256());
				if ((materialized == null && !baseMatch) || (materialized != null && !baseMatch && !markerMatch))
				{
					throw new StateConflict(Status.STATE_CONFLICT);
				}
				final PhantomBackgroundState current = decodeState(component);
				final boolean expectedState = (materialized == null) ? (current.state() == State.INCONSISTENT) : ((baseMatch && (current.state() == State.MATERIALIZED)) || (markerMatch && (current.state() == State.INCONSISTENT)));
				if (!expectedState || (current.identity().characterObjectId() != witness.characterObjectId()) || (current.identity().classIndex() != 0) || (current.position().instanceId() != 0))
				{
					throw new StateConflict(Status.STATE_CONFLICT);
				}
				final Canonical canonical = lockCanonical(connection, current.identity());
				final List<ItemRow> items = lockItems(connection, witness.characterObjectId());
				final Map<Integer, Integer> skills = lockSkills(connection, current.identity());
				verifyCompletedPoints(connection, component, current, canonical);
				if ((canonical.level() != current.progress().level()) || (canonical.experience() != current.progress().experience()) || (canonical.skillPoints() != current.progress().skillPoints()) || (canonical.experienceBeforeDeath() != current.progress().experienceBeforeDeath()) || !close(canonical.vitals().maximumHp(), current.vitals().maximumHp()) || !close(canonical.vitals().maximumMp(), current.vitals().maximumMp()) || !close(canonical.vitals().maximumCp(), current.vitals().maximumCp()) || (canonical.classId() != current.identity().activeClassId()) || (canonical.raceOrdinal() != current.identity().raceOrdinal()) || !inventoryFacts(items, current.inventory()).equals(current.inventory()) || !skillsMatch(current, skills))
				{
					throw new StateConflict(Status.CANONICAL_MISMATCH);
				}
				if (!close(canonical.vitals().currentHp(), witness.canonicalHp()) || !close(canonical.vitals().currentMp(), witness.canonicalMp()) || !close(canonical.vitals().currentCp(), witness.canonicalCp()) || (canonical.position().x() != witness.canonicalX()) || (canonical.position().y() != witness.canonicalY()) || (canonical.position().z() != witness.canonicalZ()) || (canonical.position().heading() != witness.canonicalHeading()) || (vitalsEqual(canonical.vitals(), current.vitals()) && sameCoordinates(canonical.position(), current.position())))
				{
					throw new StateConflict(Status.CANONICAL_MISMATCH);
				}
				try (PreparedStatement statement = prepare(connection, UPDATE_LEGACY_VOLATILE))
				{
					statement.setDouble(1, current.vitals().currentHp());
					statement.setDouble(2, current.vitals().currentMp());
					statement.setDouble(3, current.vitals().currentCp());
					statement.setInt(4, current.position().x());
					statement.setInt(5, current.position().y());
					statement.setInt(6, current.position().z());
					statement.setInt(7, current.position().heading());
					statement.setInt(8, witness.characterObjectId());
					requireOne(statement.executeUpdate(), "attested legacy volatile repair");
				}
				_faultInjector.inject(FaultPoint.AFTER_CANONICAL_WRITES);
				if (!durableMatches(current, lockCanonical(connection, current.identity()), items, skills))
				{
					throw new StateConflict(Status.CANONICAL_MISMATCH);
				}
				final PhantomBackgroundState recovered = current.withState(current.vitals().currentHp() == 0 ? State.DEAD : State.READY);
				writeComponent(connection, component, recovered);
				commitWithWitness(connection);
				return new Result(Status.SUCCESS, recovered);
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return failureResult(failure);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return failureResult(failure);
		}
	}

	private static boolean sameCoordinates(Position left, Position right)
	{
		return (left.x() == right.x()) && (left.y() == right.y()) && (left.z() == right.z()) && (left.heading() == right.heading());
	}

	private static String sha256(byte[] bytes)
	{
		try
		{
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (NoSuchAlgorithmException failure)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", failure);
		}
	}

	private static boolean skillsMatch(PhantomBackgroundState state, Map<Integer, Integer> skills)
	{
		return skillsCoverAutoGet(state.identity(), state.progress().level(), state.autoGetSkills(), skills);
	}

	/** Auto-get is a floor. A higher canonical rank must still belong to this native class/level. */
	private static boolean skillsCoverAutoGet(Identity identity, int level, List<AutoGetSkill> floors, Map<Integer, Integer> skills)
	{
		for (AutoGetSkill skill : floors)
		{
			final int actual = skills.getOrDefault(skill.skillId(), 0);
			if (actual < skill.skillLevel()) { return false; }
			if (actual == skill.skillLevel()) { continue; }
			final PlayerClass playerClass = PlayerClass.getPlayerClass(identity.activeClassId());
			if (playerClass == null || identity.raceOrdinal() >= Race.values().length) { return false; }
			final Race race = Race.values()[identity.raceOrdinal()];
			final boolean allowed = SkillTreeData.getInstance().getCompleteClassSkillTree(playerClass).values().stream().anyMatch(learn -> learn.getSkillId() == skill.skillId() && learn.getSkillLevel() == actual && learn.getGetLevel() <= level
				&& (learn.isAutoGet() || learn.isLearnedByNpc() || learn.isLearnedByFS()) && (learn.getRaces().isEmpty() || learn.getRaces().contains(race)));
			if (!allowed || SkillData.getInstance().getSkill(skill.skillId(), actual) == null)
			{
				return false;
			}
		}
		return true;
	}

	public record LegacyHeadlessWitness(long profileId, int characterObjectId, long rowVersion, String backgroundPayloadSha256, double canonicalHp, double canonicalMp, double canonicalCp, int canonicalX, int canonicalY, int canonicalZ, int canonicalHeading)
	{
		public LegacyHeadlessWitness
		{
			if ((profileId <= 0) || (characterObjectId <= 0) || (rowVersion <= 0) || (backgroundPayloadSha256 == null) || !backgroundPayloadSha256.matches("[0-9a-f]{64}") || !Double.isFinite(canonicalHp) || !Double.isFinite(canonicalMp) || !Double.isFinite(canonicalCp))
			{
				throw new IllegalArgumentException("Invalid attested legacy witness.");
			}
		}
	}

	public record LegacyMaterializedWitness(long profileId, int characterObjectId, long materializedRowVersion, String materializedPayloadSha256, String inconsistentPayloadSha256, double canonicalHp, double canonicalMp, double canonicalCp, int canonicalX, int canonicalY, int canonicalZ, int canonicalHeading)
	{
		public LegacyMaterializedWitness
		{
			if ((materializedRowVersion >= Long.MAX_VALUE) || (inconsistentPayloadSha256 == null) || !inconsistentPayloadSha256.matches("[0-9a-f]{64}"))
			{
				throw new IllegalArgumentException("Invalid attested materialized witness.");
			}
			new LegacyHeadlessWitness(profileId, characterObjectId, materializedRowVersion, materializedPayloadSha256, canonicalHp, canonicalMp, canonicalCp, canonicalX, canonicalY, canonicalZ, canonicalHeading);
		}
	}

	/** Metadata-only projection switch under the same canonical locks as ordinary execution. */
	public Result refreshOrdinaryInventoryProjection(PhantomBackgroundState expected, PhantomGoal goal, CatchupMutation catchup,
		PhantomNativeContext expectedContext, PhantomBackgroundAuthority.OrdinaryInventoryProjection proof,
		org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease)
	{
		PhantomBackgroundState proposed = null;
		long expectedVersion = -1;
		boolean commitAttempted = false;
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("refreshOrdinaryInventoryProjection"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, expected.identity().profileId()), expected.identity().characterObjectId());
				lockAndValidateGoal(connection, expected.identity().profileId(), goal);
				if (catchup != null)
				{
					final var cursor = lockComponent(connection, expected.identity().profileId(), PhantomBackgroundCatchupState.COMPONENT_TYPE);
					if (cursor == null || cursor.schemaVersion() != PhantomBackgroundCatchupState.SCHEMA_VERSION
						|| cursor.rowVersion() != catchup.expectedRowVersion() || !Arrays.equals(cursor.payload(), _catchupCodec.encode(catchup.expectedState())))
					{ throw new StateConflict(Status.CATCHUP_CONFLICT); }
				}
				final var component = requireStateComponent(lockComponent(connection, expected.identity().profileId(), PhantomBackgroundState.COMPONENT_TYPE));
				expectedVersion = component.rowVersion();
				if (expected.state() != State.READY || !Arrays.equals(component.payload(), _stateCodec.encode(expected)))
				{ throw new StateConflict(Status.STATE_CONFLICT); }
				final var context = boundContext(connection, lockComponent(connection, expected.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE), component, expected.identity());
				if (context == null || !context.equals(expectedContext) || context.phase() != PhantomNativeContext.Phase.COMPLETED
					|| !context.permits(PhantomBackgroundSimulationPolicy.Operation.FARM, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
					|| lockComponent(connection, expected.identity().profileId(), PhantomOwnedStoreIntent.COMPONENT_TYPE) != null)
				{ throw new StateConflict(Status.NATIVE_CONTEXT_REQUIRED); }
				requireBackgroundOwner(lease, expected.identity().characterObjectId());
				final var canonical = lockCanonical(connection, expected.identity());
				final var skills = lockSkills(connection, expected.identity());
				final var items = lockItems(connection, expected.identity().characterObjectId());
				if (!context.matchesAfter(canonical.vitalityPoints()) || !durableMatches(expected, canonical, items, skills))
				{ throw new StateConflict(Status.CANONICAL_MISMATCH); }
				final var authority = proof.authority();
				final var selectedSkills = new LinkedHashMap<Integer, Integer>();
				java.util.stream.Stream.concat(authority.ordinarySpoilSkillIds(expected.identity().activeClassId()).stream(), java.util.stream.Stream.of(expected.loadout().selectedSkillId()))
					.filter(id -> id > 0).distinct().sorted().forEach(id -> selectedSkills.put(id, skills.getOrDefault(id, 0)));
				final var input = authority.tryFarmInput(expected, PhantomBackgroundGoalSpec.parse(goal), selectedSkills);
				if (!input.successful() || !proof.equals(authority.ordinaryInventoryProjection(expected, goal, input.input(), selectedSkills))
					|| !expected.hashes().equals(authority.hashes()) || proof.topologyGeneration() != authority.topologyGeneration())
				{ throw new StateConflict(Status.HASH_STALE); }
				final var old = expected.inventory();
				final var retained = old.objects().stream().filter(item -> item.location() == ItemLocation.PAPERDOLL || proof.requiredItemIds().contains(item.itemId())).toList();
				final var template = new InventoryFacts(proof.requiredItemIds(), retained, old.canonicalHash(), old.currentLoad(), old.maximumLoad(), old.usedSlots(), old.maximumSlots());
				final var inventory = inventoryFacts(items, template);
				proposed = new PhantomBackgroundState(expected.state(), expected.identity(), expected.progress(), expected.vitals(), expected.position(), expected.combat(), expected.loadout(), inventory, expected.autoGetSkills(), expected.clock(), expected.receipt(), expected.hashes());
				if (proposed.equals(expected)) { connection.rollback(); return new Result(Status.IDEMPOTENT, expected); }
				witnessCanonical(proposed, canonical, items, skills);
				writeComponent(connection, component, proposed);
				_faultInjector.inject(FaultPoint.AFTER_BACKGROUND_STATE_WRITE);
				_faultInjector.inject(FaultPoint.BEFORE_OPERATION_COMMIT);
				requireBackgroundOwner(lease, expected.identity().characterObjectId());
				commitAttempted = true;
				commitWithWitness(connection);
				return new Result(Status.SUCCESS, proposed);
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				if (failure instanceof Error error) { throw error; }
				if (!commitAttempted) { return failureResult(failure); }
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			if (!commitAttempted) { return failureResult(failure); }
		}
		return reconcileOrdinaryProjection(expected, proposed, expectedVersion, goal, catchup, expectedContext, proof, lease);
	}
	private Result reconcileOrdinaryProjection(PhantomBackgroundState expected, PhantomBackgroundState proposed, long version,
		PhantomGoal goal, CatchupMutation catchup, PhantomNativeContext expectedContext,
		PhantomBackgroundAuthority.OrdinaryInventoryProjection proof, org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease)
	{
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, expected.identity().profileId()), expected.identity().characterObjectId());
				lockAndValidateGoal(connection, expected.identity().profileId(), goal);
				if (catchup != null)
				{
					final var cursor = lockComponent(connection, expected.identity().profileId(), PhantomBackgroundCatchupState.COMPONENT_TYPE);
					if (cursor == null || cursor.schemaVersion() != PhantomBackgroundCatchupState.SCHEMA_VERSION || cursor.rowVersion() != catchup.expectedRowVersion()
						|| !Arrays.equals(cursor.payload(), _catchupCodec.encode(catchup.expectedState()))) { throw new StateConflict(Status.CATCHUP_CONFLICT); }
				}
				final var component = requireStateComponent(lockComponent(connection, expected.identity().profileId(), PhantomBackgroundState.COMPONENT_TYPE));
				final var stored = decodeState(component);
				final var context = boundContext(connection, lockComponent(connection, expected.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE), component, expected.identity());
				final boolean committed = proposed != null && component.rowVersion() == Math.addExact(version, 1)
					&& Arrays.equals(component.payload(), _stateCodec.encode(proposed))
					&& expectedContext.rebind(component.rowVersion(), component.payload()).equals(context);
				final boolean original = component.rowVersion() == version && Arrays.equals(component.payload(), _stateCodec.encode(expected)) && expectedContext.equals(context);
				if (!committed && !original) { throw new StateConflict(Status.STATE_CONFLICT); }
				requireBackgroundOwner(lease, expected.identity().characterObjectId());
				final var canonical = lockCanonical(connection, expected.identity());
				final var skills = lockSkills(connection, expected.identity());
				final var items = lockItems(connection, expected.identity().characterObjectId());
				if (!context.matchesAfter(canonical.vitalityPoints()) || !durableMatches(stored, canonical, items, skills)
					|| lockComponent(connection, expected.identity().profileId(), PhantomOwnedStoreIntent.COMPONENT_TYPE) != null)
				{ throw new StateConflict(Status.CANONICAL_MISMATCH); }
				if (!proof.hashes().equals(proof.authority().hashes()) || proof.topologyGeneration() != proof.authority().topologyGeneration())
				{ throw new StateConflict(Status.HASH_STALE); }
				connection.rollback();
				return new Result(committed ? Status.SUCCESS : Status.BACKEND_FAILURE, stored);
			}
			catch (Throwable failure) { rollback(connection, failure); if (failure instanceof Error error) { throw error; } return new Result(Status.COMMIT_OUTCOME_UNKNOWN, null); }
		}
		catch (SQLException | RuntimeException failure) { return new Result(Status.COMMIT_OUTCOME_UNKNOWN, null); }
	}
	public Result execute(Command command)
	{
		Objects.requireNonNull(command, "command");
		final List<Integer> reservedIds = new ArrayList<>();
		final List<Integer> releasedIds = new ArrayList<>();
		boolean commitAttempted = false;
		ItemConflictWitness itemWitness = null;
		final PhantomEconomyConflictPort.Claim economyClaim;
		if (command.itemDeltas().isEmpty())
		{
			economyClaim = null;
		}
		else
		{
			final PhantomBackgroundState expected = command.expectedState();
			final List<Reservation> resources = command.itemDeltas().keySet().stream().sorted().map(itemId -> new Reservation(expected.identity().profileId(), expected.identity().characterObjectId(), expected.identity().classIndex(), ResourceKind.ITEM_COUNT, 0, itemId, Math.max(1, Math.abs(command.itemDeltas().get(itemId))), expected.inventory().itemCount(itemId), 0, "INVENTORY")).toList();
			economyClaim = PhantomEconomyConflictPort.claim(expected.identity().profileId(), null, resources);
			if (!economyClaim.acquired())
			{
				return new Result(Status.ITEM_BUSY, null);
			}
		}
		try (economyClaim; Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("execute"))
		{
			connection.setAutoCommit(false);
			try
			{
				final PhantomBackgroundState expected = command.expectedState();
				final boolean rest = command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_REST;
				final boolean mixedFarm = command.policy() != null && command.policy().farmRecovery() != null;
				requireProfileLink(lockProfile(connection, expected.identity().profileId()), expected.identity().characterObjectId());
				requireActivityReleased(connection, expected.identity().profileId());
				_faultInjector.inject(FaultPoint.AFTER_PROFILE_LOCK);
				final LockedGoal lockedGoal = command.acquisition() == null ? new LockedGoal(lockAndValidateGoal(connection, expected.identity().profileId(), command.goal()), command.goal()) : lockAcquisitionGoal(connection, expected.identity().profileId());
				_faultInjector.inject(FaultPoint.AFTER_GOAL_LOCK);
				final LockedComponent catchupComponent;
				if (command.catchup() != null)
				{
					catchupComponent = lockComponent(connection, expected.identity().profileId(), PhantomBackgroundCatchupState.COMPONENT_TYPE);
					_faultInjector.inject(FaultPoint.AFTER_CATCHUP_LOCK);
				}
				else
				{
					catchupComponent = null;
				}
				final LockedComponent acquisitionComponent;
				if (command.acquisition() != null)
				{
					acquisitionComponent = lockAcquisitionComponent(connection, expected.identity().profileId());
					_faultInjector.inject(FaultPoint.AFTER_ACQUISITION_LOCK);
				}
				else
				{
					acquisitionComponent = null;
				}
				final LockedComponent component = requireStateComponent(lockComponent(connection, expected.identity().profileId(), PhantomBackgroundState.COMPONENT_TYPE));
				final PhantomBackgroundState stored = decodeState(component);
				final Status identityStatus = operationIdentityStatus(stored, command);
				if (identityStatus == Status.IDEMPOTENT)
				{
					if (command.farmSettlement() != null)
					{
						final var prior = lockComponent(connection, expected.identity().profileId(), FARM_SETTLEMENT_COMPONENT);
						if (prior == null || prior.schemaVersion() != 1 || !Arrays.equals(prior.payload(), farmSettlementPayload(command, stored.receipt().expectedAfterHash())))
						{
							throw new StateConflict(Status.STALE_OPERATION);
						}
					}
					if (command.acquisition() != null)
					{
						validateCommittedAcquisition(connection, command, lockedGoal, acquisitionComponent);
					}
					if (command.catchup() != null)
					{
						validateCommittedCatchup(catchupComponent, command.catchup());
					}
					connection.rollback();
					final Result verification = reconcileVerifyPending(expected.identity().profileId(), expected.identity().characterObjectId());
					return verification.status() == Status.SUCCESS ? new Result(Status.IDEMPOTENT, verification.state()) : verification;
				}
				if (identityStatus != Status.SUCCESS)
				{
					throw new StateConflict(identityStatus);
				}
				if (command.catchup() != null)
				{
					validateExpectedCatchupComponent(catchupComponent, command);
					if (rest || mixedFarm || command.catchup().span() > 1 || command.catchup().deadClockAuthority() != null)
					{ requireNoPendingNativeIntent(connection, expected.identity().profileId()); }
				}
				if (command.acquisition() != null)
				{
					validateExpectedAcquisitionGoal(lockedGoal, command.goal(), command.acquisition());
					validateExpectedAcquisitionComponent(acquisitionComponent, command.acquisition());
					validateAcquisitionOperationIdentity(command);
				}
				if (!Arrays.equals(_stateCodec.encode(stored), _stateCodec.encode(expected)))
				{
					throw new StateConflict(Status.STATE_CONFLICT);
				}
				if ((levelForExperience(command.progress().experience()) != command.progress().level()) || !expected.retainAutoGetRanks(canonicalAutoGetSkills(expected.identity(), command.progress().level())).equals(command.autoGetSkills()))
				{
					throw new StateConflict(Status.PROGRESSION_CONFLICT);
				}
				_faultInjector.inject(FaultPoint.AFTER_BACKGROUND_LOCK);
				final Canonical canonical = lockCanonical(connection, expected.identity());
				final long restLastAccess = rest || mixedFarm ? requireOfflineLastAccess(connection, expected.identity().characterObjectId()) : 0;
				requireSimulationContext(connection, component, stored, canonical, command);
				_faultInjector.inject(FaultPoint.AFTER_CHARACTER_LOCK);
				final Map<Integer, Integer> skillRows = lockSkills(connection, expected.identity());
				_faultInjector.inject(FaultPoint.AFTER_SKILL_LOCKS);
				if (command.acquisition() != null)
				{
					validateAcquisitionEligibility(command.acquisition(), skillRows);
				}
				final List<ItemRow> itemRows = lockItems(connection, expected.identity().characterObjectId());
				_faultInjector.inject(FaultPoint.AFTER_ITEM_LOCKS);
				Map<String, String> questRows = Map.of();
				if ((command.acquisition() != null) && !command.acquisition().expectedQuestRows().isEmpty())
				{
					questRows = lockQuestRows(connection, expected.identity().characterObjectId(), ((PhantomAcquisitionState.QuestBinding) command.acquisition().expectedState().methodBinding()).questName());
					if (!questRows.equals(command.acquisition().expectedQuestRows()))
					{
						throw new StateConflict(Status.ACQUISITION_CONFLICT);
					}
					_faultInjector.inject(FaultPoint.AFTER_QUEST_LOCKS);
				}
				if (!durableMatches(expected, canonical, itemRows, skillRows))
				{
					throw new StateConflict(Status.CANONICAL_MISMATCH);
				}
				if (rest) { requireHistoricalRestNeed(stored, command, skillRows); }
				if (mixedFarm) { requireHistoricalFarmRecovery(stored, command, skillRows); }
				validateAcquisitionResources(command.acquisition(), itemRows);
				final Set<Integer> mutableItemIds = expandedMutableItemIds(expected.inventory(), command.additionalMutableItemIds());
				final boolean deadIdle = command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_DEAD_IDLE;
				final ItemMutationResult itemMutation = deadIdle || rest ? new ItemMutationResult(itemRows)
					: mutateItems(connection, expected, itemRows, command.itemDeltas(), mutableItemIds, reservedIds, releasedIds, command, component, lockedGoal.component(), catchupComponent, acquisitionComponent);
				final Vitals canonicalVitals = deadIdle ? expected.vitals() : canonicalVitals(command.vitals());
				if (rest)
				{
					try (var statement = prepare(connection, "UPDATE characters SET curHp=?, curMp=? WHERE charId=? AND online=0"))
					{
						statement.setDouble(1, canonicalVitals.currentHp());
						statement.setDouble(2, canonicalVitals.currentMp());
						statement.setInt(3, expected.identity().characterObjectId());
						requireOne(statement.executeUpdate(), "historical recovery vitals");
					}
				}
				else if (!deadIdle)
				{
					mutateProgressAndVitals(connection, expected.identity(), command.progress(), canonicalVitals, command.position());
				}
                if (command.policy() != null && !rest)
                {
                    try (var statement = prepare(connection, "UPDATE characters SET vitality_points = ? WHERE charId = ?"))
                    {
                        statement.setInt(1, command.policy().proposedPolicy().canonicalPoints()); statement.setInt(2, expected.identity().characterObjectId());
                        requireOne(statement.executeUpdate(), "ordinary canonical vitality update");
                    }
                }
				if (!deadIdle && !rest) { mutateAutoGetSkills(connection, expected.identity(), skillRows, expected.autoGetSkills(), command.autoGetSkills()); }
				_faultInjector.inject(FaultPoint.AFTER_CANONICAL_WRITES);
				final InventoryFacts inventoryProjection = new InventoryFacts(mutableItemIds.stream().sorted().toList(), expected.inventory().objects(), expected.inventory().canonicalHash(), expected.inventory().currentLoad(), expected.inventory().maximumLoad(), expected.inventory().usedSlots(), expected.inventory().maximumSlots());
				final InventoryFacts nextInventory = inventoryFacts(itemMutation.rows(), inventoryProjection);
				final Receipt receiptWithoutHash = new Receipt(command.operationKey().digest(), command.operationKey().activityGeneration(), command.operationKey().tickSequence(), "");
				final PhantomBackgroundState ready = expected.after(command.progress(), canonicalVitals, command.position(), nextInventory, command.autoGetSkills(), command.clock(), receiptWithoutHash);
				final String expectedAfterHash = expectedAfterHash(ready);
				final Receipt receipt = new Receipt(receiptWithoutHash.operationKey(), receiptWithoutHash.activityGeneration(), receiptWithoutHash.tickSequence(), expectedAfterHash);
				final PhantomBackgroundState completed = expected.after(command.progress(), canonicalVitals, command.position(), nextInventory, command.autoGetSkills(), command.clock(), receipt);
				final PhantomBackgroundState pending = completed.withState(State.VERIFY_PENDING);
				writeComponent(connection, component, pending);
				if (command.farmSettlement() != null)
				{
					writeFarmSettlement(connection, expected.identity().profileId(), farmSettlementPayload(command, expectedAfterHash));
				}
                if (command.policy() != null && !rest)
                {
                    final var scalar = lockComponent(connection, expected.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE);
                    final var policy = command.policy().proposedPolicy();
                    final var eligibility = policy.canonicalPoints() == 1 ? PhantomNativeContext.Eligibility.SUPPORTED : PhantomNativeContext.Eligibility.VITALITY_REQUIRES_NATIVE;
                    final var restFacts = pending.position().equals(expected.position()) && pending.progress().level() == expected.progress().level()
                        ? command.policy().expectedContext().afterRest() : null;
                    final var next = PhantomNativeContext.completed(expected.identity(), new PhantomNativeContext.Capture(policy.canonicalPoints(), eligibility, policy, restFacts), nextVersion(component), _stateCodec.encode(pending));
                    writeNativeContext(connection, scalar, next);
                }
				_faultInjector.inject(FaultPoint.AFTER_BACKGROUND_STATE_WRITE);
				if (command.catchup() != null)
				{
					writeRawComponent(connection, catchupComponent, expected.identity().profileId(), PhantomBackgroundCatchupState.COMPONENT_TYPE, PhantomBackgroundCatchupState.SCHEMA_VERSION, _catchupCodec.encode(command.catchup().nextState()));
					_faultInjector.inject(FaultPoint.AFTER_CATCHUP_STATE_WRITE);
				}
				PhantomAcquisitionState nextAcquisition = null;
				PhantomGoal nextGoal = null;
				if (command.acquisition() != null)
				{
					final AcquisitionMutation acquisition = command.acquisition();
					final long beforeCount = expected.inventory().itemCount(acquisition.expectedState().targetItemId());
					final long afterCount = nextInventory.itemCount(acquisition.expectedState().targetItemId());
					final var acquisitionReceipt = new org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.Receipt(command.operationKey().digest(), acquisition.expectedState().selectedSource().sourceId(), acquisition.receiptKind(), beforeCount, afterCount, TerminalResult.COMMITTED, acquisition.logicalMinute());
					nextAcquisition = advanceAcquisitionBinding(acquisition.expectedState().observe(afterCount, PhantomAcquisitionState.Status.READY, Phase.NONE, acquisitionReceipt, acquisition.logicalMinute()), nextInventory);
					nextGoal = PhantomAcquisitionGoalSpec.project(lockedGoal.goal(), nextAcquisition.progress(), nextAcquisition.status() == PhantomAcquisitionState.Status.COMPLETED ? PhantomGoalStatus.COMPLETED : PhantomGoalStatus.ACTIVE, nextAcquisition.selectedSource());
					writeRawComponent(connection, lockedGoal.component(), expected.identity().profileId(), PhantomGoalStateStore.COMPONENT_TYPE, PhantomGoalStateStore.COMPONENT_SCHEMA_VERSION, _goalCodec.encode(nextGoal));
					_faultInjector.inject(FaultPoint.AFTER_GOAL_STATE_WRITE);
					writeRawComponent(connection, acquisitionComponent, expected.identity().profileId(), PhantomAcquisitionState.COMPONENT_TYPE, PhantomAcquisitionState.SCHEMA_VERSION, _acquisitionCodec.encode(nextAcquisition));
					_faultInjector.inject(FaultPoint.AFTER_ACQUISITION_STATE_WRITE);
					if (!questRows.isEmpty() && !questRows.equals(lockQuestRows(connection, expected.identity().characterObjectId(), ((PhantomAcquisitionState.QuestBinding) acquisition.expectedState().methodBinding()).questName())))
					{
						throw new StateConflict(Status.ACQUISITION_CONFLICT);
					}
				}
				_faultInjector.inject(FaultPoint.BEFORE_OPERATION_COMMIT);
				if (command.catchup() != null && command.catchup().deadClockAuthority() != null
					&& !command.catchup().deadClockAuthority().generationCurrent().getAsBoolean())
				{ throw new StateConflict(Status.CATCHUP_CONFLICT); }
                if (command.policy() != null) { requirePolicyOwner(command.policy(), expected.identity().characterObjectId()); }
				if ((rest || mixedFarm) && (!restAdmission(command) || requireOfflineLastAccess(connection, expected.identity().characterObjectId()) != restLastAccess))
				{ throw new StateConflict(Status.OFFSCREEN_WAIT); }
				if (command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL
					|| command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_CANCEL)
				{
					// Profile/goal/catchup/canonical rows are still locked. The live World census
					// is bounded to 257 and acquires no global System monitor or JDBC owner.
					if (command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL)
					{
						// Geo reload does not change topology/zone generation. Recompute the same
						// bounded endpoint proof immediately before committing the locked rows.
						final var proof = command.policy().offscreen();
						final var advance = proof.authority().advanceOffscreenTravel(expected, command.goal(), command.operationKey(), proof.elapsedBudgetMillis(), command.policy().expectedContext().afterPolicy());
						if (!advance.mutated() || advance.feeAdena() != 0 || !advance.position().equals(command.position()) || !advance.clock().equals(command.clock()))
						{ throw new StateConflict(Status.OFFSCREEN_WAIT); }
					}
					if (!offscreenAdmission(command) || command.policy().offscreen().authority().topologyGeneration() != command.policy().offscreen().topologyGeneration()
						|| !command.expectedState().hashes().equals(command.policy().offscreen().authority().hashes())) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
				}
				commitAttempted = true;
				commitWithWitness(connection);
				for (int objectId : releasedIds)
				{
					_ids.release(objectId);
				}
				_faultInjector.inject(FaultPoint.AFTER_OPERATION_COMMIT);
				final Result verification = reconcileVerifyPending(expected.identity().profileId(), expected.identity().characterObjectId());
				return verification.status() == PhantomBackgroundTransaction.Status.SUCCESS ? new Result(PhantomBackgroundTransaction.Status.SUCCESS, verification.state(), nextAcquisition, nextGoal) : new Result(PhantomBackgroundTransaction.Status.POST_COMMIT_VERIFICATION_FAILED, pending, nextAcquisition, nextGoal);
			}
			catch (Throwable failure)
			{
				if (!commitAttempted)
				{
					final int suppressedBefore = itemWitnessSuppressedCount(failure);
					rollback(connection, failure);
					itemWitness = rolledBackItemWitness(failure, suppressedBefore);
					for (int objectId : reservedIds)
					{
						_ids.release(objectId);
					}
					recordStateConflict(command, failure);
					return failureResult(failure);
				}
				return new Result(Status.COMMIT_OUTCOME_UNKNOWN, null);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			itemWitness = null;
			if (!commitAttempted)
			{
				for (int objectId : reservedIds)
				{
					_ids.release(objectId);
				}
			}
			return new Result(commitAttempted ? Status.COMMIT_OUTCOME_UNKNOWN : Status.BACKEND_FAILURE, null);
		}
		catch (Error failure) { itemWitness = null; throw failure; }
		finally { publishFirstItemWitness(itemWitness); }
	}

	public Result reconcileVerifyPending(long profileId, int characterObjectId)
	{
		return reconcileVerifyPending(profileId, characterObjectId, null);
	}

	public Result reconcileVerifyPending(long profileId, int characterObjectId, Lease coldLease)
	{
		try (Connection connection = _connections.open(); var commitWitness = CommitWitnessScope.open("reconcileVerifyPending"))
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				final LockedComponent component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final var ownedReceipt = lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE);
				if (ownedReceipt != null)
				{
					final Result resolved = resolveOwnedStore(connection, component, ownedReceipt, profileId, characterObjectId, 0, true, coldLease);
					if (resolved.status() == Status.STATE_ABSENT)
					{
						_faultInjector.inject(FaultPoint.BEFORE_OWNED_FINALIZE_COMMIT);
						if (!exactAbsentLease(coldLease, characterObjectId)) { throw new StateConflict(Status.STATE_CONFLICT); }
					}
					commitWithWitness(connection); return resolved;
				}
				final PhantomBackgroundState pending = decodeState(component);
				if (pending.state() == State.INCONSISTENT)
				{
					throw new StateConflict(Status.INCONSISTENT);
				}
				final Canonical canonical = lockCanonical(connection, pending.identity());
				final Map<Integer, Integer> skills = lockSkills(connection, pending.identity());
				final List<ItemRow> items = lockItems(connection, characterObjectId);
				verifyCompletedPoints(connection, component, pending, canonical);
				final boolean pendingReceiptMatches = (pending.state() != State.VERIFY_PENDING) || pending.receipt().expectedAfterHash().equals(expectedAfterHash(pending));
				if (!durableMatches(pending, canonical, items, skills) || !pendingReceiptMatches)
				{
					final PhantomBackgroundState inconsistent = pending.withState(State.INCONSISTENT);
					writeComponent(connection, component, inconsistent);
					commitWithWitness(connection);
					return new Result(Status.INCONSISTENT, inconsistent);
				}
				if (pending.state() != State.VERIFY_PENDING)
				{
					connection.rollback();
					return new Result(Status.SUCCESS, pending);
				}
				final PhantomBackgroundState promoted = pending.withState(pending.vitals().currentHp() == 0 ? State.DEAD : State.READY);
				witnessCanonical(promoted, canonical, items, skills);
				writeComponent(connection, component, promoted);
				_faultInjector.inject(FaultPoint.BEFORE_VERIFY_COMMIT);
				commitWithWitness(connection);
				return new Result(Status.SUCCESS, promoted);
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return failureResult(failure);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return failureResult(failure);
		}
	}

	public Result load(long profileId)
	{
		try (Connection connection = _connections.open())
		{
			final LockedComponent component = lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE);
			return component == null ? new Result(Status.STATE_ABSENT, null) : new Result(Status.SUCCESS, decodeState(component));
		}
		catch (SQLException | RuntimeException failure)
		{
			return Result.rejected(Status.BACKEND_FAILURE);
		}
	}

	public Result verifyCommittedHistoricalReplay(long profileId, int characterObjectId, PhantomGoal goal, PhantomBackgroundOperationKey operationKey, CatchupMutation catchup)
	{
		Objects.requireNonNull(goal, "goal");
		Objects.requireNonNull(operationKey, "operationKey");
		Objects.requireNonNull(catchup, "catchup");
		if ((operationKey.historical() == null) || (operationKey.profileId() != profileId) || (operationKey.characterObjectId() != characterObjectId) || (operationKey.goalId() != goal.goalId()) || (operationKey.goalRevision() != goal.revision()))
		{
			return Result.rejected(Status.CATCHUP_CONFLICT);
		}
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), characterObjectId);
				lockAndValidateGoal(connection, profileId, goal);
				final LockedComponent catchupComponent = lockComponent(connection, profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
				final LockedComponent component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final PhantomBackgroundState stored = decodeState(component);
				if (!stored.receipt().operationKey().equals(operationKey.digest()))
				{
					connection.rollback();
					return Result.rejected(Status.STALE_OPERATION);
				}
				validateCommittedCatchup(catchupComponent, catchup);
				connection.rollback();
				final Result verification = reconcileVerifyPending(profileId, characterObjectId);
				return verification.status() == Status.SUCCESS ? new Result(Status.IDEMPOTENT, verification.state()) : verification;
			}
			catch (Throwable failure)
			{
				rollback(connection, failure);
				return failureResult(failure);
			}
		}
		catch (SQLException | RuntimeException failure)
		{
			return failureResult(failure);
		}
	}

	private LockedComponent lockAndValidateGoal(Connection connection, long profileId, PhantomGoal expected) throws SQLException
	{
		return lockAndValidateGoal(connection, profileId, expected, true);
	}

	private LockedComponent lockAndValidateGoal(Connection connection, long profileId, PhantomGoal expected, boolean requireActiveGoal) throws SQLException
	{
		final LockedComponent goalComponent = lockComponent(connection, profileId, PhantomGoalStateStore.COMPONENT_TYPE);
		if ((goalComponent == null) || (goalComponent.schemaVersion() != PhantomGoalStateStore.COMPONENT_SCHEMA_VERSION))
		{
			throw new StateConflict(Status.GOAL_STALE);
		}
		final PhantomGoal actual;
		try
		{
			actual = _goalCodec.decode(goalComponent.payload());
		}
		catch (RuntimeException failure)
		{
			throw new StateConflict(Status.GOAL_STALE);
		}
		if ((requireActiveGoal && (actual.status() != PhantomGoalStatus.ACTIVE)) || !Arrays.equals(_goalCodec.encode(expected), _goalCodec.encode(actual)))
		{
			throw new StateConflict(Status.GOAL_STALE);
		}
		return goalComponent;
	}

	private LockedComponent lockRetainedNativeGoal(Connection connection, long profileId, PhantomGoalStateStore.RetainedNativeGoal authority) throws SQLException
	{
		if (authority.lineage().profileId() != profileId) { throw new StateConflict(Status.GOAL_STALE); }
		final var lineage = lockComponent(connection, profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomGoalPublication.NATIVE_ROOT_COMPONENT);
		final var execution = lockComponent(connection, profileId, org.l2jmobius.gameserver.phantoms.decision.PhantomExecutionHandoffStore.COMPONENT_TYPE);
		final var intent = lockComponent(connection, profileId, PhantomGoalStateStore.COMPONENT_TYPE);
		if (!sameComponent(lineage, authority.lineage()) || !sameComponent(execution, authority.execution()) || !sameComponent(intent, authority.intent()))
		{ throw new StateConflict(Status.GOAL_STALE); }
		// Re-run the typed dependency proof after locking the exact rows; no legacy/implicit migration.
		new PhantomGoalStateStore.RetainedNativeGoal(authority.lineage(), authority.execution(), authority.intent());
		return intent == null ? lineage : intent;
	}
	private static boolean sameComponent(LockedComponent actual, org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent expected)
	{
		return actual == null ? expected == null : expected != null && actual.schemaVersion() == expected.componentSchemaVersion()
			&& actual.rowVersion() == expected.rowVersion() && Arrays.equals(actual.payload(), expected.payload());
	}
	private LockedGoal lockAcquisitionGoal(Connection connection, long profileId) throws SQLException
	{
		final LockedComponent component = lockComponent(connection, profileId, PhantomGoalStateStore.COMPONENT_TYPE);
		if ((component == null) || (component.schemaVersion() != PhantomGoalStateStore.COMPONENT_SCHEMA_VERSION))
		{
			throw new StateConflict(Status.GOAL_STALE);
		}
		final PhantomGoal actual;
		try
		{
			actual = _goalCodec.decode(component.payload());
			if (actual.status() == PhantomGoalStatus.ACTIVE)
			{
				PhantomAcquisitionGoalSpec.parse(actual);
			}
			else if (actual.status() == PhantomGoalStatus.COMPLETED)
			{
				PhantomAcquisitionGoalSpec.project(actual, actual.currentAmount(), PhantomGoalStatus.COMPLETED, null);
			}
			else
			{
				throw new IllegalArgumentException("Acquisition Goal is not executable or completed.");
			}
		}
		catch (RuntimeException failure)
		{
			throw new StateConflict(Status.GOAL_STALE);
		}
		return new LockedGoal(component, actual);
	}

	private LockedComponent lockAcquisitionComponent(Connection connection, long profileId) throws SQLException
	{
		final LockedComponent component = lockComponent(connection, profileId, PhantomAcquisitionState.COMPONENT_TYPE);
		if ((component == null) || ((component.schemaVersion() != PhantomAcquisitionState.LEGACY_SCHEMA_VERSION) && (component.schemaVersion() != PhantomAcquisitionState.DISPATCH_SCHEMA_VERSION) && (component.schemaVersion() != PhantomAcquisitionState.SCHEMA_VERSION)))
		{
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
		return component;
	}

	private void validateExpectedCatchupComponent(LockedComponent component, Command command)
	{
		final CatchupMutation mutation = command.catchup();
		final var identity = command.operationKey().historical();
		if ((component == null) || (component.schemaVersion() != PhantomBackgroundCatchupState.SCHEMA_VERSION) || (component.rowVersion() != mutation.expectedRowVersion()) || (identity == null))
		{
			throw new StateConflict(Status.CATCHUP_CONFLICT);
		}
		final PhantomBackgroundCatchupState actual;
		try
		{
			actual = _catchupCodec.decode(component.payload());
		}
		catch (RuntimeException exception)
		{
			throw new StateConflict(Status.CATCHUP_CONFLICT);
		}
		if (!Arrays.equals(_catchupCodec.encode(actual), _catchupCodec.encode(mutation.expectedState())) || !identity.requestId().equals(actual.requestId())
			|| (identity.catchupGeneration() != actual.generation()) || (identity.intervalOrdinal() != mutation.nextState().intervalOrdinal() - 1)
			|| (identity.fromEpochMinute() != mutation.nextState().cursorEpochMinute() - 1)
			|| (identity.nextEpochMinute() != mutation.nextState().cursorEpochMinute()) || !identity.planIdentity().equals(actual.planIdentity()))
		{
			throw new StateConflict(Status.CATCHUP_CONFLICT);
		}
	}

	private void requireNoPendingNativeIntent(Connection connection, long profileId) throws SQLException
	{
		if (lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE) != null)
		{
			throw new StateConflict(Status.NATIVE_INTENT_PENDING);
		}
		for (String type : PhantomHistoricalBackgroundService.NATIVE_INTENT_TYPES)
		{
			final var row = lockComponent(connection, profileId, type);
			if (row != null && PhantomHistoricalBackgroundService.nativeIntentPending(type, row.schemaVersion(), row.payload()))
			{
				throw new StateConflict(Status.NATIVE_INTENT_PENDING);
			}
		}
	}

	private static long requireOfflineLastAccess(Connection connection, int objectId) throws SQLException
	{
		try (var statement = prepare(connection, "SELECT lastAccess FROM characters WHERE charId=? AND online=0 FOR UPDATE"))
		{
			statement.setInt(1, objectId);
			try (var rows = statement.executeQuery())
			{
				if (!rows.next()) { throw new StateConflict(Status.STATE_CONFLICT); }
				return rows.getLong(1);
			}
		}
	}

	private void validateCommittedCatchup(LockedComponent component, CatchupMutation mutation)
	{
		if ((component == null) || (component.schemaVersion() != PhantomBackgroundCatchupState.SCHEMA_VERSION) || (component.rowVersion() != Math.addExact(mutation.expectedRowVersion(), 1)))
		{
			throw new StateConflict(Status.CATCHUP_CONFLICT);
		}
		try
		{
			if (!Arrays.equals(_catchupCodec.encode(_catchupCodec.decode(component.payload())), _catchupCodec.encode(mutation.nextState())))
			{
				throw new StateConflict(Status.CATCHUP_CONFLICT);
			}
		}
		catch (RuntimeException exception)
		{
			if (exception instanceof StateConflict conflict)
			{
				throw conflict;
			}
			throw new StateConflict(Status.CATCHUP_CONFLICT);
		}
	}

	private void validateExpectedAcquisitionGoal(LockedGoal locked, PhantomGoal expected, AcquisitionMutation acquisition)
	{
		if ((locked.component().rowVersion() != acquisition.expectedGoalRowVersion()) || !Arrays.equals(_goalCodec.encode(expected), _goalCodec.encode(locked.goal())) || (locked.goal().goalId() != acquisition.expectedState().goalId()) || (locked.goal().revision() != acquisition.expectedState().goalRevision()))
		{
			throw new StateConflict(Status.GOAL_STALE);
		}
	}

	private void validateExpectedAcquisitionComponent(LockedComponent component, AcquisitionMutation acquisition)
	{
		if (component.rowVersion() != acquisition.expectedStateRowVersion())
		{
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
		try
		{
			final PhantomAcquisitionState actual = _acquisitionCodec.decode(component.payload());
			if (!Arrays.equals(_acquisitionCodec.encode(actual), _acquisitionCodec.encode(acquisition.expectedState())) || (acquisition.expectedState().selectedSource() == null))
			{
				throw new StateConflict(Status.ACQUISITION_CONFLICT);
			}
		}
		catch (RuntimeException failure)
		{
			if (failure instanceof StateConflict conflict)
			{
				throw conflict;
			}
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
	}

	private static void validateAcquisitionOperationIdentity(Command command)
	{
		final var identity = command.operationKey().acquisition();
		final PhantomAcquisitionState state = command.acquisition().expectedState();
		if ((identity == null) || !identity.sourceId().equals(state.selectedSource().sourceId()) || (identity.expectedAcquisitionRowVersion() != command.acquisition().expectedStateRowVersion()) || (identity.targetItemId() != state.targetItemId()) || !identity.catalogHash().equals(state.hashes().catalog()) || !identity.backgroundHash().equals(state.hashes().background()) || !identity.methodBindingHash().equals(bindingHash(state.methodBinding())))
		{
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
		final long expectedResource = state.methodBinding() instanceof PhantomAcquisitionState.ManorBinding manor ? manor.seedCountBeforeDispatch() : state.methodBinding() instanceof PhantomAcquisitionState.QuestBinding quest ? quest.itemCountBeforeKill() : 0;
		if (identity.expectedResourceCount() != expectedResource)
		{
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
	}

	private static String bindingHash(PhantomAcquisitionState.MethodBinding binding)
	{
		try
		{
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Objects.toString(binding, "none").getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException exception)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	private static void validateAcquisitionEligibility(AcquisitionMutation acquisition, Map<Integer, Integer> lockedSkills)
	{
		final PhantomAcquisitionState.Source source = acquisition.expectedState().selectedSource();
		if (source.method() != org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method.SPOIL_SWEEP)
		{
			if (!acquisition.eligibilitySkills().isEmpty())
			{
				throw new StateConflict(Status.PROGRESSION_CONFLICT);
			}
			return;
		}
		final Map<Integer, Integer> expected = Map.of(source.spoilSkillId(), source.spoilSkillLevel(), source.sweepSkillId(), source.sweepSkillLevel());
		if (!expected.equals(acquisition.eligibilitySkills()))
		{
			throw new StateConflict(Status.PROGRESSION_CONFLICT);
		}
		for (var skill : expected.entrySet())
		{
			if (!skill.getValue().equals(lockedSkills.get(skill.getKey())))
			{
				throw new StateConflict(Status.PROGRESSION_CONFLICT);
			}
		}
	}

	private void validateCommittedAcquisition(Connection connection, Command command, LockedGoal lockedGoal, LockedComponent component) throws SQLException
	{
		final AcquisitionMutation acquisition = command.acquisition();
		try
		{
			if ((lockedGoal.component().rowVersion() != Math.addExact(acquisition.expectedGoalRowVersion(), 1)) || (component.rowVersion() != Math.addExact(acquisition.expectedStateRowVersion(), 1)))
			{
				throw new StateConflict(Status.ACQUISITION_CONFLICT);
			}
			final PhantomAcquisitionState expected = acquisition.expectedState();
			final long beforeCount = command.expectedState().inventory().itemCount(expected.targetItemId());
			final long afterCount = Math.addExact(beforeCount, command.itemDeltas().getOrDefault(expected.targetItemId(), 0L));
			final var receipt = new org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionState.Receipt(command.operationKey().digest(), expected.selectedSource().sourceId(), acquisition.receiptKind(), beforeCount, afterCount, TerminalResult.COMMITTED, acquisition.logicalMinute());
			final Map<Integer, Long> resultingCounts = new LinkedHashMap<>();
			resultingCounts.put(expected.targetItemId(), afterCount);
			if (expected.methodBinding() instanceof PhantomAcquisitionState.ManorBinding manor)
			{
				resultingCounts.put(manor.seedItemId(), Math.addExact(manor.seedCountBeforeDispatch(), command.itemDeltas().getOrDefault(manor.seedItemId(), 0L)));
			}
			final PhantomAcquisitionState expectedCommitted = advanceAcquisitionBinding(expected.observe(afterCount, PhantomAcquisitionState.Status.READY, Phase.NONE, receipt, acquisition.logicalMinute()), resultingCounts);
			final PhantomAcquisitionState actual = _acquisitionCodec.decode(component.payload());
			if (!Arrays.equals(_acquisitionCodec.encode(expectedCommitted), _acquisitionCodec.encode(actual)))
			{
				throw new StateConflict(Status.ACQUISITION_CONFLICT);
			}
			final PhantomGoal expectedGoal = PhantomAcquisitionGoalSpec.project(command.goal(), expectedCommitted.progress(), expectedCommitted.status() == PhantomAcquisitionState.Status.COMPLETED ? PhantomGoalStatus.COMPLETED : PhantomGoalStatus.ACTIVE, expectedCommitted.selectedSource());
			if (!Arrays.equals(_goalCodec.encode(expectedGoal), _goalCodec.encode(lockedGoal.goal())))
			{
				throw new StateConflict(Status.GOAL_STALE);
			}
			if (!acquisition.expectedQuestRows().isEmpty() && !acquisition.expectedQuestRows().equals(lockQuestRows(connection, command.expectedState().identity().characterObjectId(), ((PhantomAcquisitionState.QuestBinding) expected.methodBinding()).questName())))
			{
				throw new StateConflict(Status.ACQUISITION_CONFLICT);
			}
		}
		catch (RuntimeException failure)
		{
			if (failure instanceof StateConflict conflict)
			{
				throw conflict;
			}
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
	}

	private static PhantomAcquisitionState advanceAcquisitionBinding(PhantomAcquisitionState state, InventoryFacts inventory)
	{
		final Map<Integer, Long> counts = new LinkedHashMap<>();
		counts.put(state.targetItemId(), inventory.itemCount(state.targetItemId()));
		if (state.methodBinding() instanceof PhantomAcquisitionState.ManorBinding manor)
		{
			counts.put(manor.seedItemId(), inventory.itemCount(manor.seedItemId()));
		}
		return advanceAcquisitionBinding(state, counts);
	}

	private static PhantomAcquisitionState advanceAcquisitionBinding(PhantomAcquisitionState state, Map<Integer, Long> counts)
	{
		if (state.methodBinding() instanceof PhantomAcquisitionState.ManorBinding manor)
		{
			return state.withMethodBinding(new PhantomAcquisitionState.ManorBinding(manor.castleId(), manor.seedItemId(), manor.cropItemId(), manor.matureItemId(), manor.reward1ItemId(), manor.reward2ItemId(), manor.seedLevel(), manor.alternative(), manor.rawSeedLimit(), manor.rawCropLimit(), 0, 0, counts.getOrDefault(manor.seedItemId(), 0L), counts.getOrDefault(manor.cropItemId(), state.lastObservedCount()), manor.authorityHash()));
		}
		if (state.methodBinding() instanceof PhantomAcquisitionState.QuestBinding quest)
		{
			final long count = counts.getOrDefault(quest.questItemId(), state.lastObservedCount());
			if (count > quest.itemCap())
			{
				throw new StateConflict(Status.ACQUISITION_CONFLICT);
			}
			final long bindingCount = count == quest.itemCap() ? quest.itemCountBeforeKill() : count;
			PhantomAcquisitionState advanced = state.withMethodBinding(new PhantomAcquisitionState.QuestBinding(quest.ruleId(), quest.ruleHash(), quest.questId(), quest.questName(), quest.scriptHash(), quest.expectedState(), quest.expectedCond(), quest.questItemId(), quest.itemCap(), quest.targetNpcId(), bindingCount, 0, quest.authorityHash()));
			if ((count == quest.itemCap()) && (advanced.status() != PhantomAcquisitionState.Status.COMPLETED))
			{
				advanced = advanced.failSource("quest.item_cap", state.logicalMinute());
			}
			return advanced;
		}
		return state;
	}

	private static void validateAcquisitionResources(AcquisitionMutation acquisition, List<ItemRow> itemRows)
	{
		if ((acquisition == null) || !(acquisition.expectedState().methodBinding() instanceof PhantomAcquisitionState.ManorBinding manor))
		{
			return;
		}
		final long count = itemRows.stream().filter(row -> (row.location() == ItemLocation.INVENTORY) && (row.itemId() == manor.seedItemId())).mapToLong(ItemRow::count).sum();
		if ((count != manor.seedCountBeforeDispatch()) || (count <= 0))
		{
			throw new StateConflict(Status.ITEM_EXPECTED_COUNT_STALE);
		}
	}

	private Map<String, String> lockQuestRows(Connection connection, int characterObjectId, String questName) throws SQLException
	{
		final Map<String, String> rows = new LinkedHashMap<>();
		try (PreparedStatement statement = prepare(connection, LOCK_QUEST_ROWS))
		{
			statement.setInt(1, characterObjectId);
			statement.setString(2, questName);
			try (ResultSet result = statement.executeQuery())
			{
				while (result.next())
				{
					if ((rows.size() >= 6) || (rows.putIfAbsent(result.getString("var"), result.getString("value")) != null))
					{
						throw new StateConflict(Status.ACQUISITION_CONFLICT);
					}
				}
			}
		}
		return Map.copyOf(rows);
	}

	private Status operationIdentityStatus(PhantomBackgroundState stored, Command command)
	{
		if (stored.state() == State.INCONSISTENT)
		{
			return Status.INCONSISTENT;
		}
		final String digest = command.operationKey().digest();
		if (stored.receipt().operationKey().equals(digest))
		{
			return Status.IDEMPOTENT;
		}
		final boolean historicalDeadIdle = (stored.state() == State.DEAD) && (command.operationKey().historical() != null) && (command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_DEAD_IDLE);
		if ((stored.state() != State.READY) && !historicalDeadIdle)
		{
			return Status.STATE_CONFLICT;
		}
		if ((command.operationKey().historical() == null) && ((stored.receipt().activityGeneration() > command.operationKey().activityGeneration()) || ((stored.receipt().activityGeneration() == command.operationKey().activityGeneration()) && (stored.receipt().tickSequence() >= command.operationKey().tickSequence()))))
		{
			return Status.STALE_OPERATION;
		}
		if (!stored.hashes().equals(command.operationKey().hashes()))
		{
			return Status.HASH_STALE;
		}
		return Status.SUCCESS;
	}

	private Canonical lockCanonical(Connection connection, Identity identity) throws SQLException
	{
		return lockCanonical(connection, identity, false);
	}

	private Canonical lockCanonical(Connection connection, Identity identity, boolean allowRawDead) throws SQLException
	{
		// Profile serializes this row; take scalar before character/subclass locks on every path.
		lockComponent(connection, identity.profileId(), PhantomNativeContext.COMPONENT_TYPE);
		final CharacterRow character = lockCharacter(connection, identity.characterObjectId(), allowRawDead && identity.classIndex() == 0);
		if (character == null)
		{
			throw new StateConflict(Status.CANONICAL_MISMATCH);
		}
		if (identity.classIndex() == 0)
		{
			if (character.classId() != identity.activeClassId())
			{
				throw new StateConflict(Status.CANONICAL_MISMATCH);
			}
			if (character.raceOrdinal() != identity.raceOrdinal())
			{
				throw new StateConflict(Status.CANONICAL_MISMATCH);
			}
			return new Canonical(character.level(), character.experience(), character.skillPoints(), character.experienceBeforeDeath(), character.vitals(), character.position(), character.classId(), character.raceOrdinal(), character.vitalityPoints(), character.rawDeadVitals());
		}
		final SubclassRow subclass = lockSubclass(connection, identity.characterObjectId(), identity.classIndex());
		if ((subclass == null) || (subclass.classId() != identity.activeClassId()))
		{
			throw new StateConflict(Status.CANONICAL_MISMATCH);
		}
		if (character.raceOrdinal() != identity.raceOrdinal())
		{
			throw new StateConflict(Status.CANONICAL_MISMATCH);
		}
		return new Canonical(subclass.level(), subclass.experience(), subclass.skillPoints(), character.experienceBeforeDeath(), character.vitals(), character.position(), subclass.classId(), character.raceOrdinal(), character.vitalityPoints());
	}

	private CharacterRow lockCharacter(Connection connection, int characterObjectId) throws SQLException
	{
		return lockCharacter(connection, characterObjectId, false);
	}

	private CharacterRow lockCharacter(Connection connection, int characterObjectId, boolean allowRawDead) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, LOCK_CHARACTER))
		{
			statement.setInt(1, characterObjectId);
			try (ResultSet result = statement.executeQuery())
			{
				if (!result.next())
				{
					return null;
				}
				final RawDeadVitals raw = allowRawDead && result.getDouble("curHp") == 0 && result.getDouble("maxMp") > 0 && result.getDouble("curMp") > result.getDouble("maxMp")
					? new RawDeadVitals(result.getDouble("curMp"), result.getDouble("curCp")) : null;
				final Vitals vitals = new Vitals(result.getDouble("curHp"), result.getDouble("maxHp"), raw == null ? result.getDouble("curMp") : Math.min(raw.currentMp(), result.getDouble("maxMp")), result.getDouble("maxMp"), raw == null ? result.getDouble("curCp") : Math.min(raw.currentCp(), result.getDouble("maxCp")), result.getDouble("maxCp"));
				final Position position = new Position(0, result.getInt("x"), result.getInt("y"), result.getInt("z"), result.getInt("heading"), "pending");
				final int vitalityPoints = result.getInt("vitality_points");
				if (result.wasNull() || (vitalityPoints < 0) || (vitalityPoints > 20000)) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				PhantomNativeContext.validatePoints(vitalityPoints);
				final CharacterRow row = new CharacterRow(result.getInt("level"), result.getLong("exp"), result.getLong("sp"), result.getLong("expBeforeDeath"), vitals, position, result.getInt("classid"), result.getInt("race"), vitalityPoints, raw);
				if (result.next())
				{
					throw new SQLException("Duplicate character row.");
				}
				return row;
			}
		}
	}

	private SubclassRow lockSubclass(Connection connection, int characterObjectId, int classIndex) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, LOCK_SUBCLASS))
		{
			statement.setInt(1, characterObjectId);
			statement.setInt(2, classIndex);
			try (ResultSet result = statement.executeQuery())
			{
				if (!result.next())
				{
					return null;
				}
				final SubclassRow row = new SubclassRow(result.getInt("level"), result.getLong("exp"), result.getLong("sp"), result.getInt("class_id"));
				if (result.next())
				{
					throw new SQLException("Duplicate subclass row.");
				}
				return row;
			}
		}
	}

	private Map<Integer, Integer> lockSkills(Connection connection, Identity identity) throws SQLException
	{
		final Map<Integer, Integer> result = new LinkedHashMap<>();
		try (PreparedStatement statement = prepare(connection, LOCK_SKILLS))
		{
			statement.setInt(1, identity.characterObjectId());
			statement.setInt(2, identity.classIndex());
			try (ResultSet rows = statement.executeQuery())
			{
				while (rows.next())
				{
					if (result.put(rows.getInt("skill_id"), rows.getInt("skill_level")) != null)
					{
						throw new SQLException("Duplicate character skill row.");
					}
				}
			}
		}
		return result;
	}

	private int lockExactSkill(Connection connection, Identity identity, int skillId) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, LOCK_SKILL_EXACT))
		{
			statement.setInt(1, identity.characterObjectId());
			statement.setInt(2, identity.classIndex());
			statement.setInt(3, skillId);
			try (ResultSet rows = statement.executeQuery())
			{
				if (!rows.next())
				{
					return 0;
				}
				final int level = rows.getInt(1);
				if (rows.next())
				{
					throw new SQLException("Duplicate exact character skill row.");
				}
				return level;
			}
		}
	}

	private List<ItemRow> lockItems(Connection connection, int characterObjectId) throws SQLException
	{
		final List<ItemRow> result = new ArrayList<>();
		try (PreparedStatement statement = prepare(connection, LOCK_ITEMS))
		{
			statement.setInt(1, characterObjectId);
			try (ResultSet rows = statement.executeQuery())
			{
				while (rows.next())
				{
					final String location = rows.getString("loc");
					result.add(new ItemRow(rows.getInt("object_id"), rows.getInt("item_id"), rows.getLong("count"), ItemLocation.valueOf(location)));
				}
			}
		}
		return result;
	}

	private ItemMutationResult mutateItems(Connection connection, PhantomBackgroundState expected, List<ItemRow> lockedRows, Map<Integer, Long> deltas, Set<Integer> mutableItemIds, List<Integer> reservedIds, List<Integer> releasedIds, Command command, LockedComponent backgroundComponent, LockedComponent goalComponent, LockedComponent catchupComponent, LockedComponent acquisitionComponent) throws SQLException
	{
		if (deltas.size() > PhantomBackgroundModel.MAX_CHANGED_ITEM_OBJECTS)
		{
			throw new StateConflict(Status.ITEM_LIMIT);
		}
		final List<ItemRow> rows = new ArrayList<>(lockedRows);
		int changedObjects = 0;
		int newNonStackable = 0;
		for (Map.Entry<Integer, Long> mutation : deltas.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList())
		{
			final int itemId = mutation.getKey();
			long delta = mutation.getValue();
			if (delta == 0)
			{
				continue;
			}
			if (!mutableItemIds.contains(itemId))
			{
				throw mutationItemConflict("NON_MUTABLE_ID", command, lockedRows, mutableItemIds, itemId, delta, "NOT_APPLICABLE", backgroundComponent, goalComponent, catchupComponent, acquisitionComponent);
			}
			final ItemTemplate template = ItemData.getInstance().getTemplate(itemId);
			if ((template == null) || (template.getTime() != -1))
			{
				throw new StateConflict(Status.UNSUPPORTED_ITEM);
			}
			if (delta < 0)
			{
				long remaining = -delta;
				for (int index = 0; (index < rows.size()) && (remaining > 0); index++)
				{
					final ItemRow row = rows.get(index);
					if ((row.itemId() != itemId) || (row.location() != ItemLocation.INVENTORY))
					{
						continue;
					}
					final long consumed = Math.min(remaining, row.count());
					final long nextCount = row.count() - consumed;
					if (nextCount == 0)
					{
						deleteItem(connection, expected.identity().characterObjectId(), row);
						rows.remove(index--);
						releasedIds.add(row.objectId());
					}
					else
					{
						updateItem(connection, expected.identity().characterObjectId(), row, nextCount);
						rows.set(index, row.withCount(nextCount));
					}
					remaining -= consumed;
					changedObjects++;
				}
				if (remaining != 0)
				{
					throw mutationItemConflict("INVENTORY_UNDERFLOW", command, lockedRows, mutableItemIds, itemId, mutation.getValue(), Long.toString(remaining), backgroundComponent, goalComponent, catchupComponent, acquisitionComponent);
				}
			}
			else if (template.isStackable())
			{
				final ItemRow stack = rows.stream().filter(row -> (row.itemId() == itemId) && (row.location() == ItemLocation.INVENTORY)).min(Comparator.comparingInt(ItemRow::objectId)).orElse(null);
				if (stack != null)
				{
					final long nextCount = Math.addExact(stack.count(), delta);
					updateItem(connection, expected.identity().characterObjectId(), stack, nextCount);
					rows.set(rows.indexOf(stack), stack.withCount(nextCount));
					changedObjects++;
				}
				else
				{
					final int objectId = reserveId(reservedIds);
					insertItem(connection, expected.identity().characterObjectId(), objectId, itemId, delta, template.getDuration());
					rows.add(new ItemRow(objectId, itemId, delta, ItemLocation.INVENTORY));
					changedObjects++;
				}
			}
			else
			{
				if (delta > (PhantomBackgroundModel.MAX_NEW_NON_STACKABLE_OBJECTS - newNonStackable))
				{
					throw new StateConflict(Status.ITEM_LIMIT);
				}
				for (long index = 0; index < delta; index++)
				{
					final int objectId = reserveId(reservedIds);
					insertItem(connection, expected.identity().characterObjectId(), objectId, itemId, 1, template.getDuration());
					rows.add(new ItemRow(objectId, itemId, 1, ItemLocation.INVENTORY));
					newNonStackable++;
					changedObjects++;
				}
			}
			if (changedObjects > PhantomBackgroundModel.MAX_CHANGED_ITEM_OBJECTS)
			{
				throw new StateConflict(Status.ITEM_LIMIT);
			}
		}
		rows.sort(Comparator.comparingInt(ItemRow::objectId));
		return new ItemMutationResult(List.copyOf(rows));
	}

	private static Set<Integer> expandedMutableItemIds(InventoryFacts inventory, List<Integer> additions)
	{
		final java.util.TreeSet<Integer> result = new java.util.TreeSet<>(inventory.mutableItemIds());
		result.addAll(additions);
		if ((result.size() > PhantomBackgroundState.MAX_MUTABLE_ITEM_IDS) || result.stream().anyMatch(itemId -> itemId <= 0))
		{
			throw new StateConflict(Status.ITEM_LIMIT);
		}
		return Set.copyOf(result);
	}

	private void mutateProgressAndVitals(Connection connection, Identity identity, Progress progress, Vitals vitals, Position position) throws SQLException
	{
		if (position.instanceId() != 0)
		{
			throw new StateConflict(Status.UNSUPPORTED_INSTANCE);
		}
		if (identity.classIndex() == 0)
		{
			try (PreparedStatement statement = prepare(connection, UPDATE_MAIN))
			{
				statement.setInt(1, progress.level());
				statement.setLong(2, progress.experience());
				statement.setLong(3, progress.experienceBeforeDeath());
				statement.setLong(4, progress.skillPoints());
				statement.setDouble(5, vitals.currentHp());
				statement.setDouble(6, vitals.currentMp());
				statement.setDouble(7, vitals.currentCp());
				statement.setInt(8, position.x());
				statement.setInt(9, position.y());
				statement.setInt(10, position.z());
				statement.setInt(11, position.heading());
				statement.setInt(12, identity.characterObjectId());
				requireOne(statement.executeUpdate(), "main character update");
			}
		}
		else
		{
			try (PreparedStatement statement = prepare(connection, UPDATE_SUBCLASS))
			{
				statement.setInt(1, progress.level());
				statement.setLong(2, progress.experience());
				statement.setLong(3, progress.skillPoints());
				statement.setInt(4, identity.characterObjectId());
				statement.setInt(5, identity.classIndex());
				requireOne(statement.executeUpdate(), "subclass update");
			}
			try (PreparedStatement statement = prepare(connection, "UPDATE characters SET expBeforeDeath = ?, curHp = ?, curMp = ?, curCp = ?, x = ?, y = ?, z = ?, heading = ? WHERE charId = ?"))
			{
				statement.setLong(1, progress.experienceBeforeDeath());
				statement.setDouble(2, vitals.currentHp());
				statement.setDouble(3, vitals.currentMp());
				statement.setDouble(4, vitals.currentCp());
				statement.setInt(5, position.x());
				statement.setInt(6, position.y());
				statement.setInt(7, position.z());
				statement.setInt(8, position.heading());
				statement.setInt(9, identity.characterObjectId());
				requireOne(statement.executeUpdate(), "subclass character vitals update");
			}
		}
	}

	private void mutateAutoGetSkills(Connection connection, Identity identity, Map<Integer, Integer> current, List<AutoGetSkill> prior, List<AutoGetSkill> desired) throws SQLException
	{
		final Map<Integer, Integer> wanted = new LinkedHashMap<>();
		for (AutoGetSkill skill : desired)
		{
			wanted.put(skill.skillId(), skill.skillLevel());
		}
		for (AutoGetSkill skill : desired)
		{
			final Integer oldLevel = current.get(skill.skillId());
			if (oldLevel == null)
			{
				try (PreparedStatement statement = prepare(connection, INSERT_SKILL))
				{
					statement.setInt(1, identity.characterObjectId());
					statement.setInt(2, skill.skillId());
					statement.setInt(3, skill.skillLevel());
					statement.setInt(4, identity.classIndex());
					requireOne(statement.executeUpdate(), "auto-get skill insert");
				}
			}
			else if (oldLevel < skill.skillLevel())
			{
				try (PreparedStatement statement = prepare(connection, UPDATE_SKILL))
				{
					statement.setInt(1, skill.skillLevel());
					statement.setInt(2, identity.characterObjectId());
					statement.setInt(3, skill.skillId());
					statement.setInt(4, identity.classIndex());
					statement.setInt(5, oldLevel);
					requireOne(statement.executeUpdate(), "auto-get skill update");
				}
			}
		}
		for (AutoGetSkill oldSkill : prior)
		{
			if (wanted.containsKey(oldSkill.skillId()))
			{
				continue;
			}
			if (!Integer.valueOf(oldSkill.skillLevel()).equals(current.get(oldSkill.skillId())))
			{
				throw new StateConflict(Status.CANONICAL_MISMATCH);
			}
			try (PreparedStatement statement = prepare(connection, DELETE_SKILL))
			{
				statement.setInt(1, identity.characterObjectId());
				statement.setInt(2, oldSkill.skillId());
				statement.setInt(3, identity.classIndex());
				statement.setInt(4, oldSkill.skillLevel());
				requireOne(statement.executeUpdate(), "auto-get skill delete");
			}
		}
	}

	private PhantomBackgroundState capturedState(PhantomBackgroundState template, Canonical canonical, List<ItemRow> rows, Map<Integer, Integer> skills, PhantomBackgroundState previous)
	{
		return capturedState(template, canonical, rows, skills, previous, false);
	}

	private PhantomBackgroundState capturedState(PhantomBackgroundState template, Canonical canonical, List<ItemRow> rows, Map<Integer, Integer> skills, PhantomBackgroundState previous, boolean initialNativeCorpse)
	{
		final Position position = new Position(0, canonical.position().x(), canonical.position().y(), canonical.position().z(), canonical.position().heading(), template.position().committedAnchorId());
		final Progress progress = new Progress(canonical.level(), canonical.experience(), canonical.skillPoints(), canonical.experienceBeforeDeath());
		final InventoryFacts inventory = inventoryFacts(rows, template.inventory());
		final List<AutoGetSkill> floor = canonicalAutoGetSkills(template.identity(), canonical.level());
		List<AutoGetSkill> autoSkills = previous != null && previous.identity().equals(template.identity()) ? previous.retainAutoGetRanks(floor) : floor;
		if (previous == null && initialNativeCorpse && progress.experienceBeforeDeath() > progress.experience() && levelForExperience(progress.experience()) == progress.level() && levelForExperience(progress.experienceBeforeDeath()) == progress.level() + 1)
		{
			final Map<Integer, Integer> observed = new HashMap<>();
			for (var skill : floor) { final int rank = skills.getOrDefault(skill.skillId(), 0); if (rank > 0 && SkillData.getInstance().getSkill(skill.skillId(), rank) != null) { observed.put(skill.skillId(), rank); } }
			autoSkills = PhantomBackgroundState.retainObservedAutoGetRanks(floor, canonicalAutoGetSkills(template.identity(), progress.level() + 1), observed);
		}
		if (!autoSkills.equals(template.autoGetSkills()))
		{
			throw new StateConflict(Status.PROGRESSION_CONFLICT);
		}
		if (!skillsCoverAutoGet(template.identity(), canonical.level(), autoSkills, skills)) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
		final State state = canonical.vitals().currentHp() == 0 ? State.DEAD : State.READY;
		return new PhantomBackgroundState(state, template.identity(), progress, canonical.vitals(), position, template.combat(), template.loadout(), inventory, autoSkills, template.clock(), template.receipt(), template.hashes());
	}

	private static int levelForExperience(long experience)
	{
		final ExperienceData data = ExperienceData.getInstance();
		int low = 1;
		int high = Byte.toUnsignedInt(data.getMaxLevel());
		while (low < high)
		{
			final int middle = (low + high + 1) >>> 1;
			if (data.getExpForLevel(middle) <= experience)
			{
				low = middle;
			}
			else
			{
				high = middle - 1;
			}
		}
		return low;
	}

	private static List<AutoGetSkill> canonicalAutoGetSkills(Identity identity, int level)
	{
		final PlayerClass playerClass = PlayerClass.getPlayerClass(identity.activeClassId());
		if ((playerClass == null) || (identity.raceOrdinal() >= Race.values().length))
		{
			throw new StateConflict(Status.PROGRESSION_CONFLICT);
		}
		final Race race = Race.values()[identity.raceOrdinal()];
		final Map<Integer, Integer> levels = new HashMap<>();
		for (SkillLearn skill : SkillTreeData.getInstance().getCompleteClassSkillTree(playerClass).values())
		{
			if (skill.isAutoGet() && (skill.getGetLevel() <= level) && (skill.getRaces().isEmpty() || skill.getRaces().contains(race)))
			{
				levels.merge(skill.getSkillId(), skill.getSkillLevel(), Math::max);
			}
		}
		return levels.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> new AutoGetSkill(entry.getKey(), entry.getValue())).toList();
	}

	private boolean durableMatches(PhantomBackgroundState state, Canonical canonical, List<ItemRow> rows, Map<Integer, Integer> skills)
	{
		return durableMatches(state, canonical, rows, skills, false);
	}

	private boolean durableMatches(PhantomBackgroundState state, Canonical canonical, List<ItemRow> rows, Map<Integer, Integer> skills,
		boolean historicalItemWeights)
	{
		if (canonical.rawDeadVitals() != null) { return false; }
		if ((canonical.level() != state.progress().level()) || (canonical.experience() != state.progress().experience()) || (canonical.skillPoints() != state.progress().skillPoints()) || (canonical.experienceBeforeDeath() != state.progress().experienceBeforeDeath()) || !vitalsEqual(canonical.vitals(), state.vitals()) || (canonical.position().x() != state.position().x()) || (canonical.position().y() != state.position().y()) || (canonical.position().z() != state.position().z()) || (canonical.position().heading() != state.position().heading()) || (canonical.classId() != state.identity().activeClassId()) || (canonical.raceOrdinal() != state.identity().raceOrdinal()))
		{
			return false;
		}
		final var previous = state.inventory();
		final var inventory = inventoryFacts(rows, previous);
		// The old projection used its own catalog's weights. The canonical items must still agree.
		final boolean sameItems = historicalItemWeights
			? inventory.canonicalHash().equals(previous.canonicalHash()) && inventory.objects().equals(previous.objects())
				&& inventory.usedSlots() == previous.usedSlots()
			: inventory.equals(previous);
		if (!sameItems)
		{
			return false;
		}
		return skillsMatch(state, skills);
	}

	private static boolean runtimeProjectionMatches(PhantomBackgroundState runtime, PhantomBackgroundState durable)
	{
		return runtime.identity().equals(durable.identity()) && runtime.progress().equals(durable.progress()) && vitalsEqual(canonicalVitals(runtime.vitals()), durable.vitals()) && (runtime.position().instanceId() == durable.position().instanceId()) && (runtime.position().x() == durable.position().x()) && (runtime.position().y() == durable.position().y()) && (runtime.position().z() == durable.position().z()) && (runtime.position().heading() == durable.position().heading());
	}

	private static boolean vitalsEqual(Vitals left, Vitals right)
	{
		return close(left.currentHp(), right.currentHp()) && close(left.maximumHp(), right.maximumHp()) && close(left.currentMp(), right.currentMp()) && close(left.maximumMp(), right.maximumMp()) && close(left.currentCp(), right.currentCp()) && close(left.maximumCp(), right.maximumCp());
	}

	private static Vitals canonicalVitals(Vitals vitals)
	{
		return new Vitals(Math.min(vitals.maximumHp(), Math.round(vitals.currentHp())), vitals.maximumHp(), Math.min(vitals.maximumMp(), Math.round(vitals.currentMp())), vitals.maximumMp(), Math.min(vitals.maximumCp(), Math.round(vitals.currentCp())), vitals.maximumCp());
	}

	private static boolean close(double left, double right)
	{
		return Math.abs(left - right) <= 0.000001d;
	}

	private InventoryFacts inventoryFacts(List<ItemRow> rows, InventoryFacts projection)
	{
		long load = 0;
		int usedSlots = 0;
		for (ItemRow row : rows)
		{
			final ItemTemplate template = ItemData.getInstance().getTemplate(row.itemId());
			if (template == null)
			{
				throw new StateConflict(Status.UNSUPPORTED_ITEM);
			}
			load = Math.addExact(load, Math.multiplyExact(row.count(), template.getWeight()));
			if (row.location() == ItemLocation.INVENTORY)
			{
				usedSlots++;
			}
		}
		final Set<Integer> mutableItemIds = Set.copyOf(projection.mutableItemIds());
		final Set<Integer> paperdollProofs = projection.objects().stream().filter(object -> object.location() == ItemLocation.PAPERDOLL).map(ItemObject::objectId).collect(java.util.stream.Collectors.toUnmodifiableSet());
		final List<ItemObject> tracked = itemObjects(rows).stream().filter(object -> ((object.location() == ItemLocation.INVENTORY) && mutableItemIds.contains(object.itemId())) || ((object.location() == ItemLocation.PAPERDOLL) && paperdollProofs.contains(object.objectId()))).toList();
		final String canonicalHash = PhantomBackgroundInventoryHash.compute(rows.stream().map(row -> new PhantomBackgroundInventoryHash.CanonicalItem(row.objectId(), row.itemId(), row.count(), row.location())).toList());
		return new InventoryFacts(projection.mutableItemIds(), tracked, canonicalHash, load, projection.maximumLoad(), usedSlots, projection.maximumSlots());
	}

	private List<ItemObject> itemObjects(List<ItemRow> rows)
	{
		final List<ItemObject> result = new ArrayList<>(rows.size());
		for (ItemRow row : rows)
		{
			final ItemTemplate template = ItemData.getInstance().getTemplate(row.itemId());
			if (template == null)
			{
				throw new StateConflict(Status.UNSUPPORTED_ITEM);
			}
			result.add(new ItemObject(row.objectId(), row.itemId(), row.count(), template.isStackable(), row.location()));
		}
		return List.copyOf(result);
	}

	/** Read-only canonical receipt hash; computing it never authorizes a mutation. */
	public static String expectedAfterHash(PhantomBackgroundState state)
	{
		try
		{
			final MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update(Integer.toString(PhantomBackgroundState.MODEL_VERSION).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Long.toString(state.identity().profileId()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Integer.toString(state.identity().characterObjectId()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Integer.toString(state.identity().classIndex()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Integer.toString(state.identity().activeClassId()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Integer.toString(state.identity().raceOrdinal()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Integer.toString(state.progress().level()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Long.toString(state.progress().experience()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Long.toString(state.progress().skillPoints()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			digest.update(Long.toString(state.progress().experienceBeforeDeath()).getBytes(StandardCharsets.US_ASCII));
			digest.update((byte) 0);
			for (double value : List.of(state.vitals().currentHp(), state.vitals().maximumHp(), state.vitals().currentMp(), state.vitals().maximumMp(), state.vitals().currentCp(), state.vitals().maximumCp()))
			{
				digest.update(Long.toString(Double.doubleToLongBits(value)).getBytes(StandardCharsets.US_ASCII));
				digest.update((byte) 0);
			}
			for (int value : List.of(state.position().instanceId(), state.position().x(), state.position().y(), state.position().z(), state.position().heading()))
			{
				digest.update(Integer.toString(value).getBytes(StandardCharsets.US_ASCII));
				digest.update((byte) 0);
			}
			digest.update(state.position().committedAnchorId().getBytes(StandardCharsets.UTF_8));
			digest.update((byte) 0);
			for (ItemObject object : state.inventory().objects())
			{
				digest.update((object.objectId() + ":" + object.itemId() + ":" + object.count() + ":" + object.location()).getBytes(StandardCharsets.US_ASCII));
				digest.update((byte) 0);
			}
			for (AutoGetSkill skill : state.autoGetSkills())
			{
				digest.update((skill.skillId() + ":" + skill.skillLevel()).getBytes(StandardCharsets.US_ASCII));
				digest.update((byte) 0);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException exception)
		{
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	/** A lower watermark of already settled per-profile work, never a second reward/interval owner. */
	public static java.util.OptionalLong committedHistoricalFarmMinute(org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef source,
		PhantomBackgroundState state, PhantomGoal goal, PhantomBackgroundCatchupState catchup)
	{
		if (state == null || goal == null || catchup == null || source == null || state.state() != State.READY
			|| state.position().instanceId() != 0 || state.clock().residualTravelMillis() != 0 || catchup.intervalOrdinal() < 1 || catchup.cursorEpochMinute() < 1
			|| catchup.status() != PhantomBackgroundCatchupState.Status.RUNNING && catchup.status() != PhantomBackgroundCatchupState.Status.COMPLETE
			|| goal.goalId() != catchup.goalId() || goal.revision() != catchup.goalRevision() || catchup.modelVersion() != PhantomBackgroundState.MODEL_VERSION
			|| !state.hashes().equals(catchup.authorityHashes()) || state.receipt().activityGeneration() != 0 || state.receipt().tickSequence() != 0
			|| state.receipt().expectedAfterHash().isEmpty() || !state.receipt().expectedAfterHash().equals(expectedAfterHash(state))) { return java.util.OptionalLong.empty(); }
		try
		{
			final var spec = PhantomBackgroundGoalSpec.parse(goal);
			if (!goal.validSources().contains(source) || !source.key().equals(spec.npcId() + "@" + spec.anchorId())
				|| !spec.anchorId().equals(state.position().committedAnchorId())
				|| !new org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef("profile", Long.toString(state.identity().profileId())).equals(goal.subject())) { return java.util.OptionalLong.empty(); }
			final var history = new PhantomBackgroundOperationKey.HistoricalIdentity(catchup.requestId(), catchup.generation(), catchup.intervalOrdinal() - 1,
				catchup.cursorEpochMinute() - 1, catchup.cursorEpochMinute(), catchup.planIdentity());
			final var key = new PhantomBackgroundOperationKey(state.identity().profileId(), state.identity().characterObjectId(), goal.goalId(), goal.revision(), 0, 0,
				PhantomBackgroundOperationKey.ActionKind.HISTORICAL_FARM, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, state.hashes(), null, history);
			return key.digest().equals(state.receipt().operationKey()) ? java.util.OptionalLong.of(catchup.cursorEpochMinute()) : java.util.OptionalLong.empty();
		}
		catch (IllegalArgumentException invalid) { return java.util.OptionalLong.empty(); }
	}

	private Integer lockProfile(Connection connection, long profileId) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, LOCK_PROFILE))
		{
			statement.setLong(1, profileId);
			try (ResultSet result = statement.executeQuery())
			{
				if (!result.next())
				{
					return null;
				}
				final int value = result.getInt(1);
				final Integer characterObjectId = result.wasNull() ? null : value;
				if (result.next())
				{
					throw new SQLException("Duplicate Phantom profile row.");
				}
				return characterObjectId;
			}
		}
	}

	private LockedComponent lockComponent(Connection connection, long profileId, String componentType) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, LOCK_COMPONENT))
		{
			statement.setLong(1, profileId);
			statement.setString(2, componentType);
			try (ResultSet result = statement.executeQuery())
			{
				if (!result.next())
				{
					return null;
				}
				final LockedComponent component = new LockedComponent(result.getInt("component_schema_version"), result.getLong("row_version"), result.getBytes("payload"));
				if (result.next())
				{
					throw new SQLException("Duplicate Phantom component row.");
				}
				return component;
			}
		}
	}

	private PhantomBackgroundState decodeState(LockedComponent component)
	{
		if ((component.schemaVersion() != PhantomBackgroundState.SCHEMA_VERSION) && (component.schemaVersion() != 1))
		{
			throw new StateConflict(Status.STATE_CONFLICT);
		}
		try
		{
			return _stateCodec.decode(component.payload());
		}
		catch (RuntimeException failure)
		{
			throw new StateConflict(Status.STATE_CONFLICT);
		}
	}

	private void writeComponent(Connection connection, LockedComponent existing, PhantomBackgroundState state) throws SQLException
	{
		final var scalar = lockComponent(connection, state.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE);
		final var context = boundContext(connection, scalar, existing, state.identity());
		writeStateOnly(connection, existing, state);
		if (context != null)
		{
			writeNativeContext(connection, scalar, context.rebind(nextVersion(existing), _stateCodec.encode(state)));
		}
	}

	/** Profile-serialized scalar/state/canonical read; no native callback executes under these locks. */
	public NativeContextResult nativeContext(long profileId, int objectId)
	{
		try (Connection connection = _connections.open())
		{
			connection.setAutoCommit(false);
			try
			{
				requireProfileLink(lockProfile(connection, profileId), objectId);
				final var component = requireStateComponent(lockComponent(connection, profileId, PhantomBackgroundState.COMPONENT_TYPE));
				final var state = decodeState(component);
				if (state.identity().characterObjectId() != objectId) { throw new StateConflict(Status.PROFILE_LINK_STALE); }
				if (state.state() == State.INCONSISTENT) { throw new StateConflict(Status.INCONSISTENT); }
				final var receipt = lockComponent(connection, profileId, PhantomOwnedStoreIntent.COMPONENT_TYPE);
				final var scalar = lockComponent(connection, profileId, PhantomNativeContext.COMPONENT_TYPE);
				final var context = boundContext(connection, scalar, component, state.identity());
				final var canonical = lockCanonical(connection, state.identity());
				if (context != null)
				{
					if (context.phase() == PhantomNativeContext.Phase.PENDING)
					{
						if (receipt == null) { throw new StateConflict(Status.STATE_CONFLICT); }
						final var intent = PhantomOwnedStoreIntent.decode(receipt.payload());
						if ((receipt.schemaVersion() != PhantomOwnedStoreIntent.SCHEMA_VERSION) || !context.matchesReceipt(intent.preparedRowVersion(), intent.materializedAtNanos(), receipt.payload())) { throw new StateConflict(Status.STATE_CONFLICT); }
						if (!context.matchesBefore(canonical.vitalityPoints()) && !context.matchesAfter(canonical.vitalityPoints())) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
					}
					else if (!((context.phase() == PhantomNativeContext.Phase.UNKNOWN) && (receipt != null)) && !context.matchesAfter(canonical.vitalityPoints())) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
				}
				connection.rollback();
				final var observed = context == null ? PhantomNativeContext.completed(state.identity(), canonical.vitalityPoints(), PhantomNativeContext.Eligibility.UNKNOWN, component.rowVersion(), component.payload()) : context;
				return new NativeContextResult(context == null || context.phase() == PhantomNativeContext.Phase.UNKNOWN ? Status.NATIVE_CONTEXT_REQUIRED : Status.SUCCESS,
					state, observed, canonical.vitalityPoints(), new NativeContextRows(component, scalar));
			}
			catch (Throwable failure) { rollback(connection, failure); return NativeContextResult.rejected(failureResult(failure).status()); }
		}
		catch (SQLException | RuntimeException failure) { return NativeContextResult.rejected(failureResult(failure).status()); }
	}

	private record NativeContextRows(LockedComponent state, LockedComponent context)
	{
		boolean matches(LockedComponent otherState, LockedComponent otherContext)
		{
			return sameRow(state, otherState) && sameRow(context, otherContext);
		}

		private static boolean sameRow(LockedComponent expected, LockedComponent actual)
		{
			return expected == null ? actual == null : actual != null && expected.schemaVersion() == actual.schemaVersion()
				&& expected.rowVersion() == actual.rowVersion() && Arrays.equals(expected.payload(), actual.payload());
		}
	}

	public record NativeContextResult(Status status, PhantomBackgroundState state, PhantomNativeContext context, int canonicalPoints,
		NativeContextRows rows)
	{
		public NativeContextResult(Status status, PhantomBackgroundState state, PhantomNativeContext context, int canonicalPoints)
		{
			this(status, state, context, canonicalPoints, null);
		}

		public static NativeContextResult rejected(Status status) { return new NativeContextResult(status, null, null, -1); }
		boolean contextPersisted() { return rows != null && rows.context() != null; }
		boolean sameNativeSource(NativeContextResult other)
		{
			return rows != null && other.rows != null && rows.matches(other.rows.state(), other.rows.context())
				&& canonicalPoints == other.canonicalPoints && Objects.equals(context, other.context);
		}
		public boolean simulationEligible() { return (status == Status.SUCCESS) && (state != null) && state.acceptsBackgroundWork() && (context != null) && context.simulationEligible(); }
		public boolean matchesNativeLoad(int points)
		{
			if ((points < 1) || (points > 20000) || (state == null) || (state.state() == State.INCONSISTENT) || (state.state() == State.VERIFY_PENDING) || ((status != Status.SUCCESS) && (status != Status.NATIVE_CONTEXT_REQUIRED)) || ((context != null) && (context.phase() == PhantomNativeContext.Phase.PENDING))) { return false; }
			// Exact zero remains the canonical witness; stock normalization is allowed only without fresh policy proof.
			return (points == canonicalPoints) || ((canonicalPoints == 0) && (points == 1) && ((context == null) || (context.phase() == PhantomNativeContext.Phase.UNKNOWN)));
		}
	}

	private void writeStateOnly(Connection connection, LockedComponent existing, PhantomBackgroundState state) throws SQLException
	{
		final byte[] payload = _stateCodec.encode(state);
		if (existing == null)
		{
			try (PreparedStatement statement = prepare(connection, INSERT_COMPONENT))
			{
				statement.setLong(1, state.identity().profileId());
				statement.setString(2, PhantomBackgroundState.COMPONENT_TYPE);
				statement.setInt(3, PhantomBackgroundState.SCHEMA_VERSION);
				statement.setBytes(4, payload);
				requireOne(statement.executeUpdate(), "background state insert");
			}
		}
		else
		{
			try (PreparedStatement statement = prepare(connection, UPDATE_COMPONENT))
			{
				statement.setInt(1, PhantomBackgroundState.SCHEMA_VERSION);
				statement.setBytes(2, payload);
				statement.setLong(3, state.identity().profileId());
				statement.setString(4, PhantomBackgroundState.COMPONENT_TYPE);
				statement.setLong(5, existing.rowVersion());
				requireOne(statement.executeUpdate(), "background state update");
			}
		}
		witnessWrite(state.identity(), PhantomBackgroundState.COMPONENT_TYPE, existing, payload);
	}

	private static long nextVersion(LockedComponent component) { return component == null ? 0 : Math.addExact(component.rowVersion(), 1); }

	private PhantomNativeContext boundContext(Connection connection, LockedComponent scalar, LockedComponent state, Identity identity) throws SQLException
	{
		if (scalar == null) { return null; }
		try
		{
			if ((scalar.schemaVersion() != 1 && scalar.schemaVersion() != 2) || (state == null)) { throw new IllegalArgumentException("Unbound native scalar."); }
			final var context = PhantomNativeContext.decode(scalar.payload());
			if (scalar.schemaVersion() != context.schemaVersion() || !context.binds(identity, state.rowVersion(), state.payload())) { throw new IllegalArgumentException("Stale native scalar."); }
			final var rest = lockComponent(connection, identity.profileId(), PhantomBackgroundRest.COMPONENT_TYPE);
			return rest != null && rest.schemaVersion() == PhantomBackgroundRest.SCHEMA_VERSION
				? PhantomBackgroundRest.attach(context, scalar.rowVersion(), rest.payload()) : context;
		}
		catch (RuntimeException failure) { throw new StateConflict(Status.STATE_CONFLICT); }
	}

	private void writeNativeContext(Connection connection, LockedComponent existing, PhantomNativeContext context) throws SQLException
	{
		final byte[] payload = context.encode();
		if (existing == null)
		{
			try (var statement = prepare(connection, INSERT_COMPONENT))
			{
				statement.setLong(1, context.identity().profileId()); statement.setString(2, PhantomNativeContext.COMPONENT_TYPE);
				statement.setInt(3, context.schemaVersion()); statement.setBytes(4, payload);
				requireOne(statement.executeUpdate(), "native scalar insert");
			}
		}
		else { writeRawComponent(connection, existing, context.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE, context.schemaVersion(), payload); }
		witnessWrite(context.identity(), PhantomNativeContext.COMPONENT_TYPE, existing, payload);
		if (context.beforeRest() != null || context.afterRest() != null)
		{
			final long profileId = context.identity().profileId();
			final String type = PhantomBackgroundRest.COMPONENT_TYPE;
			final byte[] attachment = PhantomBackgroundRest.encode(context, nextVersion(existing));
			final var previous = lockComponent(connection, profileId, type);
			if (previous == null)
			{
				try (var statement = prepare(connection, INSERT_COMPONENT))
				{
					statement.setLong(1, profileId); statement.setString(2, type);
					statement.setInt(3, PhantomBackgroundRest.SCHEMA_VERSION); statement.setBytes(4, attachment);
					requireOne(statement.executeUpdate(), "native recovery insert");
				}
			}
			else { writeRawComponent(connection, previous, profileId, type, PhantomBackgroundRest.SCHEMA_VERSION, attachment); }
			witnessWrite(context.identity(), type, previous, attachment);
		}
	}

	private void verifyCompletedPoints(Connection connection, LockedComponent component, PhantomBackgroundState state, Canonical canonical) throws SQLException
	{
		final var context = boundContext(connection, lockComponent(connection, state.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE), component, state.identity());
		if ((context != null) && ((context.phase() == PhantomNativeContext.Phase.PENDING) || !context.matchesAfter(canonical.vitalityPoints())))
		{
			throw new StateConflict(Status.CANONICAL_MISMATCH);
		}
	}

    private void requireSimulationContext(Connection connection, LockedComponent component, PhantomBackgroundState state, Canonical canonical, Command command) throws SQLException
    {
		if (PhantomOffscreenOutdoorTravel.taggedReceipt(state)
			&& command.operationKey().actionKind() != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL
			&& command.operationKey().actionKind() != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_CANCEL) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
        final var context = boundContext(connection, lockComponent(connection, state.identity().profileId(), PhantomNativeContext.COMPONENT_TYPE), component, state.identity());
        if (context != null && !context.matchesAfter(canonical.vitalityPoints())) { throw new StateConflict(Status.CANONICAL_MISMATCH); }
        if (command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_DEAD_IDLE)
        {
            if (!PhantomBackgroundService.permitsDeadIdle(state, context, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
                || command.catchup().deadClockAuthority() != null && context.afterPolicy() == null
                || lockComponent(connection, state.identity().profileId(), PhantomOwnedStoreIntent.COMPONENT_TYPE) != null)
            { throw new StateConflict(Status.NATIVE_CONTEXT_REQUIRED); }
            return;
        }
        if (command.policy() == null)
        {
			if (command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL
				|| command.operationKey().actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_CANCEL) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
            if (context == null || !context.simulationEligible()
                && (!attestedHistoricalIdleContext(command.operationKey().actionKind(), state.identity().profileId(), command.goal(), context, L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
                    || lockComponent(connection, state.identity().profileId(), PhantomOwnedStoreIntent.COMPONENT_TYPE) != null))
            { throw new StateConflict(Status.NATIVE_CONTEXT_REQUIRED); }
            return;
        }
        final var mutation = command.policy();
        requirePolicyOwner(mutation, state.identity().characterObjectId());
        if (context == null || !context.equals(mutation.expectedContext()) || context.afterPolicy() == null
            || !context.permits(mutation.operation(), L2jPhantomBackgroundAuthority.configuredSimulationFingerprint())
            || lockComponent(connection, state.identity().profileId(), PhantomOwnedStoreIntent.COMPONENT_TYPE) != null)
        { throw new StateConflict(Status.NATIVE_CONTEXT_REQUIRED); }
        final var kind = command.operationKey().actionKind();
		if (kind == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_REST)
		{
			if (mutation.operation() != PhantomBackgroundSimulationPolicy.Operation.REST || mutation.travel() != null
				|| !canonical.vitals().equals(state.vitals()) || !mutation.proposedPolicy().equals(context.afterPolicy())
				|| !context.afterRest().recover(state.vitals()).equals(command.vitals()) || !restAdmission(command))
			{ throw new StateConflict(Status.OFFSCREEN_WAIT); }
			return;
		}
		if (kind == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL || kind == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_CANCEL)
		{
			final var proof = mutation.offscreen();
			if (proof == null || mutation.travel() != null || mutation.operation() != PhantomBackgroundSimulationPolicy.Operation.TRAVEL
				|| proof.authority().topologyGeneration() != proof.topologyGeneration() || !state.hashes().equals(proof.authority().hashes())
				|| !offscreenReceiptHashCurrent(state, expectedAfterHash(state)))
			{ throw new StateConflict(Status.OFFSCREEN_WAIT); }
			if (kind == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_CANCEL)
			{
				if (!PhantomOffscreenOutdoorTravel.pendingDebt(state) || !proof.destination().equals(state.position())
					|| !command.position().equals(state.position()) || !command.clock().equals(new Clock(state.clock().rngState(), 0, state.clock().residualEncounterMillis()))
					|| !mutation.proposedPolicy().equals(context.afterPolicy()) || !offscreenAdmission(command)) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
				return;
			}
			final var advance = proof.authority().advanceOffscreenTravel(state, command.goal(), command.operationKey(), proof.elapsedBudgetMillis(), context.afterPolicy());
			final var destination = proof.authority().offscreenDestination(state, PhantomBackgroundGoalSpec.parse(command.goal())).orElse(null);
			if (!advance.mutated() || advance.feeAdena() != 0 || !advance.position().equals(command.position()) || !advance.clock().equals(command.clock())
				|| !proof.destination().equals(destination) || !mutation.proposedPolicy().equals(context.afterPolicy().withPosition(
					proof.authority().canFarmAt(command.position(), PhantomBackgroundGoalSpec.parse(command.goal())), context.afterPolicy().travelPosition()))
				|| !offscreenAdmission(command)) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
			return;
		}
		if (mutation.farmRecovery() != null)
		{
			if (!canonical.vitals().equals(state.vitals()) || !restAdmission(command))
			{ throw new StateConflict(Status.OFFSCREEN_WAIT); }
		}
		else if (mutation.offscreen() != null) { throw new StateConflict(Status.OFFSCREEN_WAIT); }
        if (mutation.operation() == PhantomBackgroundSimulationPolicy.Operation.FARM)
        {
            if (kind != PhantomBackgroundOperationKey.ActionKind.FARM && kind != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_FARM
                || !state.position().equals(command.position()) || !context.afterPolicy().withPoints(mutation.proposedPolicy().points(), command.progress().level()).equals(mutation.proposedPolicy()))
            { throw new StateConflict(Status.STATE_CONFLICT); }
        }
        else if (mutation.operation() == PhantomBackgroundSimulationPolicy.Operation.TRAVEL)
        {
            final var path = mutation.travel();
            if (path == null || kind != PhantomBackgroundOperationKey.ActionKind.TRAVEL && kind != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_TRAVEL
                || !command.progress().equals(state.progress()) || !command.vitals().equals(state.vitals()) || !command.itemDeltas().isEmpty()
                || !command.autoGetSkills().equals(state.autoGetSkills()) || command.acquisition() != null
                || path.authority().topologyGeneration() != path.topologyGeneration() || !state.hashes().equals(path.authority().hashes()))
            { throw new StateConflict(Status.STATE_CONFLICT); }
            final var goal = PhantomBackgroundGoalSpec.parse(command.goal());
            final var advance = path.authority().advanceTravel(state, goal, path.elapsedBudgetMillis(), path.logicalEpochMinute(), context.afterPolicy());
            if (!advance.mutated() || advance.feeAdena() != 0 || !advance.position().equals(command.position()) || !advance.clock().equals(command.clock())
                || !mutation.proposedPolicy().equals(context.afterPolicy().withPosition(path.authority().canFarmAt(command.position(), goal), context.afterPolicy().travelPosition())))
            { throw new StateConflict(Status.STATE_CONFLICT); }
        }
        else { throw new StateConflict(Status.NATIVE_CONTEXT_REQUIRED); }
    }
    static boolean attestedHistoricalIdleContext(PhantomBackgroundOperationKey.ActionKind kind, long profileId, PhantomGoal goal, PhantomNativeContext context, String currentRules)
    {
        // Command's HISTORICAL_IDLE constructor forbids all gameplay mutations; only the
        // exact catch-up owner advances. Current v2 facts need not have legacy MIN1 points.
        return kind == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_IDLE
            && PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, goal)
            && context != null && context.identity().profileId() == profileId
            && context.phase() == PhantomNativeContext.Phase.COMPLETED && context.afterPolicy() != null
            && context.afterPolicy().rulesFingerprint().equals(currentRules)
            && (context.permits(PhantomBackgroundSimulationPolicy.Operation.FARM, currentRules)
                || context.permits(PhantomBackgroundSimulationPolicy.Operation.TRAVEL, currentRules));
    }

    private static void requirePolicyOwner(PolicyMutation mutation, int objectId)
    { requireBackgroundOwner(mutation.lease(), objectId); }
    private static void requireBackgroundOwner(org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease, int objectId)
    {

        final var owner = org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(objectId);
        if (lease == null || lease.isClosed() || lease.objectId() != objectId
            || lease.ownerKind() != org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.OwnerKind.BACKGROUND
            || owner == null || owner.token() != lease.token() || owner.ownerKind() != lease.ownerKind()
            || org.l2jmobius.gameserver.model.World.getInstance().findObject(objectId) != null
            || org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId))
        { throw new StateConflict(Status.STATE_CONFLICT); }
    }
    public record TravelProof(PhantomBackgroundAuthority authority, long topologyGeneration, long elapsedBudgetMillis, long logicalEpochMinute)
    { public TravelProof { Objects.requireNonNull(authority); } }
	public record OffscreenProof(PhantomOffscreenOutdoorTravel.ObserverAdmission admission, PhantomBackgroundAuthority authority,
		long topologyGeneration, long elapsedBudgetMillis, Position destination, long nativeZoneGeneration)
	{
		public OffscreenProof(PhantomOffscreenOutdoorTravel.ObserverAdmission admission, PhantomBackgroundAuthority authority,
			long topologyGeneration, long elapsedBudgetMillis, Position destination)
		{
			this(admission, authority, topologyGeneration, elapsedBudgetMillis, destination, authority.offscreenAdmissionGeneration());
		}
		public OffscreenProof { Objects.requireNonNull(admission); Objects.requireNonNull(authority); Objects.requireNonNull(destination); }
	}

	static boolean offscreenReceiptHashCurrent(PhantomBackgroundState state, String currentHash)
	{
		// No unversioned migration may weaken the receipt's explicit expected-state fence.
		return state.receipt().expectedAfterHash().isEmpty() || state.receipt().expectedAfterHash().equals(currentHash);
	}

	public static boolean offscreenProofCurrent(OffscreenProof proof)
	{
		return proof != null && proof.nativeZoneGeneration() >= 0 && proof.nativeZoneGeneration() == proof.authority().offscreenAdmissionGeneration();
	}

	static boolean offscreenAllowed(PhantomOffscreenOutdoorTravel.ObserverAdmission admission, long id, Position source, Position destination)
	{
		try
		{
			final long started = System.nanoTime();
			final var verdict = admission.evaluate(id, source, destination);
			return verdict != null && verdict.code() == org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission.Code.ALLOW
				&& verdict.inspectedHumans() >= 0 && verdict.inspectedHumans() <= 256
				&& verdict.profileId() == id && verdict.instanceId() == 0 && source.instanceId() == 0 && destination.instanceId() == 0
				&& new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(source.x(), source.y(), source.z(), source.instanceId()).equals(verdict.source())
				&& new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(destination.x(), destination.y(), destination.z(), destination.instanceId()).equals(verdict.destination())
				&& verdict.checkedAtNanos() - started >= 0 && System.nanoTime() - verdict.checkedAtNanos() >= 0;
		}
		catch (RuntimeException unavailable) { return false; }
	}

	static boolean offscreenAdmission(Command command)
	{
		final var proof = command.policy() == null ? null : command.policy().offscreen();
		return offscreenProofCurrent(proof) && offscreenAllowed(proof.admission(), command.expectedState().identity().profileId(), command.expectedState().position(), proof.destination())
			&& offscreenProofCurrent(proof);
	}

	static boolean restAdmission(Command command)
	{
		final var proof = command.policy().offscreen();
		final var state = command.expectedState();
		final var recovery = command.policy().farmRecovery();
		final var context = command.policy().expectedContext();
		final long budget = recovery == null ? PhantomBackgroundRest.MINUTE_MILLIS : context.afterPolicy().maximumBatchMillis();
		return proof != null && command.policy().expectedContext().permits(PhantomBackgroundSimulationPolicy.Operation.REST,
			L2jPhantomBackgroundAuthority.configuredSimulationFingerprint()) && command.policy().restCurrent() != null && command.policy().restCurrent().getAsBoolean()
			&& context.afterRest().matches(state.vitals()) && proof.elapsedBudgetMillis() == budget
			&& proof.destination().equals(state.position()) && state.hashes().equals(proof.authority().hashes())
			&& proof.topologyGeneration() == command.catchup().expectedState().topologyGeneration()
			&& (recovery == null || proof.authority().topologyGeneration() == proof.topologyGeneration() && recovery.current())
			&& proof.authority().canRestAt(state.position(), PhantomBackgroundGoalSpec.parseLifecycle(command.goal()))
			&& offscreenAdmission(command);
	}

	private static void requireHistoricalRestNeed(PhantomBackgroundState state, Command command, Map<Integer, Integer> skillRows)
	{
		final var mutation = command.policy();
		final var facts = mutation.expectedContext().afterRest();
		PhantomBackgroundAuthority.FarmInput input = null;
		if (PhantomBackgroundGoalSpec.GOAL_TYPE.equals(command.goal().goalType()))
		{
			final var authority = mutation.offscreen().authority();
			final var spec = PhantomBackgroundGoalSpec.parse(command.goal());
			final int selected = state.loadout().selectedSkillId();
			if (selected > 0 && skillRows.getOrDefault(selected, 0) < state.loadout().selectedSkillLevel())
			{ throw new StateConflict(Status.STATE_CONFLICT); }
			final var attempt = authority.tryFarmInput(state, spec, skillRows);
			if (!attempt.successful()) { throw new StateConflict(Status.STATE_CONFLICT); }
			input = attempt.input();
		}
		final var need = PhantomBackgroundRest.need(state, input, facts, mutation.proposedPolicy().maximumBatchMillis());
		if (!PhantomBackgroundRest.useful(need, state.vitals(), command.vitals())) { throw new StateConflict(Status.STATE_CONFLICT); }
	}

	private static void requireHistoricalFarmRecovery(PhantomBackgroundState state, Command command, Map<Integer, Integer> skillRows)
	{
		final var mutation = command.policy();
		final var authority = mutation.offscreen().authority();
		final var spec = PhantomBackgroundGoalSpec.parse(command.goal());
		final int selected = state.loadout().selectedSkillId();
		if (selected > 0 && skillRows.getOrDefault(selected, 0) < state.loadout().selectedSkillLevel())
		{ throw new StateConflict(Status.STATE_CONFLICT); }
		final var attempt = authority.tryFarmInput(state, spec, skillRows);
		final var proof = mutation.farmRecovery();
		if (!attempt.successful() || !proof.matches(attempt.input()))
		{ throw new StateConflict(Status.STATE_CONFLICT); }
		// Rebuild the whole earned window from the locked state/skills, bound native facts and current stock.
		// Comparing the batch covers both the priced tick trace and every economic/deterministic output.
		final var context = mutation.expectedContext();
		final var replay = PhantomBackgroundService.evaluateOrdinaryFarm(new PhantomBackgroundModel(), state, command.goal(),
			attempt.input(), context.afterPolicy(), true, context.afterRest());
		if (!replay.equals(command.farmSettlement()) || !replay.policy().equals(mutation.proposedPolicy()))
		{ throw new StateConflict(Status.STATE_CONFLICT); }
	}

	record FarmRecoveryProof(String topologyNodeId, int spawnCapacity, PhantomBackgroundChampionFarm.Tiers champions)
	{
		boolean current() { return champions == null || champions.current(); }

		boolean matches(PhantomBackgroundAuthority.FarmInput input)
		{
			return topologyNodeId.equals(input.topologyNodeId()) && spawnCapacity == input.spawnCapacity()
				&& Objects.equals(champions, input.champions()) && current();
		}
	}

    public record PolicyMutation(PhantomNativeContext expectedContext, PhantomBackgroundSimulationPolicy.Operation operation,
        PhantomBackgroundSimulationPolicy proposedPolicy, org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease, TravelProof travel,
        OffscreenProof offscreen, java.util.function.BooleanSupplier restCurrent, FarmRecoveryProof farmRecovery)
    {
		public PolicyMutation(PhantomNativeContext expectedContext, PhantomBackgroundSimulationPolicy.Operation operation,
			PhantomBackgroundSimulationPolicy proposedPolicy, org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease,
			TravelProof travel, OffscreenProof offscreen, java.util.function.BooleanSupplier restCurrent)
		{ this(expectedContext, operation, proposedPolicy, lease, travel, offscreen, restCurrent, null); }
		public PolicyMutation(PhantomNativeContext expectedContext, PhantomBackgroundSimulationPolicy.Operation operation,
			PhantomBackgroundSimulationPolicy proposedPolicy, org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease, TravelProof travel, OffscreenProof offscreen)
		{ this(expectedContext, operation, proposedPolicy, lease, travel, offscreen, null); }
		public PolicyMutation(PhantomNativeContext expectedContext, PhantomBackgroundSimulationPolicy.Operation operation, PhantomBackgroundSimulationPolicy proposedPolicy,
			org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease, TravelProof travel)
		{ this(expectedContext, operation, proposedPolicy, lease, travel, null); }
        public PolicyMutation(PhantomNativeContext expectedContext, PhantomBackgroundSimulationPolicy.Operation operation, PhantomBackgroundSimulationPolicy proposedPolicy,
            org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry.Lease lease)
        { this(expectedContext, operation, proposedPolicy, lease, null); }
        public PolicyMutation { Objects.requireNonNull(expectedContext); Objects.requireNonNull(operation); Objects.requireNonNull(proposedPolicy); Objects.requireNonNull(lease); }
    }

	private static void writeRawComponent(Connection connection, LockedComponent existing, long profileId, String componentType, int schemaVersion, byte[] payload) throws SQLException
	{
		if (existing == null)
		{
			throw new StateConflict(Status.ACQUISITION_CONFLICT);
		}
		try (PreparedStatement statement = prepare(connection, UPDATE_COMPONENT))
		{
			statement.setInt(1, schemaVersion);
			statement.setBytes(2, payload);
			statement.setLong(3, profileId);
			statement.setString(4, componentType);
			statement.setLong(5, existing.rowVersion());
			requireOne(statement.executeUpdate(), componentType + " update");
		}
	}

	private static void requireProfileLink(Integer actual, int expected)
	{
		if ((actual == null) || (actual != expected))
		{
			throw new StateConflict(Status.PROFILE_LINK_STALE);
		}
	}

	private static LockedComponent requireStateComponent(LockedComponent component)
	{
		if (component == null)
		{
			throw new StateConflict(Status.STATE_ABSENT);
		}
		return component;
	}

	private static PreparedStatement prepare(Connection connection, String sql) throws SQLException
	{
		final PreparedStatement statement = connection.prepareStatement(sql);
		statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
		return statement;
	}

	private static void updateItem(Connection connection, int characterObjectId, ItemRow row, long nextCount) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, UPDATE_ITEM))
		{
			statement.setLong(1, nextCount);
			statement.setInt(2, row.objectId());
			statement.setInt(3, characterObjectId);
			statement.setInt(4, row.itemId());
			statement.setString(5, row.location().name());
			statement.setLong(6, row.count());
			requireOne(statement.executeUpdate(), "item update");
		}
	}

	private static void deleteItem(Connection connection, int characterObjectId, ItemRow row) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, DELETE_ITEM))
		{
			statement.setInt(1, row.objectId());
			statement.setInt(2, characterObjectId);
			statement.setInt(3, row.itemId());
			statement.setString(4, row.location().name());
			statement.setLong(5, row.count());
			requireOne(statement.executeUpdate(), "item delete");
		}
	}

	private static void insertItem(Connection connection, int characterObjectId, int objectId, int itemId, long count, int mana) throws SQLException
	{
		try (PreparedStatement statement = prepare(connection, INSERT_ITEM))
		{
			statement.setInt(1, characterObjectId);
			statement.setInt(2, itemId);
			statement.setLong(3, count);
			statement.setInt(4, objectId);
			statement.setInt(5, mana);
			requireOne(statement.executeUpdate(), "item insert");
		}
	}

	private int reserveId(List<Integer> reservedIds)
	{
		final int objectId = _ids.reserve();
		if (objectId <= 0)
		{
			throw new StateConflict(Status.OBJECT_ID_EXHAUSTED);
		}
		reservedIds.add(objectId);
		return objectId;
	}

	private static void requireOne(int count, String operation) throws SQLException
	{
		if (count != 1)
		{
			throw new SQLException(operation + " did not affect exactly one row.");
		}
	}

	private static void rollback(Connection connection, Throwable failure)
	{
		try
		{
			connection.rollback();
		}
		catch (SQLException rollbackFailure)
		{
			failure.addSuppressed(rollbackFailure);
		}
	}

	/** Scalar diagnostic only. Original ITEM_CONFLICT and cleanup semantics do not depend on it. */
	private StateConflict mutationItemConflict(String branch, Command command, List<ItemRow> rows, Set<Integer> mutableItemIds, int itemId, long delta, String shortage, LockedComponent background, LockedComponent goal, LockedComponent catchup, LockedComponent acquisition)
	{
		ItemConflictWitness witness = null;
		try
		{
			if (_firstItemConflict.get() == null)
			{
				final var state = command.expectedState();
				final int firstObject = rows.stream().filter(row -> row.itemId() == itemId && row.location() == ItemLocation.INVENTORY).mapToInt(ItemRow::objectId).min().orElse(0);
				witness = new ItemConflictWitness("EXECUTE_" + branch, "INVENTORY", state.identity().profileId(), state.identity().characterObjectId(), state.identity().classIndex(), command.goal().goalId(), command.goal().revision(), command.operationKey().actionKind().name(), command.operationKey().digest(), state.receipt().operationKey(), "NOT_APPLICABLE", state.state().name(), state.state().name(), itemId, firstObject, "SORTED_DELTA_ITEM", Long.toString(delta), Boolean.toString(mutableItemIds.contains(itemId)), expectedItemCount(state.inventory(), itemId, ItemLocation.INVENTORY), expectedItemCount(state.inventory(), itemId, ItemLocation.PAPERDOLL), lockedItemCount(rows, itemId, ItemLocation.INVENTORY), lockedItemCount(rows, itemId, ItemLocation.PAPERDOLL), shortage, state.inventory().canonicalHash(), "DURABLE_MATCH_GUARD_PASSED", itemComponentWitness(background), itemComponentWitness(goal), itemComponentWitness(catchup), itemComponentWitness(acquisition), "NOT_EXPOSED_BY_ORIGINAL_CONTEXT_GUARD");
			}
		}
		catch (RuntimeException | Error ignored) { /* Diagnostics cannot replace the original conflict. */ }
		return new StateConflict(Status.ITEM_CONFLICT, witness);
	}

	private StateConflict ownedItemConflict(PhantomBackgroundState captured, PhantomBackgroundState after, PhantomBackgroundState previous, PhantomGoal goal, long epoch, State target, List<ItemRow> rows, LockedComponent background, LockedComponent goalComponent, LockedComponent nativeContext)
	{
		ItemConflictWitness witness = null;
		try
		{
			if (_firstItemConflict.get() == null)
			{
				ItemObject selected = captured.inventory().objects().stream().filter(object -> rows.stream().noneMatch(row -> row.objectId() == object.objectId() && row.itemId() == object.itemId() && row.count() == object.count() && row.location() == object.location())).findFirst().orElse(null);
				if (selected == null) { selected = after.inventory().objects().stream().filter(object -> !captured.inventory().objects().contains(object)).findFirst().orElse(null); }
				final int itemId = selected == null ? 0 : selected.itemId();
				witness = new ItemConflictWitness("OWNED_PREPARE_INVENTORY_MISMATCH", "INVENTORY_AND_PAPERDOLL", captured.identity().profileId(), captured.identity().characterObjectId(), captured.identity().classIndex(), goal.goalId(), goal.revision(), "OWNED_PREPARE_" + target.name(), "NOT_CREATED_BEFORE_PREPARE", captured.receipt().operationKey(), Long.toString(epoch), captured.state().name(), previous == null ? "NOT_LOCKED" : previous.state().name(), itemId, selected == null ? 0 : selected.objectId(), selected == null ? "NO_TRACKED_OBJECT_MISMATCH" : "FIRST_TRACKED_OBJECT_MISMATCH", "NOT_APPLICABLE", "NOT_APPLICABLE", expectedItemCount(captured.inventory(), itemId, ItemLocation.INVENTORY), expectedItemCount(captured.inventory(), itemId, ItemLocation.PAPERDOLL), lockedItemCount(rows, itemId, ItemLocation.INVENTORY), lockedItemCount(rows, itemId, ItemLocation.PAPERDOLL), "NOT_APPLICABLE", captured.inventory().canonicalHash(), after.inventory().canonicalHash(), itemComponentWitness(background), itemComponentWitness(goalComponent), "NOT_LOCKED", "NOT_LOCKED", itemComponentWitness(nativeContext));
			}
		}
		catch (RuntimeException | Error ignored) { /* Diagnostics cannot replace the original conflict. */ }
		return new StateConflict(Status.ITEM_CONFLICT, witness);
	}

	private static long expectedItemCount(InventoryFacts inventory, int itemId, ItemLocation location)
	{
		long count = 0;
		for (ItemObject object : inventory.objects()) { if (object.itemId() == itemId && object.location() == location) { count = Math.addExact(count, object.count()); } }
		return count;
	}

	private static long lockedItemCount(List<ItemRow> rows, int itemId, ItemLocation location)
	{
		long count = 0;
		for (ItemRow row : rows) { if (row.itemId() == itemId && row.location() == location) { count = Math.addExact(count, row.count()); } }
		return count;
	}

	private static String itemComponentWitness(LockedComponent component)
	{
		return component == null ? "NOT_LOCKED" : component.schemaVersion() + "/" + component.rowVersion() + "/" + payloadDigest(component.payload());
	}

	private static int itemWitnessSuppressedCount(Throwable failure)
	{
		try { return failure instanceof StateConflict conflict && conflict._itemWitness != null ? failure.getSuppressed().length : -1; }
		catch (RuntimeException | Error ignored) { return -1; }
	}

	private static ItemConflictWitness rolledBackItemWitness(Throwable failure, int suppressedBefore)
	{
		return suppressedBefore >= 0 && itemWitnessSuppressedCount(failure) == suppressedBefore ? ((StateConflict) failure)._itemWitness : null;
	}

	/** Called only by outer finally, after successful original rollback and all resource closes. */
	private void publishFirstItemWitness(ItemConflictWitness witness)
	{
		try
		{
			if (witness != null && _firstItemConflict.compareAndSet(null, witness)) { System.err.println("PHANTOM_BACKGROUND_ITEM_CONFLICT_FIRST " + witness); }
		}
		catch (RuntimeException | Error ignored) { /* Keep the original result; never reset/spam the diagnostic latch. */ }
	}

	private static void recordStateConflict(Command command, Throwable failure)
	{
		try
		{
			if (!(failure instanceof StateConflict conflict) || conflict._status != Status.STATE_CONFLICT) { return; }
			final var recorder = org.l2jmobius.gameserver.phantoms.diagnostics.PhantomRuntimeFlightRecorder.getInstance();
			if (!recorder.isRecording()) { return; }
			final var frames = failure.getStackTrace();
			for (int index = 0; index < Math.min(8, frames.length); index++)
			{
				final var frame = frames[index];
				if (!frame.getClassName().equals(PhantomBackgroundTransaction.class.getName())) { continue; }
				final var key = command.operationKey();
				recorder.record(command.expectedState().identity().profileId(), "BG_TRANSACTION_REFUSED", conflict._status.name(), key.actionKind().name(),
					frame.getMethodName() + ";adenaDelta=" + command.itemDeltas().getOrDefault(57, 0L) + ";leg=" + key.travelLegId(), frame.getLineNumber(), key.goalId(), key.goalRevision());
				return;
			}
		}
		catch (Throwable ignored) { }
	}
	private static Result failureResult(Throwable failure)
	{
		return failure instanceof StateConflict conflict ? Result.rejected(conflict._status) : Result.rejected(Status.BACKEND_FAILURE);
	}

	public enum Status
	{
		SUCCESS,
		IDEMPOTENT,
		STATE_ABSENT,
		STATE_CONFLICT,
		PROFILE_LINK_STALE,
		GOAL_STALE,
		STALE_OPERATION,
		HASH_STALE,
		CANONICAL_MISMATCH,
		ITEM_BUSY,
		ITEM_EXPECTED_COUNT_STALE,
		ITEM_CONFLICT,
		ITEM_LIMIT,
		UNSUPPORTED_ITEM,
		UNSUPPORTED_INSTANCE,
		OBJECT_ID_EXHAUSTED,
		PROGRESSION_CONFLICT,
		ACQUISITION_CONFLICT,
		CATCHUP_CONFLICT,
		INCONSISTENT,
		BACKEND_FAILURE,
		COMMIT_OUTCOME_UNKNOWN,
		POST_COMMIT_VERIFICATION_FAILED,
		OWNED_STORE_CANONICAL_NEITHER,
		NATIVE_INTENT_PENDING,
		NATIVE_CONTEXT_REQUIRED,
		NATIVE_STATS_BEFORE_VERIFIED,
		OFFSCREEN_WAIT
	}

	public enum FaultPoint
	{
		BEFORE_OWNED_PREPARE_COMMIT,
		AFTER_OWNED_PREPARE_COMMIT,
		AFTER_OWNED_PREPARE,
		AFTER_OWNED_NATIVE_STORE,
		BEFORE_OWNED_FINALIZE_COMMIT,
		AFTER_OWNED_FINALIZE_COMMIT,
		DURING_NATIVE_STATS_COMMIT,
		AFTER_NATIVE_STATS_COMMIT,
		ARRIVAL_AFTER_CAPTURE,
		ARRIVAL_AFTER_STORE,
		ARRIVAL_AFTER_BASELINE,
		AFTER_PROFILE_LOCK,
		AFTER_GOAL_LOCK,
		AFTER_CATCHUP_LOCK,
		AFTER_ACQUISITION_LOCK,
		AFTER_BACKGROUND_LOCK,
		AFTER_CHARACTER_LOCK,
		AFTER_SKILL_LOCKS,
		AFTER_ITEM_LOCKS,
		AFTER_QUEST_LOCKS,
		AFTER_CANONICAL_WRITES,
		AFTER_BACKGROUND_STATE_WRITE,
		AFTER_CATCHUP_STATE_WRITE,
		AFTER_GOAL_STATE_WRITE,
		AFTER_ACQUISITION_STATE_WRITE,
		BEFORE_OPERATION_COMMIT,
		AFTER_OPERATION_COMMIT,
		BEFORE_VERIFY_COMMIT,
		BEFORE_CAPTURE_COMMIT,
		BEFORE_MATERIALIZED_COMMIT
	}

	/** Existing guarded TEST injector; production default is a no-op. */
	public void lifecycleCheckpoint(FaultPoint point)
	{
		_faultInjector.inject(point);
	}

	@FunctionalInterface
	public interface ConnectionProvider
	{
		Connection open() throws SQLException;
	}

	public interface ObjectIdAllocator
	{
		int reserve();

		void release(int objectId);

		static ObjectIdAllocator production()
		{
			return new ObjectIdAllocator()
			{
				@Override
				public int reserve()
				{
					return IdManager.getInstance().getNextId();
				}

				@Override
				public void release(int objectId)
				{
					IdManager.getInstance().releaseId(objectId);
				}
			};
		}
	}

	@FunctionalInterface
	public interface FaultInjector
	{
		void inject(FaultPoint point);

		static FaultInjector none()
		{
			return _ ->
			{
			};
		}
	}

	private void writeFarmSettlement(Connection connection, long profileId, byte[] payload) throws SQLException
	{
		final var previous = lockComponent(connection, profileId, FARM_SETTLEMENT_COMPONENT);
		if (previous == null)
		{
			try (var insert = prepare(connection, INSERT_COMPONENT))
			{
				insert.setLong(1, profileId);
				insert.setString(2, FARM_SETTLEMENT_COMPONENT);
				insert.setInt(3, 1);
				insert.setBytes(4, payload);
				requireOne(insert.executeUpdate(), "farm settlement insert");
			}
			return;
		}
		if (previous.schemaVersion() != 1) { throw new StateConflict(Status.STALE_OPERATION); }
		writeRawComponent(connection, previous, profileId, FARM_SETTLEMENT_COMPONENT, 1, payload);
	}

	private static byte[] farmSettlementPayload(Command command, String afterHash)
	{
		final var batch = command.farmSettlement();
		final var reward = batch.settlement();
		final var items = new java.util.TreeSet<>(reward.creditedLoot().keySet());
		items.addAll(batch.groundLosses().keySet());
		if (items.size() > 2 * PhantomBackgroundModel.MAX_GROUND_LOSS_ITEM_IDS)
		{
			throw new IllegalArgumentException("Farm settlement exceeds the bounded receipt envelope.");
		}
		// SHA-256 operation and canonical after proof, followed by the exact earned and lost amounts.
		final var buffer = java.nio.ByteBuffer.allocate(96 + (items.size() * 20));
		buffer.put(HexFormat.of().parseHex(command.operationKey().digest()));
		buffer.put(HexFormat.of().parseHex(afterHash));
		buffer.putLong(reward.experience()).putLong(reward.skillPoints());
		buffer.putInt(batch.normalVictories()).putInt(batch.championEvidence() == null ? -1 : batch.championEvidence().type().ordinal());
		buffer.putInt(batch.championEvidence() == null ? -1 : batch.championEvidence().outcome().ordinal()).putInt(items.size());
		for (int itemId : items)
		{
			buffer.putInt(itemId).putLong(reward.creditedLoot().getOrDefault(itemId, 0L)).putLong(batch.groundLosses().getOrDefault(itemId, 0L));
		}
		return buffer.array();
	}

	public record Command(PhantomBackgroundState expectedState, PhantomGoal goal, PhantomBackgroundOperationKey operationKey, Progress progress, Vitals vitals, Position position, Clock clock, Map<Integer, Long> itemDeltas, List<AutoGetSkill> autoGetSkills, List<Integer> additionalMutableItemIds, AcquisitionMutation acquisition, CatchupMutation catchup, PolicyMutation policy, PhantomBackgroundModel.BatchResult farmSettlement)
	{
        public Command(PhantomBackgroundState expectedState, PhantomGoal goal, PhantomBackgroundOperationKey operationKey, Progress progress, Vitals vitals, Position position, Clock clock, Map<Integer, Long> itemDeltas, List<AutoGetSkill> autoGetSkills, List<Integer> additionalMutableItemIds, AcquisitionMutation acquisition, CatchupMutation catchup, PolicyMutation policy)
        { this(expectedState, goal, operationKey, progress, vitals, position, clock, itemDeltas, autoGetSkills, additionalMutableItemIds, acquisition, catchup, policy, null); }
        public Command(PhantomBackgroundState expectedState, PhantomGoal goal, PhantomBackgroundOperationKey operationKey, Progress progress, Vitals vitals, Position position, Clock clock, Map<Integer, Long> itemDeltas, List<AutoGetSkill> autoGetSkills, List<Integer> additionalMutableItemIds, AcquisitionMutation acquisition, CatchupMutation catchup)
        { this(expectedState, goal, operationKey, progress, vitals, position, clock, itemDeltas, autoGetSkills, additionalMutableItemIds, acquisition, catchup, null); }
        public Command withPolicy(PolicyMutation mutation)
        { return new Command(expectedState, goal, operationKey, progress, vitals, position, clock, itemDeltas, autoGetSkills, additionalMutableItemIds, acquisition, catchup, mutation, farmSettlement); }
		Command withFarmSettlement(PhantomBackgroundModel.BatchResult batch)
		{
			return withFarmSettlement(batch, policy);
		}

		Command withFarmSettlement(PhantomBackgroundModel.BatchResult batch, PolicyMutation mutation)
		{
			return batch.settlement() == null ? this : new Command(expectedState, goal, operationKey, progress, vitals, position, clock,
				itemDeltas, autoGetSkills, additionalMutableItemIds, acquisition, catchup, mutation, batch);
		}
		public Command(PhantomBackgroundState expectedState, PhantomGoal goal, PhantomBackgroundOperationKey operationKey, Progress progress, Vitals vitals, Position position, Clock clock, Map<Integer, Long> itemDeltas, List<AutoGetSkill> autoGetSkills, List<Integer> additionalMutableItemIds, AcquisitionMutation acquisition)
		{
			this(expectedState, goal, operationKey, progress, vitals, position, clock, itemDeltas, autoGetSkills, additionalMutableItemIds, acquisition, null);
		}

		public Command(PhantomBackgroundState expectedState, PhantomGoal goal, PhantomBackgroundOperationKey operationKey, Progress progress, Vitals vitals, Position position, Clock clock, Map<Integer, Long> itemDeltas, List<AutoGetSkill> autoGetSkills)
		{
			this(expectedState, goal, operationKey, progress, vitals, position, clock, itemDeltas, autoGetSkills, List.of(), null, null);
		}

		public Command
		{
			Objects.requireNonNull(expectedState, "expectedState");
			Objects.requireNonNull(goal, "goal");
			Objects.requireNonNull(operationKey, "operationKey");
			Objects.requireNonNull(progress, "progress");
			Objects.requireNonNull(vitals, "vitals");
			Objects.requireNonNull(position, "position");
			Objects.requireNonNull(clock, "clock");
			itemDeltas = Map.copyOf(itemDeltas);
			autoGetSkills = List.copyOf(autoGetSkills);
			if (farmSettlement != null && (farmSettlement.settlement() == null || acquisition != null
				|| (operationKey.actionKind() != PhantomBackgroundOperationKey.ActionKind.FARM && operationKey.actionKind() != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_FARM)
				|| !progress.equals(farmSettlement.progress()) || !vitals.equals(farmSettlement.vitals()) || !clock.equals(farmSettlement.nextClock())
				|| !itemDeltas.equals(farmSettlement.inventoryDelta().itemDeltas())))
			{
				throw new IllegalArgumentException("Farm settlement does not match the canonical operation.");
			}
			final boolean mixedFarm = farmSettlement != null && farmSettlement.farmWindow() != null && farmSettlement.farmWindow().recovery() != null;
			if (mixedFarm != (policy != null && policy.farmRecovery() != null))
			{ throw new IllegalArgumentException("A mixed historical FARM requires a paid recovery proof."); }
			if (mixedFarm)
			{
				final var spec = PhantomBackgroundGoalSpec.parse(goal);
				if (operationKey.actionKind() != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_FARM || operationKey.historical() == null
					|| catchup == null || catchup.span() != 1 || catchup.expectedState().status() != PhantomBackgroundCatchupState.Status.RUNNING
					|| catchup.expectedState().goalId() != goal.goalId() || catchup.expectedState().goalRevision() != goal.revision()
					|| operationKey.goalId() != goal.goalId() || operationKey.goalRevision() != goal.revision()
					|| !catchup.expectedState().advanceTo(catchup.nextState().cursorEpochMinute()).equals(catchup.nextState())
					|| !catchup.expectedState().authorityHashes().equals(expectedState.hashes()) || !operationKey.hashes().equals(expectedState.hashes())
					|| policy.operation() != PhantomBackgroundSimulationPolicy.Operation.FARM || policy.offscreen() == null || policy.travel() != null
					|| policy.expectedContext().afterPolicy() == null || policy.expectedContext().afterRest() == null
					|| !PhantomBackgroundRest.quiet(expectedState) || PhantomOffscreenOutdoorTravel.pending(goal) || farmSettlement.normalVictories() < 1
					|| operationKey.targetNpcId() != spec.npcId() || !operationKey.anchorId().equals(spec.anchorId())
					|| !position.equals(expectedState.position()) || !spec.anchorId().equals(position.committedAnchorId()))
				{ throw new IllegalArgumentException("Invalid historical FARM recovery ownership or budget."); }
			}
			final boolean deadIdle = operationKey.actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_DEAD_IDLE;
			if (catchup != null && catchup.deadClockAuthority() != null && (!deadIdle
				|| !PhantomBackgroundService.canAdvanceDeadIdle(expectedState)
				|| !expectedState.hashes().equals(catchup.expectedState().authorityHashes()) || !expectedState.hashes().equals(operationKey.hashes())
				|| expectedState.hashes().equals(catchup.deadClockAuthority().currentHashes())
				|| !PhantomBackgroundService.paidTravelKnowledgeCompatible(expectedState.hashes(), catchup.deadClockAuthority().currentHashes())))
			{ throw new IllegalArgumentException("Historical DEAD clock cannot change non-knowledge authority."); }
			if (deadIdle && (catchup == null || operationKey.historical() == null || expectedState.state() != State.DEAD || policy != null
				|| !progress.equals(expectedState.progress()) || !vitals.equals(expectedState.vitals()) || !position.equals(expectedState.position())
				|| !clock.equals(expectedState.clock()) || !itemDeltas.isEmpty() || !autoGetSkills.equals(expectedState.autoGetSkills())
				|| acquisition != null || !additionalMutableItemIds.isEmpty()
				|| operationKey.goalId() != goal.goalId() || operationKey.goalRevision() != goal.revision()
				|| catchup.expectedState().goalId() != goal.goalId() || catchup.expectedState().goalRevision() != goal.revision()
				|| catchup.expectedState().status() != PhantomBackgroundCatchupState.Status.RUNNING
				|| !catchup.expectedState().advanceIdleTo(catchup.nextState().cursorEpochMinute()).equals(catchup.nextState())
				|| catchup.span() > 1 && !PhantomBackgroundService.canAdvanceDeadIdle(expectedState)))
			{
				throw new IllegalArgumentException("Historical DEAD idle may only advance its exact catch-up ownership.");
			}
			if (!deadIdle && catchup != null && catchup.span() > 1
				&& (operationKey.actionKind() != PhantomBackgroundOperationKey.ActionKind.HISTORICAL_IDLE || policy != null
					|| !PhantomBackgroundGoalSpec.canCombineIdle(expectedState.identity().profileId(), expectedState, goal)
					|| catchup.expectedState().goalId() != goal.goalId() || catchup.expectedState().goalRevision() != goal.revision()
					|| catchup.span() > PhantomBackgroundGoalSpec.idleMinutesUntilRecheck(expectedState.identity().profileId(), catchup.expectedState().cursorEpochMinute())))
			{
				throw new IllegalArgumentException("Only canonical idle may combine historical minutes before the next recheck.");
			}
			if (operationKey.actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL
				|| operationKey.actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_CANCEL)
			{
				if (catchup == null || policy == null || policy.offscreen() == null
					|| operationKey.actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_OFFSCREEN_TRAVEL && !PhantomOffscreenOutdoorTravel.pending(goal)
					|| expectedState.state() != State.READY || !progress.equals(expectedState.progress()) || !vitals.equals(expectedState.vitals())
					|| !itemDeltas.isEmpty() || !autoGetSkills.equals(expectedState.autoGetSkills()) || acquisition != null || !additionalMutableItemIds.isEmpty()
					|| goal.goalId() != operationKey.goalId() || goal.revision() != operationKey.goalRevision()
					|| catchup.expectedState().goalId() != goal.goalId() || catchup.expectedState().goalRevision() != goal.revision()
					|| catchup.expectedState().topologyGeneration() != policy.offscreen().topologyGeneration()
					|| !catchup.expectedState().planIdentity().equals(operationKey.historical().planIdentity()))
				{ throw new IllegalArgumentException("Offscreen travel requires exact historical/native proof and no rewards."); }
			}
			if (operationKey.actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_IDLE)
			{
				if ((catchup == null) || (expectedState.state() != State.READY) || !progress.equals(expectedState.progress()) || !vitals.equals(expectedState.vitals()) || !position.equals(expectedState.position()) || !clock.equals(expectedState.clock()) || !itemDeltas.isEmpty() || !autoGetSkills.equals(expectedState.autoGetSkills()) || (acquisition != null) || !additionalMutableItemIds.isEmpty() || (operationKey.targetNpcId() != 0) || !operationKey.anchorId().equals(expectedState.position().committedAnchorId()))
				{
					throw new IllegalArgumentException("Historical idle may only advance catch-up ownership.");
				}
			}
			if (operationKey.actionKind() == PhantomBackgroundOperationKey.ActionKind.HISTORICAL_REST)
			{
				final var spec = PhantomBackgroundGoalSpec.parseLifecycle(goal);
				if (catchup == null || catchup.span() != 1 || policy == null || policy.offscreen() == null
					|| policy.operation() != PhantomBackgroundSimulationPolicy.Operation.REST
					|| !PhantomBackgroundRest.quiet(expectedState) || PhantomOffscreenOutdoorTravel.pending(goal)
					|| !PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType()) && !PhantomBackgroundGoalSpec.canonicalHistoricalIdle(expectedState.identity().profileId(), goal)
					|| !progress.equals(expectedState.progress()) || vitals.equals(expectedState.vitals())
					|| !position.equals(expectedState.position()) || !clock.equals(expectedState.clock())
					|| !itemDeltas.isEmpty() || !autoGetSkills.equals(expectedState.autoGetSkills())
					|| acquisition != null || farmSettlement != null || !additionalMutableItemIds.isEmpty()
					|| operationKey.targetNpcId() != spec.npcId() || !operationKey.anchorId().equals(spec.anchorId())
					|| !operationKey.anchorId().equals(position.committedAnchorId()))
				{ throw new IllegalArgumentException("Historical recovery requires one owned minute and only HP/MP changes."); }
			}
			additionalMutableItemIds = additionalMutableItemIds.stream().distinct().sorted().toList();
			if ((operationKey.profileId() != expectedState.identity().profileId()) || (operationKey.characterObjectId() != expectedState.identity().characterObjectId()))
			{
				throw new IllegalArgumentException("Operation and background state identities differ.");
			}
			if ((additionalMutableItemIds.size() > PhantomBackgroundState.MAX_MUTABLE_ITEM_IDS) || additionalMutableItemIds.stream().anyMatch(itemId -> itemId <= 0) || ((acquisition == null) != additionalMutableItemIds.isEmpty()))
			{
				throw new IllegalArgumentException("Invalid acquisition background item allowlist.");
			}
		}
	}

	record DeadClockAuthority(PhantomBackgroundState.Hashes currentHashes, java.util.function.BooleanSupplier generationCurrent)
	{
		DeadClockAuthority
		{
			Objects.requireNonNull(currentHashes);
			Objects.requireNonNull(generationCurrent);
		}
	}

	public record CatchupMutation(PhantomBackgroundCatchupState expectedState, long expectedRowVersion, PhantomBackgroundCatchupState nextState, DeadClockAuthority deadClockAuthority)
	{
		public CatchupMutation(PhantomBackgroundCatchupState expectedState, long expectedRowVersion, PhantomBackgroundCatchupState nextState)
		{
			this(expectedState, expectedRowVersion, nextState, null);
		}

		public CatchupMutation
		{
			Objects.requireNonNull(expectedState, "expectedState");
			Objects.requireNonNull(nextState, "nextState");
			final long count = nextState.cursorEpochMinute() - expectedState.cursorEpochMinute();
			if ((expectedRowVersion < 0) || (count < 1) || (count > PhantomHistoricalBackgroundService.MAXIMUM_INTERVALS_PER_CALL)
				|| !nextState.owns(expectedState.requestId()) || nextState.generation() != expectedState.generation()
				|| nextState.intervalOrdinal() != Math.addExact(expectedState.intervalOrdinal(), count)
				|| (count > 1 && (expectedState.status() != PhantomBackgroundCatchupState.Status.RUNNING || !expectedState.advanceIdleTo(nextState.cursorEpochMinute()).equals(nextState))))
			{
				throw new IllegalArgumentException("Invalid historical Background catchup mutation.");
			}
		}

		long span() { return nextState.cursorEpochMinute() - expectedState.cursorEpochMinute(); }
	}
	public record AcquisitionMutation(PhantomAcquisitionState expectedState, long expectedStateRowVersion, long expectedGoalRowVersion, ReceiptKind receiptKind, long logicalMinute, Map<Integer, Integer> eligibilitySkills, Map<String, String> expectedQuestRows)
	{
		public AcquisitionMutation(PhantomAcquisitionState expectedState, long expectedStateRowVersion, long expectedGoalRowVersion, ReceiptKind receiptKind, long logicalMinute)
		{
			this(expectedState, expectedStateRowVersion, expectedGoalRowVersion, receiptKind, logicalMinute, expectedState.selectedSource() != null && expectedState.selectedSource().method() == org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method.SPOIL_SWEEP ? Map.of(expectedState.selectedSource().spoilSkillId(), expectedState.selectedSource().spoilSkillLevel(), expectedState.selectedSource().sweepSkillId(), expectedState.selectedSource().sweepSkillLevel()) : Map.of(), Map.of());
		}

		public AcquisitionMutation(PhantomAcquisitionState expectedState, long expectedStateRowVersion, long expectedGoalRowVersion, ReceiptKind receiptKind, long logicalMinute, Map<Integer, Integer> eligibilitySkills)
		{
			this(expectedState, expectedStateRowVersion, expectedGoalRowVersion, receiptKind, logicalMinute, eligibilitySkills, Map.of());
		}

		public AcquisitionMutation
		{
			Objects.requireNonNull(expectedState, "expectedState");
			Objects.requireNonNull(receiptKind, "receiptKind");
			eligibilitySkills = Map.copyOf(eligibilitySkills);
			expectedQuestRows = Map.copyOf(expectedQuestRows);
			final var method = expectedState.selectedSource() == null ? null : expectedState.selectedSource().method();
			final boolean quest = method == org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method.QUEST_COLLECTION;
			final boolean receiptMatches = (method == org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method.DEATH_DROP) ? receiptKind == ReceiptKind.BACKGROUND_DEATH_DROP : (method == org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method.SPOIL_SWEEP) ? receiptKind == ReceiptKind.BACKGROUND_SPOIL_SWEEP : (method == org.l2jmobius.gameserver.phantoms.acquisition.PhantomAcquisitionCatalog.Method.MANOR_CROP) ? receiptKind == ReceiptKind.BACKGROUND_MANOR_CROP : quest && (receiptKind == ReceiptKind.BACKGROUND_QUEST_COLLECTION);
			if ((expectedStateRowVersion < 0) || (expectedGoalRowVersion < 0) || (logicalMinute < 0) || (method == null) || !receiptMatches || (eligibilitySkills.size() > 8) || eligibilitySkills.entrySet().stream().anyMatch(entry -> (entry.getKey() <= 0) || (entry.getValue() <= 0)) || (quest != !expectedQuestRows.isEmpty()) || (expectedQuestRows.size() > 6) || expectedQuestRows.entrySet().stream().anyMatch(entry -> (entry.getKey() == null) || entry.getKey().isBlank() || (entry.getValue() == null)))
			{
				throw new IllegalArgumentException("Invalid acquisition background mutation.");
			}
		}
	}

	public record AcquisitionEligibilitySnapshot(long profileId, int characterObjectId, int classIndex, int activeClassId, Map<Integer, Integer> skillLevels, String progressionHash, PhantomBackgroundState.Hashes backgroundHashes)
	{
		public AcquisitionEligibilitySnapshot
		{
			skillLevels = Map.copyOf(skillLevels);
			Objects.requireNonNull(progressionHash, "progressionHash");
			Objects.requireNonNull(backgroundHashes, "backgroundHashes");
		}
	}

	public record AcquisitionInventorySnapshot(long profileId, int characterObjectId, int classIndex, int activeClassId, Map<Integer, Long> counts, PhantomBackgroundState.Hashes backgroundHashes)
	{
		public AcquisitionInventorySnapshot
		{
			counts = Map.copyOf(counts);
			Objects.requireNonNull(backgroundHashes, "backgroundHashes");
		}
	}

	public record AcquisitionInventoryResult(Status status, AcquisitionInventorySnapshot snapshot)
	{
		public static AcquisitionInventoryResult rejected(Status status)
		{
			return new AcquisitionInventoryResult(status, null);
		}

		public boolean successful()
		{
			return (status == Status.SUCCESS) && (snapshot != null);
		}
	}

	public record AcquisitionQuestRowsSnapshot(long profileId, int characterObjectId, int classIndex, int activeClassId, Map<String, Map<String, String>> rows, PhantomBackgroundState.Hashes backgroundHashes)
	{
		public AcquisitionQuestRowsSnapshot
		{
			rows = rows.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
			Objects.requireNonNull(backgroundHashes, "backgroundHashes");
		}
	}

	public record AcquisitionQuestRowsResult(Status status, AcquisitionQuestRowsSnapshot snapshot)
	{
		public static AcquisitionQuestRowsResult rejected(Status status)
		{
			return new AcquisitionQuestRowsResult(status, null);
		}

		public boolean successful()
		{
			return status == Status.SUCCESS;
		}
	}

	public record EligibilityResult(Status status, AcquisitionEligibilitySnapshot snapshot)
	{
		public static EligibilityResult rejected(Status status)
		{
			return new EligibilityResult(status, null);
		}

		public boolean successful()
		{
			return (status == Status.SUCCESS) && (snapshot != null);
		}
	}

	public record Result(Status status, PhantomBackgroundState state, PhantomAcquisitionState acquisitionState, PhantomGoal goal)
	{
		public Result(Status status, PhantomBackgroundState state)
		{
			this(status, state, null, null);
		}

		public static Result rejected(Status status)
		{
			return new Result(status, null);
		}

		public boolean successful()
		{
			return (status == Status.SUCCESS) || (status == Status.IDEMPOTENT);
		}
	}

	private record LockedComponent(int schemaVersion, long rowVersion, byte[] payload)
	{
		private LockedComponent
		{
			payload = payload.clone();
		}
	}

	private record LockedGoal(LockedComponent component, PhantomGoal goal)
	{
	}

	private record CharacterRow(int level, long experience, long skillPoints, long experienceBeforeDeath, Vitals vitals, Position position, int classId, int raceOrdinal, int vitalityPoints, RawDeadVitals rawDeadVitals)
	{
	}

	private record SubclassRow(int level, long experience, long skillPoints, int classId)
	{
	}

	private record Canonical(int level, long experience, long skillPoints, long experienceBeforeDeath, Vitals vitals, Position position, int classId, int raceOrdinal, int vitalityPoints, RawDeadVitals rawDeadVitals)
	{
		private Canonical(int level, long experience, long skillPoints, long experienceBeforeDeath, Vitals vitals, Position position, int classId, int raceOrdinal, int vitalityPoints)
		{
			this(level, experience, skillPoints, experienceBeforeDeath, vitals, position, classId, raceOrdinal, vitalityPoints, null);
		}
	}

	private record ItemRow(int objectId, int itemId, long count, ItemLocation location)
	{
		private ItemRow withCount(long nextCount)
		{
			return new ItemRow(objectId, itemId, nextCount, location);
		}
	}

	private record ItemMutationResult(List<ItemRow> rows)
	{
	}

	private record ItemConflictWitness(String branch, String domain, long profileId, int characterObjectId, int classIndex, long goalId, long goalRevision, String action, String operationDigest, String previousReceiptOperation, String nativeEpoch, String state, String previousState, int itemId, int itemObjectId, String itemSelection, String originalDelta, String mutableAdmitted, long expectedInventoryCount, long expectedPaperdollCount, long lockedInventoryCount, long lockedPaperdollCount, String shortage, String expectedInventoryHash, String lockedInventoryHash, String backgroundComponent, String goalComponent, String catchupComponent, String acquisitionComponent, String nativeContextComponent)
	{
	}

	private static final class StateConflict extends RuntimeException
	{
		private static final long serialVersionUID = 1L;
		private final Status _status;
		private final ItemConflictWitness _itemWitness;

		private StateConflict(Status status)
		{
			this(status, null);
		}

		private StateConflict(Status status, ItemConflictWitness itemWitness)
		{
			_status = status;
			_itemWitness = itemWitness;
		}
	}
}
