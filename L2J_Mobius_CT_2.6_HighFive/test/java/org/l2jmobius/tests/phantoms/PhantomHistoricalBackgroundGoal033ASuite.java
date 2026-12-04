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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.l2jmobius.tests.phantoms;

import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.config.custom.StartingLocationConfig;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.enums.npc.ChampionType;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.phantoms.PhantomDiagnosticTrace;
import org.l2jmobius.gameserver.phantoms.PhantomMetrics;
import org.l2jmobius.gameserver.phantoms.background.L2jPhantomBackgroundAuthority;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupState;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupState.Status;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupStateCodec;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupStore;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCatchupStore.Snapshot;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Outcome;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundAuthority;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundCompetitionRegistry;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundGoalSpec;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.BatchRequest;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Drop;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.Target;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundOperationKey;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundOperationKey.ActionKind;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundOperationKey.HistoricalIdentity;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundService;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Clock;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Hashes;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.Position;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundStateCodec;
import org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel;
import org.l2jmobius.gameserver.phantoms.background.PhantomVisibleAutoPlay;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction.FaultPoint;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundTransaction.ObjectIdAllocator;
import org.l2jmobius.gameserver.phantoms.background.PhantomHistoricalBackgroundPlanner;
import org.l2jmobius.gameserver.phantoms.background.PhantomHistoricalBackgroundService;
import org.l2jmobius.gameserver.phantoms.background.PhantomHistoricalBackgroundService.ResultStatusCode;
import org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundRestChecks;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomCandidateRegistry;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDecisionEngine;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepHandlerRegistry;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.TargetQuery;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyConflictPort;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.Identity;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.Kind;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.Reservation;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.ResourceKind;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyOperation.State;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyPolicy;
import org.l2jmobius.gameserver.phantoms.economy.PhantomEconomyReservationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecycleBridge;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationLifecyclePort;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.MaterializationPurpose;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService.ResultStatus;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationCatalog;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyCatalog;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyService;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyState;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationEcologyStore;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationState;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationStore;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationStore.CreationOutcome;
import org.l2jmobius.gameserver.phantoms.population.PhantomPopulationStore.ManagedSnapshot;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfile;
import org.l2jmobius.gameserver.phantoms.profile.PhantomProfileRepository;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialCatalog;
import org.l2jmobius.gameserver.phantoms.activity.PhantomActivityState;
import org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchorRole;
import org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyEdgeMode;

/** Focused Goal033A causal historical Background integration gate. */
public class PhantomHistoricalBackgroundGoal033ASuite implements PhantomTestSuite
{
	private static final long SEED = 33003312L;
	private static final long FROM_MINUTE = 1_000_000L;
	private static final Path POPULATION_CATALOG = Path.of("data/phantoms/population/high-five-population-v1.xml");

	private PhantomHeadlessPlayerTestEnvironment _environment;
	private PhantomBackgroundSuite.ProductionAuthorityFixture _production;
	private PhantomProfileRepository _profiles;
	private PhantomPopulationCatalog _catalog;
	private final List<ManagedSnapshot> _managed = new ArrayList<>();
	private final List<RuntimeHarness> _runtimes = new ArrayList<>();
	private final List<String> _testOrder = new ArrayList<>();
	private boolean _firstFailure;
	private long _profileIdBase;
	private long _creationOrdinal;

	@Override
	public String id()
	{
		return "historical-background-goal033a";
	}

	@Override
	public void beforeAll(PhantomTestContext context) throws Exception
	{
		PhantomAssertions.assertEquals(SEED, context.seed(), "Goal033A deterministic seed changed.");
		_creationOrdinal = Long.getLong("phantom.historical.creationOrdinal", 0L);
		_profileIdBase = Long.getLong("phantom.historical.profileIdBase", 0L);
		_environment = new PhantomHeadlessPlayerTestEnvironment();
		_environment.initialize(context);
		if (_profileIdBase > 0)
		{
			pinNextProfileId(_profileIdBase + _creationOrdinal, true);
		}
		_production = PhantomBackgroundSuite.ProductionAuthorityFixture.start();
		_profiles = PhantomProfileRepository.open();
		_catalog = PhantomPopulationCatalog.load(POPULATION_CATALOG, ZoneId.of("UTC"));
		context.record("goal033a.database", PhantomTestDatabaseGuard.TARGET_DATABASE);
		context.record("goal033a.knowledgeHash", _production.knowledge().snapshot().combinedHash());
		context.record("goal033a.topologyHash", _production.topology().snapshot().canonicalHash());
	}

	@Override
	public void afterAll(PhantomTestContext context) throws Exception
	{
		try
		{
			try { recordOwnershipSafely(context, "afterAll.beforeCleanup", true); }
			finally { cleanupManaged(); }
			recordOwnershipSafely(context, "afterAll.afterManagedCleanup", false);
		}
		finally
		{
			try
			{
				if (_production != null)
				{
					_production.close();
				}
			}
			finally
			{
				if (_environment != null)
				{
					_environment.shutdown();
				}
			}
		}
	}

	@Override
	public void register(PhantomTestRegistry registry)
	{
		final PhantomTestRegistry all = new PhantomTestRegistry(id());
		registerHistoricalTests(all);
		final String selection = System.getProperty("phantom.historical.include", "");
		final Set<String> requested = selection.isBlank() ? Set.of() : new java.util.HashSet<>(List.of(selection.split(",")));
		final Set<String> matched = new java.util.HashSet<>();
		for (var test : all.orderedTests())
		{
			final String shortId = test.identity().substring(id().length() + 1);
			final String number = shortId.substring(0, shortId.indexOf('-'));
			if (!requested.isEmpty() && !requested.contains(number)) { continue; }
			matched.add(number);
			registry.add(shortId, context ->
			{
				for (String pair : System.getProperty("phantom.historical.originalOrdinals", "").split(","))
				{
					if (pair.startsWith(number + ":"))
					{
						_creationOrdinal = Long.parseLong(pair.substring(number.length() + 1));
						if (_profileIdBase <= 0) { throw new IllegalArgumentException("Original ordinals require an explicit TEST profile ID base."); }
						pinNextProfileId(_profileIdBase + _creationOrdinal, false);
					}
				}
				_testOrder.add(number);
				context.record("historical.selection", selection.isBlank() ? "FULL" : selection);
				context.record("historical.testOrder", String.join(",", _testOrder));
				context.record("historical.creationOrdinal.before." + number, _creationOrdinal);
				recordOwnershipSafely(context, "before." + number, false);
				try { test.testCase().run(context); }
				catch (Exception | Error failure)
				{
					if (!_firstFailure)
					{
						_firstFailure = true;
						context.record("historical.firstRed", test.identity() + ":" + failure);
						try { recordOwnership(context, "firstRed", true); }
						catch (Exception diagnosticFailure) { failure.addSuppressed(diagnosticFailure); }
					}
					throw failure;
				}
				finally { recordOwnershipSafely(context, "after." + number, false); }
			});
		}
		if (!requested.isEmpty() && !matched.equals(requested)) { throw new IllegalArgumentException("Unknown exact historical test selection: " + selection); }
	}

	private void recordOwnershipSafely(PhantomTestContext context, String phase, boolean durable)
	{
		try { recordOwnership(context, phase, durable); }
		catch (Exception failure) { context.record("historical." + phase + ".diagnosticFailure", failure.toString()); }
	}

	private void recordOwnership(PhantomTestContext context, String phase, boolean durable) throws Exception
	{
		final List<String> retained = new ArrayList<>();
		for (RuntimeHarness runtime : _runtimes)
		{
			final long id = runtime._profileId;
			final var materialized = runtime.materialization().find(id);
			final var backgroundClaims = diagnosticField(runtime.background(), "_transitions");
			final var recoveries = diagnosticField(runtime.historical(), "_recoveryClaims");
			final var operations = diagnosticField(runtime.background(), "_operations");
			final var nativeRecoveries = diagnosticField(runtime.background(), "_recoveries");
			if (materialized.isPresent() || !backgroundClaims.equals("{}") || !recoveries.equals("{}") || !operations.equals("{}") || !nativeRecoveries.equals("{}"))
			{
				retained.add("profile=" + id + " materialization=" + materialized + " backgroundTransitions=" + backgroundClaims + " backgroundOperations=" + operations + " nativeRecovery=" + nativeRecoveries + " historicalRecovery=" + recoveries + " lifecycle=" + runtime.lifecycleFailure());
			}
			if (durable && (runtime.lifecycleFailure() != null)) { context.record("historical." + phase + ".lifecycle." + id, runtime.lifecycleFailure()); }
		}
		for (ManagedSnapshot saved : _managed)
		{
			final long id = saved.profile().profileId();
			final Integer objectId = saved.state().actualCharacterObjectId();
			if (objectId == null) { continue; }
			final var owner = PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(objectId);
			final Player player = World.getInstance().getPlayer(objectId);
			final var object = World.getInstance().findObject(objectId);
			final boolean autoSave = org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId);
			if ((owner != null) || (player != null) || (object != null) || autoSave)
			{
				retained.add("profile=" + id + " object=" + objectId + " owner=" + owner + " worldPlayer=" + (player != null) + " worldObject=" + (object != null) + " autoSave=" + autoSave + (player == null ? "" : " native=" + player.isOnline() + "/" + player.hasHeadlessOutboundSession() + "/" + player.getX() + "," + player.getY() + "," + player.getZ() + "/HP" + player.getCurrentHp() + "/CP" + player.getCurrentCp()));
			}
			if (durable)
			{
				final var background = _profiles.findComponent(id, PhantomBackgroundState.COMPONENT_TYPE);
				final var catchup = _profiles.findComponent(id, PhantomBackgroundCatchupState.COMPONENT_TYPE);
				context.record("historical." + phase + ".durable." + id, "object=" + objectId + " background=" + background.map(row -> row.rowVersion() + "/" + new PhantomBackgroundStateCodec().decode(row.payload())) + " catchup=" + catchup.map(row -> row.rowVersion() + "/" + new PhantomBackgroundCatchupStateCodec().decode(row.payload())));
			}
		}
		context.record("historical." + phase + ".owners", "registry=" + PhantomIdentityLeaseRegistry.getInstance().getActiveLeaseCount() + " retained=" + retained);
	}

	private static String diagnosticField(Object owner, String name) throws Exception
	{
		final var field = owner.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return String.valueOf(field.get(owner));
	}

	private static void pinNextProfileId(long nextId, boolean emptyRequired) throws Exception
	{
		if (nextId <= 0) { throw new IllegalArgumentException("TEST profile ID must be positive."); }
		try (Connection connection = DatabaseFactory.getConnection(); var statement = connection.createStatement())
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Historical identity fixture touched a non-test database.");
			try (var rows = statement.executeQuery("SELECT COUNT(*) FROM phantom_profiles" + (emptyRequired ? "" : " WHERE profile_id >= " + nextId)))
			{
				rows.next();
				PhantomAssertions.assertEquals(0L, rows.getLong(1), "Historical identity fixture requires clean, unoccupied TEST profile IDs.");
			}
			statement.execute("ALTER TABLE phantom_profiles AUTO_INCREMENT=" + nextId);
		}
	}

	private void registerHistoricalTests(PhantomTestRegistry registry)
	{
		final var focused = List.of(System.getProperty("phantom.historical.include", "").split(","));
		if (focused.contains("028")) { registry.add("028-offline-award-crosses-level-and-resumes", this::testOfflineCareer028); }
		if (focused.contains("033")) { registry.add("033-private-level-refresh-at-physical-capacity", context -> testOfflineCareer028(context, true)); }
		if (focused.contains("033cap")) { registry.add("033cap-private-limit-keeps-normal-admission", this::testPrivateStatCapacity033); }
		if (focused.contains("034h")) { registry.add("034h-stale-authority-at-physical-capacity", context -> testAuthorityRecovery034(context, "HASH")); }
		if (focused.contains("034u")) { registry.add("034u-persisted-unknown-at-physical-capacity", context -> testAuthorityRecovery034(context, "UNKNOWN")); }
		if (focused.contains("034a")) { registry.add("034a-absent-scalar-at-physical-capacity", context -> testAuthorityRecovery034(context, "ABSENT")); }
		if (focused.contains("035")) { registry.add("035-stock-virtual-rest-at-physical-capacity", this::testVirtualRest035); }
		if (focused.contains("035s")) { registry.add("035s-stock-spoil-after-virtual-hp-recovery", this::testVirtualSpoil035); }
		if (focused.contains("046m")) { registry.add("046m-stock-mana-recovery-in-farm", context -> testMixedFarm046(context, false)); }
		if (focused.contains("046h")) { registry.add("046h-stock-hp-recovery-in-farm", context -> testMixedFarm046(context, true)); }
		if (focused.contains("046a")) { registry.add("046a-reattest-missing-rest-without-world-owner", this::testRestReattestation046); }
		if (focused.contains("028d")) { registry.add("028d-one-dead-write-closes-owned-empty-window", this::testDeadWindow028); }
		if (focused.contains("028k")) { registry.add("028k-native-refresh-keeps-its-slot-through-ordinary-contention", context -> testStaleDeadCapacity028(context, false)); }
		if (focused.contains("028x")) { registry.add("028x-knowledge-only-dead-settles-without-native-slot", context -> testStaleDeadCapacity028(context, true)); }
		if (focused.contains("028y")) { registry.add("028y-dormant-refresh-cannot-pin-a-free-slot", this::testHistoricalAdmissionHandover028); }
		if (focused.contains("028r")) { registry.add("028r-resource-rest-restores-virtual-farm-and-stock-loot", this::testOfflineRest028); }
		if (focused.contains("028s")) { registry.add("028s-stock-spoil-is-durable-and-keeps-world-npc", this::testOfflineSpoil028); }
		if (focused.contains("033s")) { registry.add("033s-private-level-refresh-continues-stock-spoil", context -> testOfflineSpoil028(context, true)); }
		if (focused.contains("029")) { registry.add("029-virtual-champions-use-canonical-offline-writer", this::testChampionSettlement029); }
		if (focused.contains("032")) { registry.add("032-farm-after-avoidance-settles-once", this::testFarmAfterAvoidance032); }
		if (focused.contains("036")) { registry.add("036-stock-farm-window-settles-once", this::testFarmAfterAvoidance032); }
		registry.add("01-strict-codec-and-disjoint-operation-identity", this::testCodecAndIdentity);
		registry.add("02-canonical-planner-baseline-and-fences", this::testPlannerBaselineAndFences);
		registry.add("03-atomic-fault-replay-and-restart", this::testAtomicFaultReplayAndRestart);
		registry.add("04-stale-hash-and-reset-cascade", this::testStaleHashAndResetCascade);
		registry.add("05-stale-after-commit-recovers-across-restart", this::testStaleAfterCommitRecovers);
		registry.add("06-indivisible-object-cap-is-bounded", this::testIndivisibleObjectCap);
		registry.add("07-item-reservation-retry-and-canonical-mismatch", this::testItemReservationAndMismatch);
		registry.add("08-current-authority-recaptures-canonical-baseline", this::testCurrentAuthorityRecapturesCanonicalBaseline);
		registry.add("09-unplanned-topology-block-reopens-on-generation", this::testUnplannedTopologyBlockReopens);
		registry.add("10-legacy-item-conflict-retries-from-cursor", this::testLegacyItemConflictRetries);
		registry.add("11-d2-managed-dwarf-normal-gk", this::testD2ManagedDwarfNormalGatekeeper);
		registry.add("12-d2-paid-gk-atomic-replay", this::testD2PaidGatekeeperAtomicReplay);
		registry.add("13-complete-stale-authority-renews-next-due", this::testCompleteStaleAuthorityRenewsNextDue);
		registry.add("14-durable-object-cap-resumes-same-cursor", context -> testRecoverableFailure(context, "model.object_cap_indivisible"));
		registry.add("15-legacy-authority-retries-same-request", context -> testRecoverableFailure(context, "catchup.authority.unsupported"));
		registry.add("16-durable-planner-absence-retries", context -> testRecoverableFailure(context, "planner.target_or_route.absent"));
		registry.add("17-unknown-history-stays-failed", context -> testRecoverableFailure(context, "catchup.authority.unknown"));
		registry.add("18-no-route-idle-is-atomic-and-replayable", this::testNoRouteHistoricalIdle);
		registry.add("19-planner-lower-tier-and-exclusion", this::testPlannerLowerTier);
		registry.add("20-durable-authority-hash-refresh", context -> testRecoverableFailure(context, "catchup.authority.authority_stale"));
		registry.add("21-durable-position-refresh", context -> testRecoverableFailure(context, "catchup.authority.position_stale"));
		registry.add("22-durable-target-exclusion", context -> testRecoverableFailure(context, "catchup.authority.target_stale"));
		registry.add("23-durable-loadout-replan", context -> testRecoverableFailure(context, "catchup.authority.resource_stale"));
		registry.add("24-complete-renewal-rebuilds-absent-goal-and-background", this::testRenewalWithoutGoalAndBackground);
		registry.add("25-complete-renewal-rebuilds-background-with-goal", this::testRenewalWithoutBackground);
		registry.add("26-complete-renewal-replans-stale-goal", this::testRenewalWithStaleGoal);
		registry.add("27-complete-renewal-classifies-invalid-background", this::testRenewalWithInvalidBackground);
		registry.add("28-complete-renewal-recovers-orphaned-materialized-background", this::testRenewalWithOrphanedMaterializedBackground);
		registry.add("29-ready-local-demand-rebuilds-history-then-native-player", context -> testReadyLocalDemandRebuild(context, false, false, false));
		registry.add("29a-legacy-recovered-local-demand-native-player", context -> testReadyLocalDemandRebuild(context, true, false, false));
		registry.add("29b-latent-recovered-local-demand-native-player", context -> testReadyLocalDemandRebuild(context, false, true, false));
		registry.add("29c-running-pending-recovery-to-linked-native-player", context -> testReadyLocalDemandRebuild(context, false, false, true));
		registry.add("29d-synthetic-world-human-to-linked-native-player", context -> testReadyLocalDemandRebuild(context, false, false, false, true));
		registry.add("29e-production-executor-native-contact", context -> testReadyLocalDemandRebuild(context, false, false, false, true, true));
		registry.add("40-ambiguous-baseline-cleanup-then-unambiguous-retry", this::testAmbiguousBaselineCleanup);
		registry.add("30-complete-renewal-rebuilds-absent-goal-with-background", this::testRenewalWithoutGoalWithBackground);
		registry.add("31-complete-renewal-rejects-unverifiable-goalless-dead-baseline", this::testRenewalWithoutGoalWithDeadBackground);
		registry.add("32-running-verify-pending-reconciles-without-cursor-loss", this::testRunningVerifyPending);
		registry.add("33-failed-recovery-verify-pending-resumes-same-request", this::testFailedRecoveryVerifyPending);
		registry.add("34-failed-recovery-background-missing", context -> testPrerequisiteRecovery(context, "background", true));
		registry.add("35-failed-recovery-goal-missing", context -> testPrerequisiteRecovery(context, "goal", true));
		registry.add("36-failed-recovery-goal-revision-stale", context -> testPrerequisiteRecovery(context, "revision", true));
		registry.add("37-midstream-goal-missing-remains-fail-closed", this::testMidstreamGoalMissing);
		registry.add("38-running-recovery-background-missing", context -> testPrerequisiteRecovery(context, "background", false));
		registry.add("39-running-recovery-goal-missing", context -> testPrerequisiteRecovery(context, "goal", false));
		registry.add("41-complete-renewal-owned-pending-before", context -> testRenewalOwnedPending(context, "BEFORE"));
		registry.add("42-complete-renewal-owned-pending-after", context -> testRenewalOwnedPending(context, "AFTER"));
		registry.add("43-complete-renewal-owned-pending-neither", context -> testRenewalOwnedPending(context, "NEITHER"));
	}

	private void testFarmAfterAvoidance032(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		ChampionMonstersConfig.load();
		final var managed = createManaged(context.seed() + 32);
		final long profileId = managed.profile().profileId();
		final int objectId = managed.profile().characterObjectId();
		// This stock DwarvenStarting polygon has three Longtail Keltir slots.
		final var anchor = _production.topology().findAnchor("generated.farm.ea72d768f3c8ec3d79c1a530.anchor").orElseThrow();
		moveCanonicalFixture(objectId, L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0).orElseThrow());
		prepareChampionCharacter029(objectId, org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.ARTISAN, Map.of(), 100);
		final var fault = new AtomicReference<FaultPoint>();
		final var transactions = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CANONICAL_WRITES)
			{
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "The virtual settlement reached a World Player.");
			}
			if (fault.compareAndSet(point, null)) { throw new IllegalStateException("032 precommit rollback probe"); }
		});
		try (RuntimeHarness runtime = openRuntime(profileId, transactions))
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 2, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), begun.reason());
			final var seeded = seedChampionFixture029(profileId, transactions.load(profileId).state(), 74L);
			final var goal = bindChampionGoal029(runtime, profileId, anchor.id(), seeded);
			final var spec = PhantomBackgroundGoalSpec.parse(goal);
			final var input = _production.authority().farmInput(seeded, spec, Map.of());
			PhantomAssertions.assertTrue(input.spawnCapacity() > 1 && input.champions() != null && input.champions().red() != null,
				"Expected real same-area stock multiplicity and RED eligibility, capacity=" + input.spawnCapacity());
			PhantomAssertions.assertTrue(input.target().drops().stream().noneMatch(drop -> drop.origin() == PhantomBackgroundModel.DropOrigin.ORDINARY_SPOIL), "Artisan unexpectedly received learned spoil.");
			final var npc = new Monster(NpcData.getInstance().getTemplate(spec.npcId()));
			final var position = seeded.position();
			final var spawn = new Spawn(npc.getTemplate());
			spawn.setXYZ(position.x(), position.y(), position.z());
			npc.setSpawn(spawn);
			npc.disableCoreAI(true);
			npc.spawnMe(position.x(), position.y(), position.z());
			try
			{
				final double npcHp = npc.getCurrentHp();
				final var npcType = npc.getChampionType();
				final var cursor = runtime.historical().status(profileId).orElseThrow();
				final var next = cursor.state().advanceTo(cursor.state().cursorEpochMinute() + 1);
				final long lastAccess = offlineLastAccess034(objectId);
				final int occupiedSlots = runtime.materialization().occupiedPhysicalSlots();
				var before = transactions.load(profileId).state();
				fault.set(FaultPoint.AFTER_CATCHUP_STATE_WRITE);
				var failed = runtime.background().advanceHistorical(profileId, goal, cursor, next);
				if (failed.reason().equals("farm.inventory_projection_refreshed"))
				{
					before = transactions.load(profileId).state();
					failed = runtime.background().advanceHistorical(profileId, goal, cursor, next);
				}
				PhantomAssertions.assertTrue(fault.get() == null && !failed.successful(), "Rollback probe did not reach the writer: " + failed.reason());
				PhantomAssertions.assertEquals(before, transactions.load(profileId).state(), "Rollback changed canonical background state.");
				PhantomAssertions.assertEquals(cursor, runtime.historical().status(profileId).orElseThrow(), "Rollback advanced the cursor.");
				PhantomAssertions.assertTrue(_profiles.findComponent(profileId, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT).isEmpty(), "Rollback stored a farm receipt.");
				final var rolledBackCounts = runtime.background().snapshot().virtualFarmOutcomes();
				PhantomAssertions.assertTrue(!rolledBackCounts.containsKey("RED.AVOIDED") && !rolledBackCounts.containsKey("NORMAL.VICTORY")
					&& !rolledBackCounts.containsKey("HISTORICAL_FARM.BUDGET_MS") && !rolledBackCounts.containsKey("HISTORICAL_FARM.CONTINUATION.NORMAL_WINS"), "Rollback incremented committed telemetry.");
				final var pnc = PhantomNativeContext.decode(_profiles.findComponent(profileId, PhantomNativeContext.COMPONENT_TYPE).orElseThrow().payload());
				final var request = new BatchRequest(before, input.target(), input.rewardPolicy(), input.deathPolicy(), input.experienceTable(), input.levelForExperience(), false, input.mechanics());
				final var model = new PhantomBackgroundModel();
				final var projection = model.evaluate(request, pnc.afterPolicy(), input.champions(), goal.goalId(), goal.revision(), true);
				context.record("036.stock-projection", "encounters=" + projection.encounters() + "; settlement=" + projection.settlement()
					+ "; losses=" + projection.groundLosses() + "; window=" + projection.farmWindow() + "; rng=" + projection.nextRngState());
				PhantomAssertions.assertEquals(6, projection.normalVictories(), "Expected six paid NORMAL wins in the stock window: " + projection.farmWindow());
				PhantomAssertions.assertEquals(12_913L, projection.elapsedMillis(), "Stock elapsed time changed.");
				PhantomAssertions.assertEquals(1_260L, projection.settlement().experience(), "Wrong stock EXP.");
				PhantomAssertions.assertEquals(60L, projection.settlement().skillPoints(), "Wrong stock SP.");
				PhantomAssertions.assertEquals(Map.of(57, 285L, 1060, 10L, 1868, 10L), projection.settlement().creditedLoot(), "Wrong stock item rewards.");
				PhantomAssertions.assertEquals(Map.of(8600, 2L, 8601, 2L, 8610, 2L, 10655, 2L, 10656, 2L), projection.groundLosses(), "Wrong stock ground losses.");
				PhantomAssertions.assertEquals(-1535240721618196917L, projection.nextRngState(), "Wrong stock RNG after the paid window.");
				PhantomAssertions.assertEquals(ChampionType.NORMAL, projection.farmWindow().alternative(), "Expected the stock NORMAL alternative.");
				PhantomAssertions.assertEquals(Outcome.AVOIDED, projection.farmWindow().championOutcomes().getFirst().outcome(), "The fixture did not avoid the first champion.");

				fault.set(FaultPoint.AFTER_OPERATION_COMMIT);
				final var result = runtime.background().advanceHistorical(profileId, goal, cursor, next);
				PhantomAssertions.assertTrue(fault.get() == null && result.status() == PhantomBackgroundService.OperationStatus.IDEMPOTENT,
					"The committed operation was not exactly recovered after the verification fault: " + result.reason());
				PhantomAssertions.assertEquals(projection.elapsedMillis(), result.elapsedMillis(), "The SQL route used different model time.");
				PhantomAssertions.assertEquals(projection.encounters(), result.encounters(), "Different settled encounter count in the SQL route.");
				final var after = transactions.load(profileId).state();
				PhantomAssertions.assertEquals(projection.progress(), after.progress(), "Different projected EXP/SP before the writer.");
				PhantomAssertions.assertEquals(projection.nextClock(), after.clock(), "The exact committed RNG differs from the projection.");
				final var cursorAfter = runtime.historical().status(profileId).orElseThrow();
				PhantomAssertions.assertEquals(next, cursorAfter.state(), "Historical cursor did not advance exactly one minute.");
				verifyChampionRows029(after);
				final var receipt = _profiles.findComponent(profileId, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT).orElseThrow();
				PhantomAssertions.assertEquals(1, receipt.componentSchemaVersion(), "FARM settlement receipt schema must remain v1.");
				final var expectedKey = new PhantomBackgroundOperationKey(profileId, objectId, goal.goalId(), goal.revision(), 0, 0,
					ActionKind.HISTORICAL_FARM, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, _production.authority().hashes(), null,
					new HistoricalIdentity(cursor.state().requestId(), cursor.state().generation(), cursor.state().intervalOrdinal(),
						cursor.state().cursorEpochMinute(), next.cursorEpochMinute(), cursor.state().planIdentity())).digest();
				final var payload = java.nio.ByteBuffer.wrap(receipt.payload());
				final byte[] hash = new byte[32];
				payload.get(hash);
				PhantomAssertions.assertEquals(expectedKey, HexFormat.of().formatHex(hash), "Receipt has another request/operation key.");
				payload.get(hash);
				PhantomAssertions.assertEquals(after.receipt().expectedAfterHash(), HexFormat.of().formatHex(hash), "Receipt has another canonical after hash.");
				PhantomAssertions.assertEquals(expectedKey, after.receipt().operationKey(), "Canonical state has another operation key.");
				PhantomAssertions.assertEquals(projection.settlement().experience(), payload.getLong(), "Different received EXP.");
				PhantomAssertions.assertEquals(projection.settlement().skillPoints(), payload.getLong(), "Different received SP.");
				PhantomAssertions.assertEquals(projection.normalVictories(), payload.getInt(), "NORMAL receipt count changed.");
				PhantomAssertions.assertEquals(projection.championEvidence().type().ordinal(), payload.getInt(), "Wrong tier in final champion evidence.");
				PhantomAssertions.assertEquals(projection.championEvidence().outcome().ordinal(), payload.getInt(), "Wrong final champion outcome.");
				final var credited = new java.util.HashMap<Integer, Long>();
				final var lost = new java.util.HashMap<Integer, Long>();
				for (int count = payload.getInt(); count > 0; count--)
				{
					final int item = payload.getInt();
					final long accepted = payload.getLong();
					final long ground = payload.getLong();
					if (accepted > 0) { credited.put(item, accepted); }
					if (ground > 0) { lost.put(item, ground); }
				}
				PhantomAssertions.assertFalse(payload.hasRemaining(), "Unexpected receipt extension.");
				PhantomAssertions.assertEquals(projection.settlement().creditedLoot(), credited, "Different received items.");
				PhantomAssertions.assertEquals(projection.groundLosses(), lost, "Different ground losses.");
				final var counts = runtime.background().snapshot().virtualFarmOutcomes();
				PhantomAssertions.assertEquals(projection.farmWindow().championOutcomes().stream().filter(e -> e.type() == ChampionType.RED && e.outcome() == Outcome.AVOIDED).count(),
					counts.get("RED.AVOIDED"), "Committed RED avoidance missing.");
				PhantomAssertions.assertEquals((long) projection.normalVictories(), counts.get("NORMAL.VICTORY"), "Committed NORMAL victories missing.");
				PhantomAssertions.assertEquals(1L, counts.get("HISTORICAL_FARM.ALTERNATIVE.SETTLED"), "Committed search result missing.");
				PhantomAssertions.assertEquals(1L, counts.get("HISTORICAL_FARM.COMMIT_RECOVERED"), "Recovered commit not counted exactly once.");
				PhantomAssertions.assertEquals(60_000L, counts.get("HISTORICAL_FARM.CALENDAR_MS"), "Calendar and model time were conflated.");
				PhantomAssertions.assertEquals(result.elapsedMillis(), counts.get("HISTORICAL_FARM.MODEL_MS"), "Committed elapsed time differs.");
				PhantomAssertions.assertEquals(projection.farmWindow().combatMillis(), counts.get("HISTORICAL_FARM.COMBAT_MS"), "Committed combat time differs.");
				PhantomAssertions.assertEquals(projection.farmWindow().championOutcomes().stream().filter(e -> e.outcome() == Outcome.AVOIDED).mapToLong(e -> e.elapsedMillis()).sum(),
					counts.get("HISTORICAL_FARM.AVOIDANCE_MS"), "Committed avoidance time differs.");
				PhantomAssertions.assertEquals(2_000L, counts.get("HISTORICAL_FARM.SEARCH_MS"), "Committed search time differs.");
				PhantomAssertions.assertEquals(1L, counts.get("HISTORICAL_FARM.CONTINUATION.BATCHES"), "Recovered continuation batch missing.");
				PhantomAssertions.assertEquals((long) projection.farmWindow().continuationNormalWins(), counts.get("HISTORICAL_FARM.CONTINUATION.NORMAL_WINS"), "Committed continuation victories differ.");
				PhantomAssertions.assertEquals(projection.farmWindow().continuationMillis(), counts.get("HISTORICAL_FARM.CONTINUATION.MODEL_MS"), "Committed continuation time differs.");
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, runtime.background().advanceHistorical(profileId, goal, cursor, next).status(), "Exact operation did not replay.");
				PhantomAssertions.assertEquals(after, transactions.load(profileId).state(), "Replay changed canonical state.");
				PhantomAssertions.assertEquals(cursorAfter, runtime.historical().status(profileId).orElseThrow(), "Replay changed cursor.");
				PhantomAssertions.assertEquals(receipt, _profiles.findComponent(profileId, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT).orElseThrow(), "Replay changed receipt.");
				PhantomAssertions.assertEquals(counts, runtime.background().snapshot().virtualFarmOutcomes(), "Replay changed committed telemetry.");
				PhantomAssertions.assertEquals(lastAccess, offlineLastAccess034(objectId), "Virtual FARM changed lastAccess.");
				PhantomAssertions.assertEquals(occupiedSlots, runtime.materialization().occupiedPhysicalSlots(), "Virtual FARM occupied a physical slot.");
				PhantomAssertions.assertTrue(World.getInstance().findObject(npc.getObjectId()) == npc && npc.getCurrentHp() == npcHp
					&& npc.getChampionType() == npcType && World.getInstance().findObject(objectId) == null, "Virtual FARM reached a physical actor.");
				context.record("036.historical", "elapsed=" + result.elapsedMillis() + "; combat=" + projection.farmWindow().combatMillis()
					+ "; experience=" + projection.settlement().experience() + "; sp=" + projection.settlement().skillPoints()
					+ "; credited=" + credited + "; lost=" + lost + "; key=" + expectedKey + "; after=" + after.receipt().expectedAfterHash());
			}
			finally { npc.deleteMe(); }
		}
	}

	private void testChampionSettlement029(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig.load();
		for (int scenario = 0; scenario < 3; scenario++)
		{
			final boolean red = scenario != 1;
			final boolean interrupted = scenario == 2;
			final var managed = createManaged(context.seed() + 29 + scenario);
			final long profileId = managed.profile().profileId();
			final int objectId = managed.profile().characterObjectId();
			final var playerClass = red ? org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.SCAVENGER : org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.ARTISAN;
			final var anchor = _production.topology().findAnchor("population.farming.dwarf.20533").orElseThrow();
			moveCanonicalFixture(objectId, L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0).orElseThrow());
			final Map<Integer, Integer> learned = red ? Map.of(42, 1, 254, 1) : Map.of();
			prepareChampionCharacter029(objectId, playerClass, learned);
			final var fault = new AtomicReference<FaultPoint>();
			final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
			{
				if (point == FaultPoint.AFTER_CANONICAL_WRITES)
				{
					PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "A physical Player reached virtual settlement.");
				}
				if (fault.compareAndSet(point, null))
				{
					throw new IllegalStateException("029 precommit rollback probe");
				}
			});
			RuntimeHarness runtime = openRuntime(profileId, transaction);
			try
			{
				final var initial = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + (interrupted ? 1 : 7), context.seed());
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, initial.status(), "Champion fixture could not begin: " + initial.reason());
				final var baseline = seedChampionFixture029(profileId, transaction.load(profileId).state(), red ? 74L : 8L);
				final var goal = bindChampionGoal029(runtime, profileId, anchor.id(), baseline);
				final var spec = PhantomBackgroundGoalSpec.parse(goal);
				final var input = _production.authority().farmInput(baseline, spec, learned);
				final var tiers = input.champions();
				PhantomAssertions.assertTrue(tiers != null && tiers.red() != null && tiers.blue() != null, "Both stock tiers must be eligible in this standalone spawn area.");
				final var tier = red ? tiers.red() : tiers.blue();
				final String scalars = "hp=" + baseline.vitals().currentHp() + "; mp=" + baseline.vitals().currentMp()
					+ "; pAtk=" + baseline.combat().physicalOffense() + "; speed=" + baseline.combat().attackSpeed()
					+ "; loadout=" + baseline.loadout() + "; mechanics=" + input.mechanics()
					+ "; targetHp=" + tier.target().maximumHp() + "; targetPDef=" + tier.target().physicalDefense()
					+ "; targetRegen=" + tier.hpRegenPerTick() + "; incoming100s=" + PhantomBackgroundModel.incomingDamage(baseline.combat(), tier.target(), 100000);
				final var origin = PhantomBackgroundModel.DropOrigin.ORDINARY_SPOIL;
				PhantomAssertions.assertEquals(red, tier.target().drops().stream().anyMatch(drop -> drop.origin() == origin), "Durable learned spoil entitlement is wrong.");
				final var expectedSpoil = tier.target().drops().stream().filter(drop -> drop.origin() == origin).map(Drop::itemId)
					.filter(id -> input.target().drops().stream().noneMatch(drop -> drop.origin() != origin && drop.itemId() == id)).toList();
				final var npc = new Monster(NpcData.getInstance().getTemplate(spec.npcId()));
				final var position = baseline.position();
				final var spawn = new Spawn(npc.getTemplate());
				spawn.setXYZ(position.x(), position.y(), position.z());
				npc.setSpawn(spawn);
				npc.disableCoreAI(true);
				npc.spawnMe(position.x(), position.y(), position.z());
				try
				{
					final double npcHp = npc.getCurrentHp();
					final var npcType = npc.getChampionType();
					for (int minute = 0; minute < 6; minute++)
					{
						final var cursor = runtime.historical().status(profileId).orElseThrow();
						final var next = cursor.state().advanceTo(cursor.state().cursorEpochMinute() + 1);
						final var before = transaction.load(profileId).state();
						final long canonicalAdenaBefore = canonicalAdena030(objectId);
						if (minute == 0)
						{
							fault.set(red ? FaultPoint.AFTER_CATCHUP_STATE_WRITE : FaultPoint.AFTER_CANONICAL_WRITES);
							var failed = championWindow029(runtime, profileId, goal, cursor, next, red);
							if (failed.reason().equals("farm.inventory_projection_refreshed"))
							{
								failed = championWindow029(runtime, profileId, goal, cursor, next, red);
							}
							PhantomAssertions.assertTrue(fault.get() == null && !failed.successful(), "Did not reach the rollback injection: " + failed.reason());
							final var afterFailure = transaction.load(profileId).state();
							PhantomAssertions.assertEquals(before.clock(), afterFailure.clock(), "Rollback changed the encounter or RNG.");
							PhantomAssertions.assertEquals(before.progress(), afterFailure.progress(), "Rollback changed EXP/SP.");
							PhantomAssertions.assertEquals(cursor, runtime.historical().status(profileId).orElseThrow(), "Rollback changed the historical cursor.");
						}
						final var result = championWindow029(runtime, profileId, goal, cursor, next, red);
						PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.SUCCESS, result.status(), "Champion interval did not settle: " + result.reason());
						final var after = transaction.load(profileId).state();
						final var settlement = _profiles.findComponent(profileId, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT);
						PhantomAssertions.assertTrue(World.getInstance().findObject(npc.getObjectId()) == npc && npc.getCurrentHp() == npcHp
							&& npcType == npc.getChampionType() && World.getInstance().findObject(objectId) == null, "Virtual farm reached a physical actor.");
						final var repeated = championWindow029(runtime, profileId, goal, cursor, next, red);
						PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, repeated.status(), "Champion receipt did not replay exactly.");
						PhantomAssertions.assertEquals(after, transaction.load(profileId).state(), "Replay changed canonical state.");
						PhantomAssertions.assertEquals(settlement, _profiles.findComponent(profileId, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT), "Replay changed the exact payout receipt.");
						if (after.clock().champion() != null)
						{
							PhantomAssertions.assertTrue(settlement.isEmpty(), "A continued fight wrote a terminal receipt.");
							PhantomAssertions.assertEquals(tier.type(), after.clock().champion().type(), "The selected tier changed across the window.");
							PhantomAssertions.assertEquals(baseline.progress(), after.progress(), "Partial fight paid EXP/SP.");
							if (interrupted)
							{
								final var loaded = runtime.materialization().materialize(profileId);
								PhantomAssertions.assertEquals(ResultStatus.SUCCESS, loaded.status(), "Normal native admission failed for an interrupted fight.");
								final var nativeState = transaction.load(profileId).state();
								PhantomAssertions.assertTrue(nativeState.clock().champion() == null && nativeState.clock().rngState() == after.clock().rngState(),
									"Native admission did not release the virtual encounter without rerolling.");
								PhantomAssertions.assertEquals(after.progress(), nativeState.progress(), "Native admission paid an interrupted encounter.");
								PhantomAssertions.assertEquals(after.vitals(), nativeState.vitals(), "Native admission refunded paid combat costs.");
								PhantomAssertions.assertEquals(after.position(), nativeState.position(), "Native admission moved away from the committed position.");
								PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerializeIfCurrent(profileId, loaded.snapshot().materializedAtNanos()).status(),
									"Native admission did not complete its normal STORE.");
								context.record("029.materialization", "paid HP and RNG retained; virtual target cleared; normal STORE");
								break;
							}
							runtime.close();
							runtime = openRuntime(profileId, transaction);
							PhantomAssertions.assertEquals(after, transaction.load(profileId).state(), "Open encounter did not survive restart.");
							continue;
						}
						PhantomAssertions.assertEquals(1, result.encounters(), "Expected one champion victory, counters=" + runtime.background().snapshot().virtualFarmOutcomes() + "; " + scalars);
						PhantomAssertions.assertFalse(interrupted, "The native interruption fixture failed to span more than one window.");
						PhantomAssertions.assertEquals(1L, runtime.background().snapshot().virtualFarmOutcomes().get(tier.type().name() + ".VICTORY"), "Live counters did not identify the settled tier.");
						PhantomAssertions.assertTrue(after.progress().experience() > baseline.progress().experience() && after.progress().skillPoints() > baseline.progress().skillPoints(), "Champion did not pay EXP/SP.");
						PhantomAssertions.assertTrue(after.inventory().itemCount(57) > canonicalAdenaBefore, "Champion did not pay Adena.");
						if (red)
						{
							PhantomAssertions.assertTrue(expectedSpoil.stream().anyMatch(id -> after.inventory().itemCount(id) > baseline.inventory().itemCount(id)), "Champion spoil did not reach inventory.");
						}
						verifyChampionRows029(after);
						final var payload = java.nio.ByteBuffer.wrap(settlement.orElseThrow().payload());
						final byte[] hash = new byte[32];
						payload.get(hash);
						PhantomAssertions.assertEquals(after.receipt().operationKey(), java.util.HexFormat.of().formatHex(hash), "Settlement is bound to another operation.");
						payload.get(hash);
						PhantomAssertions.assertEquals(after.receipt().expectedAfterHash(), java.util.HexFormat.of().formatHex(hash), "Settlement is bound to another canonical result.");
						PhantomAssertions.assertEquals(after.progress().experience() - before.progress().experience(), payload.getLong(), "Earned EXP differs from receipt.");
						PhantomAssertions.assertEquals(after.progress().skillPoints() - before.progress().skillPoints(), payload.getLong(), "Earned SP differs from receipt.");
						PhantomAssertions.assertEquals(0, payload.getInt(), "Unexpected NORMAL win in the champion fixture.");
						PhantomAssertions.assertEquals(tier.type().ordinal(), payload.getInt(), "Wrong tier in the settlement.");
						PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundChampionFarm.Outcome.VICTORY.ordinal(), payload.getInt(), "Wrong outcome in the settlement.");
						final int lines = payload.getInt();
						long settledAdena = 0;
						for (int line = 0; line < lines; line++)
						{
							final int itemId = payload.getInt();
							final long credited = payload.getLong();
							final long lost = payload.getLong();
							PhantomAssertions.assertTrue(credited >= 0 && lost >= 0 && (credited > 0 || lost > 0), "Invalid receipt amounts.");
							if (itemId == 57) { settledAdena = credited; }
						}
						PhantomAssertions.assertEquals(after.inventory().itemCount(57) - canonicalAdenaBefore, settledAdena, "Adena receipt differs from the canonical increase.");
						PhantomAssertions.assertFalse(payload.hasRemaining(), "Unexpected bytes in payout receipt.");
						context.record("029." + tier.type(), "npc=" + spec.npcId() + "; exp=" + (after.progress().experience() - baseline.progress().experience())
							+ "; sp=" + (after.progress().skillPoints() - baseline.progress().skillPoints()) + "; adena=" + settledAdena
							+ "; windows=" + (minute + 1) + "; receipt=" + after.receipt().operationKey());
						break;
					}
					if (!interrupted)
					{
						PhantomAssertions.assertTrue(transaction.load(profileId).state().progress().experience() > baseline.progress().experience(), "No durable champion victory in six windows.");
					}
				}
				finally { npc.deleteMe(); }
			}
			finally { runtime.close(); }
		}
	}

	private PhantomBackgroundService.OperationResult championWindow029(RuntimeHarness runtime, long profileId, PhantomGoal goal, Snapshot cursor, PhantomBackgroundCatchupState next, boolean historical)
	{
		return historical ? runtime.background().advanceHistorical(profileId, goal, cursor, next)
			: runtime.background().farm(profileId, goal, 1, 1, PhantomActivityState.BACKGROUND, System.nanoTime());
	}

	private PhantomGoal bindChampionGoal029(RuntimeHarness runtime, long profileId, String anchorId, PhantomBackgroundState baseline)
	{
		PhantomAssertions.assertEquals(anchorId, baseline.position().committedAnchorId(), "The test character is outside the stock spawn anchor.");
		final var oldGoal = runtime.goals().load(profileId).orElseThrow();
		final var previous = runtime.historical().status(profileId).orElseThrow();
		final var constraints = new java.util.HashMap<String, Long>();
		if (baseline.loadout().shotItemId() > 0)
		{
			constraints.put(PhantomBackgroundGoalSpec.SHOT_ITEM, (long) baseline.loadout().shotItemId());
			constraints.put(PhantomBackgroundGoalSpec.SHOT_COUNT, (long) baseline.loadout().shotsPerEncounter());
		}
		// Use a stock standalone target and the exact persisted replan contract.
		// This fixture isolates settlement from the planner's preferred level band.
		final var goal = new PhantomGoal(oldGoal.goal().goalId(), PhantomBackgroundGoalSpec.GOAL_TYPE, PhantomGoalStatus.ACTIVE,
			new PhantomDomainRef("profile", Long.toString(profileId)), new PhantomDomainRef("npc", "20533"), 1, 0, "background.farm",
			List.of(new PhantomDomainRef("background.farm", "20533@" + anchorId)), new PhantomDomainRef("topology.anchor", anchorId),
			"farm.background", 500, 0, 0, 0, constraints, "background.catchup.plan", oldGoal.goal().revision() + 1);
		final var state = previous.state();
		new PhantomBackgroundCatchupStore(_profiles, runtime.goals()).replacePlan(profileId, previous,
			state.withPlan(goal.goalId(), goal.revision(), state.planOrdinal() + 1, "a".repeat(64), state.knowledgeGeneration(), state.topologyGeneration()), oldGoal, goal);
		return goal;
	}

	private void prepareChampionCharacter029(int id, org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass playerClass, Map<Integer, Integer> learned) throws Exception
	{
		prepareChampionCharacter029(id, playerClass, learned, Integer.MAX_VALUE);
	}

	private void prepareChampionCharacter029(int id, org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass playerClass, Map<Integer, Integer> learned, int currentHpLimit) throws Exception
	{
		final int level = 30;
		final var template = org.l2jmobius.gameserver.data.xml.PlayerTemplateData.getInstance().getTemplate(playerClass);
		final int hp = (int) template.getBaseHpMax(level);
		final int mp = (int) template.getBaseMpMax(level);
		try (var connection = DatabaseFactory.getConnection();
			var actor = connection.prepareStatement("UPDATE characters SET classid=?,base_class=?,race=?,level=?,exp=?,maxHp=?,curHp=?,maxMp=?,curMp=? WHERE charId=? AND online=0");
			var unEquip = connection.prepareStatement("UPDATE items SET loc='INVENTORY',loc_data=0 WHERE owner_id=? AND loc='PAPERDOLL' AND loc_data=5");
			var weapon = connection.prepareStatement("INSERT INTO items (owner_id,item_id,count,loc,loc_data,enchant_level,object_id,custom_type1,custom_type2,mana_left,time) VALUES (?,129,1,'PAPERDOLL',5,0,?,0,0,-1,-1)");
			var skill = connection.prepareStatement("INSERT INTO character_skills (charId,skill_id,skill_level,class_index) VALUES (?,?,?,0) ON DUPLICATE KEY UPDATE skill_level=VALUES(skill_level)"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Champion fixture database.");
			actor.setInt(1, playerClass.getId()); actor.setInt(2, playerClass.getId()); actor.setInt(3, playerClass.getRace().ordinal());
			actor.setInt(4, level); actor.setLong(5, ExperienceData.getInstance().getExpForLevel(level));
			actor.setInt(6, hp); actor.setInt(7, Math.min(hp, currentHpLimit)); actor.setInt(8, mp); actor.setInt(9, mp); actor.setInt(10, id);
			PhantomAssertions.assertEquals(1, actor.executeUpdate(), "Champion character was not offline.");
			unEquip.setInt(1, id); unEquip.executeUpdate();
			weapon.setInt(1, id); weapon.setInt(2, IdManager.getInstance().getNextId()); weapon.executeUpdate();
			for (var rank : learned.entrySet())
			{
				skill.setInt(1, id); skill.setInt(2, rank.getKey()); skill.setInt(3, rank.getValue()); skill.addBatch();
			}
			skill.executeBatch();
		}
	}

	private PhantomBackgroundState seedChampionFixture029(long profileId, PhantomBackgroundState state, long seed)
	{
		return replaceFixtureBaseline(profileId, copyWithPositionAndClock(state, state.position(), new Clock(seed, 0, 0)));
	}

	private PhantomBackgroundState replaceFixtureBaseline(long profileId, PhantomBackgroundState seeded)
	{
		final var nativeType = org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext.COMPONENT_TYPE;
		final var before = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
		final var scalar = _profiles.findComponent(profileId, nativeType).orElseThrow();
		final byte[] payload = new PhantomBackgroundStateCodec().encode(seeded);
		_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, before.rowVersion(), before.componentSchemaVersion(), payload);
		final var rebound = org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext.decode(scalar.payload()).rebind(before.rowVersion() + 1, payload);
		_profiles.updateComponent(profileId, nativeType, scalar.rowVersion(), scalar.componentSchemaVersion(), rebound.encode());
		return seeded;
	}

	private static void verifyChampionRows029(PhantomBackgroundState after) throws Exception
	{
		try (var connection = DatabaseFactory.getConnection();
			var xp = connection.prepareStatement("SELECT exp,sp,online FROM characters WHERE charId=?");
			var items = connection.prepareStatement("SELECT item_id,SUM(count) FROM items WHERE owner_id=? AND loc='INVENTORY' GROUP BY item_id"))
		{
			final int id = after.identity().characterObjectId();
			xp.setInt(1, id);
			try (var rows = xp.executeQuery())
			{
				PhantomAssertions.assertTrue(rows.next() && rows.getLong(1) == after.progress().experience()
					&& rows.getLong(2) == after.progress().skillPoints() && rows.getInt(3) == 0, "EXP/SP did not reach the offline canonical character.");
			}
			final var canonical = new java.util.HashMap<Integer, Long>();
			items.setInt(1, id);
			try (var rows = items.executeQuery())
			{
				while (rows.next()) { canonical.put(rows.getInt(1), rows.getLong(2)); }
			}
			for (int itemId : after.inventory().mutableItemIds())
			{
				PhantomAssertions.assertEquals(canonical.getOrDefault(itemId, 0L), after.inventory().itemCount(itemId), "Champion reward differed in items: " + itemId);
			}
		}
	}

	private static long canonicalAdena030(int objectId) throws Exception
	{
		try (var connection = DatabaseFactory.getConnection();
			var wallet = connection.prepareStatement("SELECT COALESCE(SUM(count),0) FROM items WHERE owner_id=? AND item_id=57 AND loc='INVENTORY'"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Expected the isolated test wallet.");
			wallet.setInt(1, objectId);
			try (var rows = wallet.executeQuery())
			{
				PhantomAssertions.assertTrue(rows.next(), "Missing canonical wallet result.");
				return rows.getLong(1);
			}
		}
	}

	private void testOfflineSpoil028(PhantomTestContext context) throws Exception
	{
		testOfflineSpoil028(context, false);
	}

	private void testOfflineSpoil028(PhantomTestContext context, boolean privateStats) throws Exception
	{
		requireTest33332();
		final var managed = createSpoilFixture(context, privateStats);
		final long profileId = managed.profile().profileId();
		final int objectId = managed.profile().characterObjectId();
		final var dwarf = org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.DWARVEN_FIGHTER;
		final Map<Integer, Integer> learned = Map.of(254, 1, 42, 1); // Stock Dwarven Fighter ranks at level 10.
		final var transaction = new PhantomBackgroundTransaction();
		try (var runtime = openRuntime(profileId, transaction))
		{
			final int window = 16;
			final var start = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + window, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, start.status(), "Spoil baseline failed: " + start.reason());
			if (privateStats)
			{
				installTestRestObserver(runtime, () -> true);
				runtime.historical().bindNativeStatsAdmission((id, _) -> id == profileId);
			}
			for (int minute = 0; minute < window; minute++)
			{
				final var before = transaction.load(profileId).state();
				final var goal = runtime.goals().load(profileId).orElseThrow().goal();
				if (PhantomBackgroundGoalSpec.GOAL_TYPE.equals(goal.goalType()) && before.state() == PhantomBackgroundState.State.READY)
				{
					final var spec = PhantomBackgroundGoalSpec.parse(goal);
					final var eligible = _production.authority().tryFarmInput(before, spec, learned);
					final var unlearned = _production.authority().tryFarmInput(before, spec, Map.of());
					if (eligible.successful() && unlearned.successful())
					{
						final var deathDrops = unlearned.input().target().drops();
						final var spoilOrigin = PhantomBackgroundModel.DropOrigin.ORDINARY_SPOIL;
						PhantomAssertions.assertFalse(deathDrops.stream().anyMatch(drop -> drop.origin() == spoilOrigin), "Unlearned character obtained spoil entitlement.");
						final var normal = deathDrops.stream().map(PhantomBackgroundModel.Drop::itemId).collect(java.util.stream.Collectors.toSet());
						final var exclusive = eligible.input().target().drops().stream().filter(drop -> drop.origin() == spoilOrigin && !normal.contains(drop.itemId())).map(PhantomBackgroundModel.Drop::itemId).distinct().toList();
						final var npc = new Monster(NpcData.getInstance().getTemplate(spec.npcId()));
						final var position = before.position();
						final var spawn = new Spawn(npc.getTemplate());
						spawn.setXYZ(position.x(), position.y(), position.z());
						npc.setSpawn(spawn);
						npc.disableCoreAI(true);
						npc.spawnMe(position.x(), position.y(), position.z());
						try
						{
							final double hp = npc.getCurrentHp();
							final var result = runtime.historical().advance(profileId, 1, 1);
							final var after = transaction.load(profileId).state();
							PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, result.status(), "Spoil window did not advance: " + result.reason());
							PhantomAssertions.assertTrue(World.getInstance().findObject(npc.getObjectId()) == npc && !npc.isDead() && npc.getCurrentHp() == hp
								&& World.getInstance().findObject(objectId) == null, "Virtual spoil changed the live NPC or left a Player in World.");
							for (int itemId : exclusive)
							{
								final long added = after.inventory().itemCount(itemId) - before.inventory().itemCount(itemId);
								if (added > 0 && after.progress().experience() > before.progress().experience()
									&& (!privateStats || runtime.background().snapshot().virtualFarmOutcomes().getOrDefault("NATIVE_STATS.LEVEL_UP.SUCCESS", 0L) > 0))
								{
									final var proof = transaction.readAcquisitionEligibility(profileId, objectId, 0, dwarf.getId(),
										List.of(42, 254), after.hashes().progression(), after.hashes());
									PhantomAssertions.assertTrue(proof.successful() && learned.equals(proof.snapshot().skillLevels()), "Spoil ranks were not durable.");
									try (var connection = DatabaseFactory.getConnection();
										var item = connection.prepareStatement("SELECT COALESCE(SUM(count),0) FROM items WHERE owner_id=? AND item_id=? AND loc='INVENTORY'"))
									{
										item.setInt(1, objectId); item.setInt(2, itemId);
										try (var rows = item.executeQuery())
										{
											PhantomAssertions.assertTrue(rows.next(), "Canonical spoil item query failed.");
											PhantomAssertions.assertEquals(after.inventory().itemCount(itemId), rows.getLong(1), "Spoil inventory did not reach the canonical item rows.");
										}
									}
									context.record(privateStats ? "033.spoil" : "028.spoil", "npc=" + spec.npcId() + "; item=" + itemId + "; count=" + added + "; ranks=" + learned);
									return;
								}
							}
							continue;
						}
						finally { npc.deleteMe(); }
					}
				}
				final var result = runtime.historical().advance(profileId, 1, 1);
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, result.status(), "Spoil route did not advance: " + result.reason());
			}
			throw new AssertionError("No stock spoil-only item was obtained in the bounded TEST window.");
		}
	}

	private void testDeadWindow028(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final var managed = createManaged(context.seed() + 28);
		final long profileId = managed.profile().profileId();
		final int objectId = managed.profile().characterObjectId();
		try (var connection = DatabaseFactory.getConnection();
			var statement = connection.prepareStatement("UPDATE characters SET curHp=0 WHERE charId=? AND online=0"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "DEAD fixture database.");
			statement.setInt(1, objectId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "DEAD fixture character was not offline.");
		}
		final var writes = new java.util.concurrent.atomic.AtomicInteger();
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CANONICAL_WRITES) { writes.incrementAndGet(); }
		});
		try (var runtime = openRuntime(profileId, transaction))
		{
			final int minutes = 8;
			final var start = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + minutes, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, start.status(), "DEAD baseline failed: " + start.reason());
			final var before = transaction.load(profileId).state();
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.DEAD, before.state(), "Canonical fixture did not load DEAD.");
			final int previousWrites = writes.get();
			final var closed = runtime.historical().advance(profileId, 1, minutes);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, closed.status(), "DEAD window failed: " + closed.reason());
			PhantomAssertions.assertEquals(minutes, closed.advancedIntervals(), "One exact empty write did not consume its available owned DEAD time.");
			PhantomAssertions.assertEquals(1, closed.workIntervals(), "The queue was charged elapsed minutes rather than one DEAD write.");
			PhantomAssertions.assertEquals(previousWrites + 1, writes.get(), "DEAD window did not use one write.");
			PhantomAssertions.assertEquals(start.snapshot().state().requestId(), closed.snapshot().state().requestId(), "DEAD window replaced its owner.");
			PhantomAssertions.assertEquals(Status.COMPLETE, closed.snapshot().state().status(), "DEAD history stayed pending.");
			final var dead = transaction.load(profileId).state();
			PhantomAssertions.assertEquals(before.progress(), dead.progress(), "DEAD minute granted EXP/SP.");
			PhantomAssertions.assertEquals(before.inventory(), dead.inventory(), "DEAD minute granted inventory.");
			PhantomAssertions.assertEquals(before.vitals(), dead.vitals(), "DEAD minute changed HP/MP.");
			final var recovery = runtime.background().recover(profileId, runtime.goals().load(profileId).orElseThrow().goal(), PhantomActivityState.WARM);
			PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.SUCCESS, recovery.status(), "Native recovery did not follow history: " + recovery.reason());
			final var ready = transaction.load(profileId).state();
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.READY, ready.state(), "Town return was not durably READY.");
			PhantomAssertions.assertTrue(ready.vitals().currentHp() > 0, "Town return did not persist positive HP.");
			PhantomAssertions.assertEquals(closed.snapshot(), runtime.historical().status(profileId).orElseThrow(), "Native recovery changed the historical receipt.");
			final long nextMinute = closed.snapshot().state().cursorEpochMinute();
			final var successor = runtime.historical().begin(profileId, nextMinute, nextMinute + 1, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, successor.status(), "Town return did not admit the next elapsed interval: " + successor.reason());
			PhantomAssertions.assertFalse(closed.snapshot().state().requestId().equals(successor.snapshot().state().requestId()), "Recovery reused the closed DEAD request.");
			final var worked = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, worked.status(), "Town return did not permit the next interval: " + worked.reason());
			PhantomAssertions.assertEquals(nextMinute + 1, worked.snapshot().state().cursorEpochMinute(), "Post-return window lost virtual time.");
			PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Post-return history retained a native lifetime.");
			context.record("028.deadSuccessor", "cursor=" + nextMinute + "->" + worked.snapshot().state().cursorEpochMinute());
		}
	}

	private void testStaleDeadCapacity028(PhantomTestContext context, boolean knowledgeOnly) throws Exception
	{
		requireTest33332();
		final var dead = createManaged(context.seed() + 28);
		final long profileId = dead.profile().profileId();
		final int objectId = dead.profile().characterObjectId();
		final long occupyingProfile = createManaged(context.seed() + 2).profile().profileId();
		final long competingProfile = createManaged(context.seed() + 3).profile().profileId();
		try (var connection = DatabaseFactory.getConnection();
			var statement = connection.prepareStatement("UPDATE characters SET curHp=0 WHERE charId=? AND online=0"))
		{
			statement.setInt(1, objectId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "Stale DEAD fixture character was not offline.");
		}
		final var abortClockCommit = new java.util.concurrent.atomic.AtomicBoolean();
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CATCHUP_STATE_WRITE && abortClockCommit.getAndSet(false))
			{ throw new IllegalStateException("Injected rollback after clock cursor write."); }
		});
		try (var runtime = openRuntime(profileId, transaction))
		{
			final var opened = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, opened.status(), "Stale DEAD fixture baseline failed: " + opened.reason());
			final var baseline = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.DEAD, baseline.state(), "Expected a canonical DEAD baseline.");
			final var current = baseline.hashes();
			final var storedHashes = knowledgeOnly ? new Hashes("old-" + current.knowledge(), current.topology(), current.progression(), current.commerce())
				: new Hashes(current.knowledge(), "old-" + current.topology(), current.progression(), current.commerce());
			final var staleState = copyBackgroundWithHashes(baseline, storedHashes);
			final var background = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
			final var scalar = _profiles.findComponent(profileId, org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext.COMPONENT_TYPE).orElseThrow();
			final byte[] payload = new PhantomBackgroundStateCodec().encode(staleState);
			final var reboundBackground = _profiles.updateComponent(profileId, background.componentType(), background.rowVersion(), background.componentSchemaVersion(), payload);
			final var reboundScalar = org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext.decode(scalar.payload()).rebind(reboundBackground.rowVersion(), payload);
			_profiles.updateComponent(profileId, scalar.componentType(), scalar.rowVersion(), scalar.componentSchemaVersion(), reboundScalar.encode());
			final var history = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final var pending = history.replace(profileId, opened.snapshot(), copyWithHashes(opened.snapshot().state(), storedHashes));
			PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.SUCCESS,
				runtime.transaction().nativeContext(profileId, objectId).status(), "Stale fixture lost its exact PNC before the capacity check.");

			final var ecologyCatalog = PhantomPopulationEcologyCatalog.load(context.moduleRoot().resolve("dist/game/data/phantoms/population/high-five-ecology-v1.xml"), _catalog,
				PhantomSocialCatalog.load(context.moduleRoot().resolve("dist/game/data/phantoms/social/high-five-social-v1.xml")));
			final var ecologyStore = new PhantomPopulationEcologyStore(_profiles);
			final var preset = PhantomPopulationEcologyState.Preset.LIVING;
			final var assignment = ecologyCatalog.assign(preset, dead.state().populationGeneration(), dead.state().creationOrdinal(),
				dead.state().deterministicSeed(), FROM_MINUTE, 0, 0, dead.state().scheduleTemplate());
			final long target = pending.state().targetEpochMinute();
			ecologyStore.insert(profileId, assignment.advanceCalendar(FROM_MINUTE).beginRequest(pending.state().requestId(), target));
			final var scheduler = new AtomicReference<PhantomPopulationEcologyService>();
			final var attempts = new ArrayList<PhantomHistoricalBackgroundService.Result>();
			final var bridge = new PhantomPopulationEcologyService.HistoricalPort()
			{
				@Override public Optional<Snapshot> status(long id) { return runtime.historical().status(id); }
				@Override public PhantomHistoricalBackgroundService.Result begin(long id, long from, long to, long seed)
				{
					throw new AssertionError("Ecology replaced the stalled request instead of retrying it.");
				}
				@Override public PhantomHistoricalBackgroundService.Result advance(long id, int intervals, int minutes)
				{
					PhantomAssertions.assertTrue(scheduler.get().dueSnapshot(id).running(), "Historical advance lacked its ecology claim.");
					PhantomAssertions.assertEquals("historical.advance", scheduler.get().progressSnapshot(id).currentStage(), "Ecology did not publish the real advance stage.");
					final var result = runtime.historical().advance(id, intervals, minutes);
					attempts.add(result);
					return result;
				}
			};
			final var ecology = new PhantomPopulationEcologyService(ecologyCatalog, _catalog, ecologyStore, bridge,
				id -> runtime.materialization().find(id).isPresent(), id -> "", java.time.Clock.fixed(Instant.ofEpochSecond(target * 60), ZoneOffset.UTC),
				ZoneOffset.UTC, preset, 0, 10, worker -> { worker.run(); return true; });
			scheduler.set(ecology);
			ecology.installRuntime(id -> id == profileId ? Optional.of(dead) : Optional.empty(), new PhantomPopulationEcologyService.PopulationEvents()
			{
				@Override public void requestArchive(long id) {}
				@Override public void reconcilePopulation() {}
				@Override public void ecologyFenceChanged(long id) {}
			});
			ecology.enablePeriodicDueMode();
			ecology.register(dead);

			final var currentObservationClear = new java.util.concurrent.atomic.AtomicBoolean();
			runtime.materialization().installSoftCleanupAdmission(_ -> currentObservationClear.get());
			final var holder = runtime.materialization().materialize(occupyingProfile);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, holder.status(), "Native slot fixture did not materialize.");
			final long holderEpoch = holder.snapshot().materializedAtNanos();
			try
			{
				PhantomAssertions.assertEquals(runtime.materialization().physicalCeiling(), runtime.materialization().occupiedPhysicalSlots(), "Native slot fixture did not fill the cap.");
				if (knowledgeOnly)
				{
					abortClockCommit.set(true);
					final var rejected = runtime.historical().advance(profileId, 1, 1);
					PhantomAssertions.assertFalse(abortClockCommit.get(), "Knowledge-only write did not reach its injected rollback.");
					PhantomAssertions.assertEquals(ResultStatusCode.RETRY, rejected.status(), "Clock-only rollback did not retry.");
					PhantomAssertions.assertEquals(pending, history.load(profileId).orElseThrow(), "Clock-only rollback advanced the durable cursor.");
					PhantomAssertions.assertEquals(staleState, runtime.transaction().load(profileId).state(), "Clock-only rollback mutated the persisted corpse.");
				}
				for (int pulse = 0; pulse < 4 && attempts.isEmpty(); pulse++) { ecology.onPopulationPulse(); }
				PhantomAssertions.assertEquals(1, attempts.size(), "The waiting request did not receive one bounded ecology claim.");
				final var refused = attempts.getFirst();
				if (knowledgeOnly)
				{
					PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, refused.status(), "Knowledge-only DEAD waited for unnecessary native refresh: " + refused.reason());
					PhantomAssertions.assertEquals(1, refused.workIntervals(), "Knowledge-only DEAD did not batch the empty range.");
					PhantomAssertions.assertEquals(8, refused.advancedIntervals(), "Knowledge-only DEAD did not settle the entire range.");
					PhantomAssertions.assertEquals(pending.state().requestId(), refused.snapshot().state().requestId(), "Clock-only settlement replaced history ownership.");
					PhantomAssertions.assertEquals(storedHashes, refused.snapshot().state().authorityHashes(), "Clock-only history promoted stale knowledge.");
					final var persisted = runtime.transaction().load(profileId).state();
					PhantomAssertions.assertEquals(storedHashes, persisted.hashes(), "Clock-only background promoted stale knowledge.");
					PhantomAssertions.assertEquals(staleState.progress(), persisted.progress(), "Clock-only settlement changed progression.");
					PhantomAssertions.assertEquals(staleState.vitals(), persisted.vitals(), "Clock-only settlement changed vitals.");
					PhantomAssertions.assertEquals(staleState.inventory(), persisted.inventory(), "Clock-only settlement changed inventory.");
					PhantomAssertions.assertEquals(staleState.clock(), persisted.clock(), "Clock-only settlement changed model time or debt.");
					PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "Knowledge-only DEAD entered World.");
					PhantomAssertions.assertTrue(runtime.materialization().find(occupyingProfile).isPresent(), "Clock-only DEAD displaced the native holder.");
					PhantomAssertions.assertFalse(ecologyStore.load(profileId).orElseThrow().state().requestPending(), "Ecology retained the settled request.");
					ecology.beginStop();
					context.record("028.knowledgeOnlyDead", "native=0; work=1; minutes=8");
					return;
				}
				PhantomAssertions.assertEquals(ResultStatusCode.RETRY, refused.status(), "An unavailable native refresh should retry.");
				PhantomAssertions.assertEquals("catchup.recovery.materialize_capacity_reached", refused.reason(), "Stale DEAD retry did not identify its native slot barrier.");
				PhantomAssertions.assertEquals(pending, refused.snapshot(), "Unavailable native refresh changed the exact history.");
				PhantomAssertions.assertEquals(staleState, runtime.transaction().load(profileId).state(), "Unavailable native refresh changed the corpse.");
				final var delayed = ecology.progressSnapshot(profileId);
				PhantomAssertions.assertTrue(delayed.nextRetryMillis() > 0 && !ecology.dueSnapshot(profileId).running(), "Ecology did not release the claim into bounded retry.");
				PhantomAssertions.assertEquals(profileId, runtime.materialization().historicalCapacityWaiter(), "The eligible request did not reach native admission.");
				PhantomAssertions.assertEquals(ResultStatus.SOFT_RECLAIM_DEFERRED,
					runtime.materialization().dematerializeIfCurrent(occupyingProfile, holderEpoch).status(), "Final observation fence did not protect the holder.");
				currentObservationClear.set(true);
				try (var action = runtime.materialization().tryAcquireAction(occupyingProfile).orElseThrow())
				{
					PhantomAssertions.assertEquals(ResultStatus.SOFT_RECLAIM_DEFERRED,
						runtime.materialization().dematerializeIfCurrent(occupyingProfile, holderEpoch).status(), "An action holder was reclaimed.");
				}
				context.record("028.staleDeadUnavailable", refused.reason());
			}
			finally
			{
				final var stored = knowledgeOnly ? runtime.materialization().dematerialize(occupyingProfile)
					: runtime.materialization().dematerializeIfCurrent(occupyingProfile, holderEpoch);
				PhantomAssertions.assertEquals(ResultStatus.SUCCESS, stored.status(), "The exact idle holder did not release its slot by canonical STORE.");
			}

			final var overtaking = runtime.materialization().materialize(competingProfile);
			if (overtaking.status() == ResultStatus.SUCCESS) { runtime.materialization().dematerialize(competingProfile); }
			PhantomAssertions.assertEquals(ResultStatus.CAPACITY_REACHED, overtaking.status(), "Ordinary admission overtook the waiting historical refresh.");
			for (int pulse = 0; pulse < 4 && attempts.size() < 2; pulse++) { ecology.onPopulationPulse(); }
			PhantomAssertions.assertEquals(2, attempts.size(), "Ecology did not reclaim the delayed request after slot release.");
			final var resumed = attempts.getLast();
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, resumed.status(), "Stale DEAD did not resume after slot release: " + resumed.reason() + ", lifecycle=" + runtime.lifecycleFailure());
			PhantomAssertions.assertEquals(pending.state().requestId(), resumed.snapshot().state().requestId(), "Stale DEAD replaced the pending request.");
			PhantomAssertions.assertEquals(FROM_MINUTE + 8, resumed.snapshot().state().cursorEpochMinute(), "Stale DEAD lost or replayed an interval.");
			final var refreshed = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(current, refreshed.hashes(), "Native refresh did not install current authority.");
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.DEAD, refreshed.state(), "Empty history revived the fixture.");
			PhantomAssertions.assertEquals(baseline.progress(), refreshed.progress(), "Stale DEAD history granted progression.");
			PhantomAssertions.assertEquals(baseline.inventory(), refreshed.inventory(), "Stale DEAD history granted inventory.");
			PhantomAssertions.assertFalse(ecologyStore.load(profileId).orElseThrow().state().requestPending(), "Ecology did not consume the completed inner request.");
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(competingProfile).status(), "Served historical reservation still blocked ordinary admission.");
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(competingProfile).status(), "Ordinary competitor was not stored.");
			ecology.beginStop();
			context.record("028.staleDeadResumed", "work=" + resumed.workIntervals() + "; minutes=" + resumed.advancedIntervals());
		}
	}

	private void testHistoricalAdmissionHandover028(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final long oldest = createManaged(context.seed()).profile().profileId();
		final long ready = createManaged(context.seed() + 1).profile().profileId();
		final long ordinary = createManaged(context.seed() + 2).profile().profileId();
		try (var runtime = openRuntime(oldest, new PhantomBackgroundTransaction()))
		{
			final var admission = runtime.materialization();
			final var historical = runtime.historical();
			final var holder = admission.materialize(ordinary);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, holder.status(), "Ordinary slot fixture did not materialize.");
			final var first = historical.begin(oldest, FROM_MINUTE, FROM_MINUTE + 8, context.seed());
			final var second = historical.begin(ready, FROM_MINUTE, FROM_MINUTE + 8, context.seed() + 1);
			PhantomAssertions.assertEquals(ResultStatusCode.RETRY, first.status(), "Oldest refresh did not wait for capacity.");
			PhantomAssertions.assertEquals(ResultStatusCode.RETRY, second.status(), "Second refresh did not wait for capacity.");
			PhantomAssertions.assertEquals(oldest, admission.historicalCapacityWaiter(), "Oldest validated waiter did not acquire priority.");
			PhantomAssertions.assertEquals(ready, admission.historicalCapacityWaiter(id -> id != oldest), "A no-longer-eligible head prevented an eligible requester from seeking a safe STORE.");
			PhantomAssertions.assertTrue(admission.hasHistoricalCapacityDemand(ready), "The eligible requester lost an already selected STORE because another request moved to the head.");
			PhantomAssertions.assertFalse(admission.hasHistoricalCapacityDemand(ordinary), "The holder has no historical request.");
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, admission.dematerializeIfCurrent(ordinary, holder.snapshot().materializedAtNanos()).status(), "Idle holder did not STORE.");
			PhantomAssertions.assertEquals(ResultStatusCode.RETRY, historical.advance(ready, 1, 1).status(), "An immediate retry overtook the oldest refresh.");
			Thread.sleep(650);
			final var served = historical.advance(ready, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, served.status(), "Inactive queue head pinned a free slot despite a ready refresh: " + served.reason());
			PhantomAssertions.assertEquals(second.snapshot().state().requestId(), served.snapshot().state().requestId(), "Slot handover changed the ready request.");
			PhantomAssertions.assertEquals(first.snapshot(), historical.status(oldest).orElseThrow(), "Skipping an inactive waiter changed durable ownership.");
			if (admission.materialize(ordinary).status() != ResultStatus.SUCCESS)
			{
				Thread.sleep(2100);
				PhantomAssertions.assertEquals(ResultStatus.SUCCESS, admission.materialize(ordinary).status(), "An inactive refresh indefinitely reserved the ordinary slot.");
			}
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, admission.dematerialize(ordinary).status(), "Returning ordinary did not STORE.");
			final var resumed = historical.advance(oldest, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, resumed.status(), "The original refresh no longer owned its retry: " + resumed.reason());
			PhantomAssertions.assertEquals(first.snapshot().state().requestId(), resumed.snapshot().state().requestId(), "Rejoining refresh lost its cursor ownership.");
			context.record("028.capacityHandover", "active refresh and ordinary admission progressed behind an inactive head");
		}
	}

	private void testOfflineCareer028(PhantomTestContext context) throws Exception
	{
		testOfflineCareer028(context, false);
	}

	private void testOfflineCareer028(PhantomTestContext context, boolean saturated) throws Exception
	{
		requireTest33332();
		final var managed = createManaged(context.seed());
		final long profileId = managed.profile().profileId();
		final int objectId = managed.profile().characterObjectId();
		final var anchor = _production.topology().findAnchor("population.farming.human-mystic.20481").orElseThrow();
		final var location = L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0).orElseThrow();
		moveCanonicalFixture(objectId, location);
		final long startingExp = ExperienceData.getInstance().getExpForLevel(4) - 1;
		try (var connection = DatabaseFactory.getConnection();
			var statement = connection.prepareStatement("UPDATE characters SET level=3,exp=? WHERE charId=? AND online=0"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Career fixture database.");
			statement.setLong(1, startingExp);
			statement.setInt(2, objectId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "Career fixture could not seed the near-threshold offline character.");
		}
		final var commitsWithoutPlayer = new java.util.concurrent.atomic.AtomicInteger();
		final var privateCommits = new java.util.concurrent.atomic.AtomicInteger();
		final var privateExpected = new java.util.concurrent.atomic.AtomicBoolean();
		final var allowedOffscreen = new java.util.concurrent.atomic.AtomicBoolean(true);
		final var arrivalDuringStore = new java.util.concurrent.atomic.AtomicBoolean();
		final var intentDuringStore = new java.util.concurrent.atomic.AtomicBoolean();
		final var acceptedIntent = new java.util.concurrent.atomic.AtomicBoolean();
		final var failBeforeCommit = new java.util.concurrent.atomic.AtomicBoolean();
		final var rolledBackCommitReply = new java.util.concurrent.atomic.AtomicBoolean();
		final var committedStores = new java.util.concurrent.atomic.AtomicInteger();
		final var replayLostReply = new java.util.concurrent.atomic.AtomicBoolean();
		final var inventoryIds = new java.util.ArrayList<Integer>();
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CANONICAL_WRITES)
			{
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "Virtual settlement saw a physical character.");
				commitsWithoutPlayer.incrementAndGet();
			}
			if (point == FaultPoint.BEFORE_CAPTURE_COMMIT && privateExpected.get())
			{
				PhantomAssertions.assertEquals(null, World.getInstance().getPlayer(objectId), "Native stat STORE published a Player.");
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "Native stat STORE published a World object.");
				PhantomAssertions.assertFalse(org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId), "Native stat STORE registered autosave.");
				for (int id : inventoryIds) { PhantomAssertions.assertEquals(null, World.getInstance().findObject(id), "Native stat STORE published inventory."); }
				final var owner = PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(objectId);
				PhantomAssertions.assertTrue(owner != null && owner.ownerKind() == PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM, "Native stat STORE lost its identity owner.");
				PhantomAssertions.assertEquals(null, PhantomIdentityLeaseRegistry.getInstance().tryAcquire(objectId, PhantomIdentityLeaseRegistry.OwnerKind.REAL_LOGIN), "Real login obtained a competing identity during private STORE.");
				privateCommits.incrementAndGet();
				if (arrivalDuringStore.getAndSet(false)) { allowedOffscreen.set(false); }
				else if (intentDuringStore.getAndSet(false)) { acceptedIntent.set(true); }
				else if (failBeforeCommit.getAndSet(false)) { throw new IllegalStateException("Injected rollback before private native stat commit"); }
			}
			if (point == FaultPoint.AFTER_NATIVE_STATS_COMMIT)
			{
				committedStores.incrementAndGet();
				if (replayLostReply.getAndSet(false)) { throw new IllegalStateException("Injected lost response for private native stat STORE"); }
			}
			if (point == FaultPoint.DURING_NATIVE_STATS_COMMIT && rolledBackCommitReply.getAndSet(false))
			{
				acceptedIntent.set(true);
				throw new IllegalStateException("Injected uncertain rollback with a newly accepted native intent");
			}
		});
		RuntimeHarness runtime = openRuntime(profileId, transaction);
		try
		{
			if (saturated) { installTestRestObserver(runtime, allowedOffscreen::get); }
			final var initial = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + (saturated ? 3 : 8), context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, initial.status(), "Career fixture did not capture baseline: " + initial.reason());
			final var baseline = transaction.load(profileId).state();
			PhantomAssertions.assertEquals(startingExp, baseline.progress().experience(), "Native baseline changed the fixture EXP.");
			var experience = startingExp;
			int awarded = 0;
			long occupyingProfile = 0;
			long occupyingEpoch = 0;
			long lastAccessBefore = 0;
			final var outcomes = new ArrayList<String>();
			for (int minute = 0; minute < 8; minute++)
			{
				final var cursor = runtime.historical().status(profileId).orElseThrow();
				final var result = runtime.historical().advance(profileId, 1, 1);
				final var after = transaction.load(profileId).state();
				if (occupyingProfile != 0)
				{
					PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Private recapture changed physical occupancy.");
					PhantomAssertions.assertEquals(occupyingEpoch, runtime.materialization().find(occupyingProfile).orElseThrow().materializedAtNanos(), "Private recapture evicted the physical holder.");
				}
				outcomes.add(result.status() + "/" + result.reason() + "/" + after.state() + "/" + after.position().committedAnchorId());
				PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Career interval retained a native actor: " + outcomes);
				if (after.progress().experience() > experience)
				{
					final var history = result.snapshot().state();
					final var goal = runtime.goals().load(profileId).orElseThrow().goal();
					final var spec = PhantomBackgroundGoalSpec.parse(goal);
					final var identity = new HistoricalIdentity(history.requestId(), history.generation(), history.intervalOrdinal() - 1,
						history.cursorEpochMinute() - 1, history.cursorEpochMinute(), history.planIdentity());
					final var key = new PhantomBackgroundOperationKey(profileId, objectId, goal.goalId(), goal.revision(), 0, 0, ActionKind.HISTORICAL_FARM,
						spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, history.authorityHashes(), null, identity);
					PhantomAssertions.assertEquals(key.digest(), after.receipt().operationKey(), "EXP increase lacked the exact virtual FARM receipt.");
					PhantomAssertions.assertTrue(after.progress().level() >= 4, "First earned virtual EXP did not cross the stock threshold.");
					experience = after.progress().experience();
					awarded++;
					if (awarded == 1)
					{
						final var proof = transaction.nativeContext(profileId, objectId);
						PhantomAssertions.assertTrue(proof.context() != null && proof.context().requiresCanonicalRefresh(), "Virtual level-up left old scalar facts eligible.");
						runtime.close();
						runtime = openRuntime(profileId, transaction);
						if (saturated) { installTestRestObserver(runtime, allowedOffscreen::get); }
						PhantomAssertions.assertEquals(after, transaction.load(profileId).state(), "Runtime restart changed the durable reward.");
						if (saturated)
						{
							occupyingProfile = createManaged(context.seed() + 2).profile().profileId();
							final var held = runtime.materialization().materialize(occupyingProfile);
							PhantomAssertions.assertEquals(ResultStatus.SUCCESS, held.status(), "Could not saturate the only physical slot.");
							occupyingEpoch = held.snapshot().materializedAtNanos();
							PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Fixture physical cap not saturated.");
							try (var connection = DatabaseFactory.getConnection();
								var statement = connection.prepareStatement("SELECT c.lastAccess,i.object_id FROM characters c LEFT JOIN items i ON i.owner_id=c.charId WHERE c.charId=? AND c.online=0"))
							{
								statement.setInt(1, objectId);
								try (var rows = statement.executeQuery())
								{
									PhantomAssertions.assertTrue(rows.next(), "Canonical actor was not offline after level-up.");
									lastAccessBefore = rows.getLong(1);
									do { if (rows.getInt(2) > 0) { inventoryIds.add(rows.getInt(2)); } } while (rows.next());
								}
							}
							final var clock = new java.util.concurrent.atomic.AtomicLong();
							final var retention = new org.l2jmobius.gameserver.phantoms.activity.PhantomMaterializationRetentionPolicy(
								_ -> new org.l2jmobius.gameserver.phantoms.activity.PhantomMaterializationRetentionPolicy.Facts(false, false, false, false, false), clock::get, 1000);
							final var observers = new org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission(retention, clock::get);
							clock.set(java.util.concurrent.TimeUnit.SECONDS.toNanos(2));
							runtime.historical().bindNativeStatsAdmission((id, position) ->
							{
								final var point = new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(position.x(), position.y(), position.z(), position.instanceId());
								return id == profileId && position.equals(after.position()) && observers.evaluate(id, point, point, position.instanceId(),
									() -> allowedOffscreen.get() ? List.of() : List.of(point), () -> null).code() == org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission.Code.ALLOW;
							});
							runtime.historical().bindAcceptedIntent((id, _) -> id == profileId && acceptedIntent.get());
							privateExpected.set(true);
							final var claimBefore = runtime.historical().status(profileId).orElseThrow();
							arrivalDuringStore.set(true);
							assertPrivateStoreDeferred(runtime, transaction, profileId, claimBefore, after, proof.context());
							PhantomAssertions.assertFalse(allowedOffscreen.get(), "The observer fence was not exercised inside STORE.");
							allowedOffscreen.set(true);
							intentDuringStore.set(true);
							assertPrivateStoreDeferred(runtime, transaction, profileId, claimBefore, after, proof.context());
							PhantomAssertions.assertTrue(acceptedIntent.get(), "The accepted-intent fence was not exercised inside STORE.");
							acceptedIntent.set(false);
							failBeforeCommit.set(true);
							assertPrivateStoreDeferred(runtime, transaction, profileId, claimBefore, after, proof.context());
							rolledBackCommitReply.set(true);
							assertPrivateStoreDeferred(runtime, transaction, profileId, claimBefore, after, proof.context());
							PhantomAssertions.assertTrue(acceptedIntent.get(), "Unknown rollback and changed native intent were not exercised.");
							acceptedIntent.set(false);
							replayLostReply.set(true);
						}
					}
					else
					{
						final var duplicate = runtime.background().advanceHistorical(profileId, goal, cursor, history);
						PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, duplicate.status(), "Virtual award replay was not fenced: " + duplicate.reason());
						PhantomAssertions.assertEquals(after, transaction.load(profileId).state(), "Virtual replay awarded twice.");
						break;
					}
				}
			}
			PhantomAssertions.assertEquals(2, awarded, "Career did not yield two offline awards: " + outcomes);
			PhantomAssertions.assertTrue(commitsWithoutPlayer.get() >= 2, "Virtual writer was never observed with the Player absent.");
			final var completed = transaction.load(profileId).state();
			if (saturated)
			{
				PhantomAssertions.assertEquals(5, privateCommits.get(), "Expected observer and intent fences, both rollback paths and the committed attempt.");
				PhantomAssertions.assertEquals(1, committedStores.get(), "Private STORE must write exactly once despite a lost reply.");
				PhantomAssertions.assertFalse(replayLostReply.get(), "Lost private commit reply was not exercised.");
				PhantomAssertions.assertFalse(transaction.nativeContext(profileId, objectId).context().requiresCanonicalRefresh(), "Private capture left unusable scalar facts.");
				PhantomAssertions.assertEquals(null, PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(objectId), "Private identity leaked after STORE.");
			}
			PhantomAssertions.assertTrue(completed.progress().skillPoints() > baseline.progress().skillPoints(), "No durable SP from the virtual farm.");
			PhantomAssertions.assertTrue(completed.inventory().itemCount(57) > baseline.inventory().itemCount(57), "No durable Adena from the virtual farm.");
			try (var connection = DatabaseFactory.getConnection();
				var statement = connection.prepareStatement("SELECT level,exp,sp,online,lastAccess FROM characters WHERE charId=?"))
			{
				statement.setInt(1, objectId);
				try (var rows = statement.executeQuery())
				{
					PhantomAssertions.assertTrue(rows.next(), "Career character disappeared.");
					PhantomAssertions.assertEquals(completed.progress().level(), rows.getInt(1), "Canonical character level diverged.");
					PhantomAssertions.assertEquals(completed.progress().experience(), rows.getLong(2), "Canonical character EXP diverged.");
					PhantomAssertions.assertEquals(completed.progress().skillPoints(), rows.getLong(3), "Canonical character SP diverged.");
					PhantomAssertions.assertEquals(0, rows.getInt(4), "Virtual award left the character online.");
					if (saturated) { PhantomAssertions.assertEquals(lastAccessBefore, rows.getLong(5), "Private STORE changed lastAccess."); }
				}
			}
			context.record("028.career", "outcomes=" + outcomes + "; exp=" + startingExp + "->" + experience
				+ "; SP=" + (completed.progress().skillPoints() - baseline.progress().skillPoints())
				+ "; Adena=" + (completed.inventory().itemCount(57) - baseline.inventory().itemCount(57)));
			if (saturated)
			{
				PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(occupyingProfile).status(), "Slot holder did not drain.");
				assertNativeStatsParity(context, runtime, profileId, objectId, completed, transaction.nativeContext(profileId, objectId).context());
			}
		}
		finally { runtime.close(); }
	}

	private static void assertPrivateStoreDeferred(RuntimeHarness runtime, PhantomBackgroundTransaction transaction, long profileId,
		Snapshot claim, PhantomBackgroundState state, org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext context)
	{
		final var result = runtime.historical().advance(profileId, 1, 1);
		PhantomAssertions.assertEquals(ResultStatusCode.RETRY, result.status(), "Uncommitted private STORE did not defer FARM: " + result.reason());
		PhantomAssertions.assertEquals(claim, runtime.historical().status(profileId).orElseThrow(), "Private STORE rollback changed the historical request.");
		PhantomAssertions.assertEquals(state, transaction.load(profileId).state(), "Private STORE rollback changed committed state.");
		PhantomAssertions.assertEquals(context, transaction.nativeContext(profileId, state.identity().characterObjectId()).context(), "Private STORE rollback changed PNC.");
		PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Private STORE rollback leaked its native owner.");
	}

	private void testPrivateStatCapacity033(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final var candidates = new ArrayList<ManagedSnapshot>();
		for (int index = 0; index < 4; index++) { candidates.add(createManaged(context.seed() + index)); }
		final var ready = new java.util.concurrent.CountDownLatch(2);
		final var release = new java.util.concurrent.CountDownLatch(1);
		final var caller = Thread.currentThread();
		final var registry = PhantomIdentityLeaseRegistry.getInstance();
		final var metrics = new PhantomMetrics();
		final var service = new PhantomMaterializationService(_profiles, registry, metrics, new PhantomDiagnosticTrace(false, 64, 16, metrics), 1, point ->
		{
			if (point != org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.FailurePoint.AFTER_IDENTITY_CLAIM || Thread.currentThread() == caller) { return; }
			ready.countDown();
			try
			{
				if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) { throw new IllegalStateException("Private admission fixture timed out"); }
			}
			catch (InterruptedException interrupted)
			{
				Thread.currentThread().interrupt();
				throw new IllegalStateException(interrupted);
			}
			throw new Player.NativeStatsUnsupported("isolated_capacity_probe");
		}, 5_000, 10_000);
		PhantomAssertions.assertTrue(service.start(), "Private capacity service not started.");
		try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2))
		{
			final var first = workers.submit(() -> service.refreshNativeStats(candidates.get(0).profile().profileId(), "033-capacity", _ -> ResultStatus.SUCCESS, () -> true, () -> {}));
			final var second = workers.submit(() -> service.refreshNativeStats(candidates.get(1).profile().profileId(), "033-capacity", _ -> ResultStatus.SUCCESS, () -> true, () -> {}));
			try
			{
				PhantomAssertions.assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS), "Two private permits were not admitted.");
				PhantomAssertions.assertEquals(ResultStatus.NATIVE_STATS_BUSY, service.refreshNativeStats(candidates.get(2).profile().profileId(), "033-capacity", _ -> ResultStatus.SUCCESS, () -> true, () -> {}), "Third private permit escaped cap 2.");
				PhantomAssertions.assertEquals(ResultStatus.ALREADY_ACTIVE, service.materialize(candidates.get(0).profile().profileId()).status(), "Normal admission duplicated a private character.");
				PhantomAssertions.assertEquals(0, service.occupiedPhysicalSlots(), "Private entries occupied a physical slot.");
				final var ordinary = service.materialize(candidates.get(3).profile().profileId());
				PhantomAssertions.assertEquals(ResultStatus.SUCCESS, ordinary.status(), "Private admission blocked a distinct normal Player.");
				PhantomAssertions.assertTrue(ordinary.snapshot().worldPresent(), "The admitted normal Player did not enter World.");
			}
			finally { release.countDown(); }
			PhantomAssertions.assertEquals(ResultStatus.NATIVE_STATS_UNSUPPORTED, first.get(), "First known pre-load refusal retained a permit.");
			PhantomAssertions.assertEquals(ResultStatus.NATIVE_STATS_UNSUPPORTED, second.get(), "Second known pre-load refusal retained a permit.");
			PhantomAssertions.assertTrue(service.find(candidates.get(0).profile().profileId()).isEmpty() && service.find(candidates.get(1).profile().profileId()).isEmpty(), "Aborted private entries were not released.");
			final var stale = service.refreshNativeStats(candidates.get(2).profile().profileId(), "033-capacity", _ ->
			{
				throw new AssertionError("Stale pre-load admission reached capture.");
			}, () -> false, () -> {});
			PhantomAssertions.assertEquals(ResultStatus.NATIVE_STATS_STALE, stale, "The once-busy profile could not take and release a private permit after a fresh veto.");
		}
		finally { PhantomAssertions.assertEquals(PhantomMaterializationService.ServiceState.STOPPED, service.shutdown().state(), "Capacity service did not drain."); }
	}

	private void assertNativeStatsParity(PhantomTestContext context, RuntimeHarness runtime, long profileId, int objectId,
		PhantomBackgroundState expected, org.l2jmobius.gameserver.phantoms.background.PhantomNativeContext pnc)
	{
		final var control = runtime.materialization().materialize(profileId);
		PhantomAssertions.assertEquals(ResultStatus.SUCCESS, control.status(), "Normal admission did not reopen after the final private interval.");
		try
		{
			final var goal = runtime.goals().load(profileId).orElseThrow().goal();
			try (var action = runtime.materialization().tryAcquireAction(profileId).orElseThrow())
			{
				PhantomAssertions.assertTrue(action != null && World.getInstance().getPlayer(objectId) == action.player(), "Stock visible control did not spawn.");
				final var actual = _production.authority().captureOwnedNative(profileId, action.player(), goal, expected);
				PhantomAssertions.assertEquals(expected.position(), actual.state().position(), "Stock control did not resume at the durable position.");
				PhantomAssertions.assertEquals(expected.combat(), actual.state().combat(), "Private and stock combat scalars differ.");
				PhantomAssertions.assertEquals(expected.loadout(), actual.state().loadout(), "Private and stock loadouts differ.");
				PhantomAssertions.assertEquals(expected.autoGetSkills(), actual.state().autoGetSkills(), "Private and stock auto-get ranks differ.");
				PhantomAssertions.assertEquals(pnc.afterPolicy(), actual.context().policy(), "Private and stock native policies differ.");
				PhantomAssertions.assertEquals(expected.vitals().maximumHp(), actual.state().vitals().maximumHp(), "Private and stock maximum HP differ.");
				PhantomAssertions.assertEquals(expected.vitals().maximumMp(), actual.state().vitals().maximumMp(), "Private and stock maximum MP differ.");
				PhantomAssertions.assertEquals(expected.vitals().maximumCp(), actual.state().vitals().maximumCp(), "Private and stock maximum CP differ.");
				context.record("033.stockParity", "native stats, learned ranks, policy and committed position matched");
			}
		}
		finally { PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "Normal parity control did not STORE and drain."); }
	}

	private void testVirtualRest035(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final var anchor = _production.topology().findAnchor("population.farming.human-mystic.20481").orElseThrow();
		final var managed = stockCaster046(context, anchor.id(), true);
		final long id = managed.profile().profileId();
		final int oid = managed.profile().characterObjectId();
		final var injection = new AtomicReference<>("");
		final var allowsRest = new java.util.concurrent.atomic.AtomicBoolean(true);
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CATCHUP_STATE_WRITE && injection.compareAndSet("rollback", ""))
			{ throw new IllegalStateException("035 rollback before the canonical commit."); }
			if (point == FaultPoint.AFTER_CATCHUP_STATE_WRITE && injection.compareAndSet("observer", "")) { allowsRest.set(false); }
			if (point == FaultPoint.AFTER_OPERATION_COMMIT && injection.compareAndSet("lost", ""))
			{ throw new IllegalStateException("035 lost response after the canonical commit."); }
		});
		try (var runtime = openRuntime(id, transaction, _production.authority(), isolatedTopology(anchor.id())))
		{
			installTestRestObserver(runtime, allowsRest::get);
			final var started = runtime.historical().begin(id, FROM_MINUTE, FROM_MINUTE + 12, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, started.status(), started.reason());
			runtime.historical().bindNativeStatsAdmission((profile, _) -> profile == id);
			final var depleted = transaction.load(id).state();
			PhantomAssertions.assertEquals(PhantomBackgroundState.ModelKind.MAGIC, depleted.combat().modelKind(), "A mana-depleted stock caster lost its learned action.");
			PhantomAssertions.assertTrue(depleted.loadout().skillMpPerEncounter() > depleted.vitals().currentMp(), "The caster was able to pay the initial MP cost.");
			org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundRestChecks.verify(depleted);
			final var beforeAccess = offlineLastAccess034(oid);
			final long occupant = createManaged(context.seed() + 2).profile().profileId();
			runtime.materialization().installSoftCleanupAdmission(_ -> false);
			final var held = runtime.materialization().materialize(occupant);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, held.status(), "Could not fill TEST physical capacity.");
			final long occupiedEpoch = runtime.materialization().find(occupant).orElseThrow().materializedAtNanos();
			final var exactCursor = runtime.historical().status(id).orElseThrow();
			final var initialGoal = runtime.goals().load(id).orElseThrow().goal();
			final var initialPnc = transaction.nativeContext(id, oid).context();
			final var nextCursor = exactCursor.state().advanceTo(FROM_MINUTE + 1);
			for (String fault : List.of("rollback", "observer"))
			{
				injection.set(fault);
				final var refused = runtime.background().advanceHistorical(id, initialGoal, exactCursor, nextCursor);
				PhantomAssertions.assertFalse(refused.successful(), "Fault did not stop REST: " + fault);
				PhantomAssertions.assertEquals("", injection.get(), "REST did not exercise the fault: " + fault);
				PhantomAssertions.assertEquals(depleted, transaction.load(id).state(), "Failed REST changed canonical state.");
				PhantomAssertions.assertEquals(exactCursor, runtime.historical().status(id).orElseThrow(), "Failed REST advanced the cursor.");
				PhantomAssertions.assertEquals(initialPnc, transaction.nativeContext(id, oid).context(), "Failed REST changed PNC.");
				allowsRest.set(true);
			}
			injection.set("lost");
			double firstHp = -1;
			double firstMp = -1;
			int farmWindows = 0;
			boolean resourceRefusalsChecked = false;
			for (int minute = 0; minute < 12; minute++)
			{
				final var before = transaction.load(id).state();
				var step = runtime.historical().advance(id, 1, 1);
				if ("farm.inventory_projection_refreshed".equals(step.reason()))
				{
					PhantomAssertions.assertEquals(FROM_MINUTE + minute, step.snapshot().state().cursorEpochMinute(), "Inventory projection spent recovery time.");
					step = runtime.historical().advance(id, 1, 1);
				}
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, step.status(), step.reason());
				final var after = transaction.load(id).state();
				PhantomAssertions.assertEquals(started.snapshot().state().requestId(), step.snapshot().state().requestId(), "Virtual recovery replaced the request.");
				PhantomAssertions.assertEquals(FROM_MINUTE + minute + 1, step.snapshot().state().cursorEpochMinute(), "Historical step did not pay exactly one minute.");
				PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Physical occupancy changed.");
				PhantomAssertions.assertEquals(occupiedEpoch, runtime.materialization().find(occupant).orElseThrow().materializedAtNanos(), "The physical owner was displaced.");
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(oid), "The virtual actor entered World.");
				PhantomAssertions.assertEquals(beforeAccess, offlineLastAccess034(oid), "Virtual work changed lastAccess.");
				if (minute == 0)
				{
					firstHp = after.vitals().currentHp();
					firstMp = after.vitals().currentMp();
					PhantomAssertions.assertEquals(depleted.progress(), after.progress(), "Rest changed progression.");
					PhantomAssertions.assertEquals(depleted.vitals().currentCp(), after.vitals().currentCp(), "Rest changed CP.");
					PhantomAssertions.assertEquals(depleted.position(), after.position(), "Rest changed coordinates.");
					PhantomAssertions.assertEquals(depleted.clock(), after.clock(), "Rest changed model clock or RNG.");
					PhantomAssertions.assertEquals(depleted.inventory(), after.inventory(), "Rest changed inventory.");
					PhantomAssertions.assertEquals(Math.floor(depleted.vitals().currentHp() + 60 * depleted.combat().hpRegenPerSecond()), firstHp, "HP differs from the standing stock rate.");
					PhantomAssertions.assertEquals(Math.floor(depleted.vitals().currentMp() + 60 * depleted.combat().mpRegenPerSecond()), firstMp, "MP differs from the standing stock rate.");
					PhantomAssertions.assertEquals("", injection.get(), "Lost commit response was not exercised.");
					final var replay = runtime.background().advanceHistorical(id, initialGoal, exactCursor, nextCursor);
					PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, replay.status(), "The exact typed REST receipt did not replay.");
					PhantomAssertions.assertEquals(after, transaction.load(id).state(), "Replay applied HP/MP a second time.");
					PhantomAssertions.assertEquals(1L, runtime.background().snapshot().virtualFarmOutcomes().get("HISTORICAL_REST.COMMITTED"), "Replay double-counted REST.");
				}
				if (after.progress().experience() > before.progress().experience())
				{
					farmWindows++;
					if (!resourceRefusalsChecked)
					{
						final var goal = runtime.goals().load(id).orElseThrow().goal();
						final var input = _production.authority().farmInput(before, PhantomBackgroundGoalSpec.parse(goal));
						org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundRestChecks.verifyResourceRefusals(before, input);
						resourceRefusalsChecked = true;
					}
				}
				context.record("035.minute." + minute, "vitals=" + after.vitals() + "; progress=" + after.progress()
					+ "; goal=" + runtime.goals().load(id).orElseThrow().goal().goalType() + "; receipt=" + after.receipt().operationKey());
			}
			final var after = transaction.load(id).state();
			PhantomAssertions.assertTrue(firstHp > depleted.vitals().currentHp() && firstMp > depleted.vitals().currentMp(),
				"Stock caster consumed a minute without HP/MP recovery: " + depleted.vitals() + " -> " + firstHp + "/" + firstMp);
			PhantomAssertions.assertTrue(farmWindows >= 2 && after.progress().skillPoints() > depleted.progress().skillPoints(),
				"Virtual rest did not produce repeated earned stock FARM windows.");
			PhantomAssertions.assertTrue(runtime.background().snapshot().virtualFarmOutcomes().getOrDefault("HISTORICAL_REST.SAME_REQUEST_FARM_MINUTES", 0L) >= 1,
				"Expected paid FARM after the first separately paid REST.");
			verifyChampionRows029(after);
		}
	}

	private static void installTestRestObserver(RuntimeHarness runtime, java.util.function.BooleanSupplier allow)
	{
		runtime.background().installOffscreenObserverAdmission((profile, from, to) ->
			new org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission.Verdict(
				allow.getAsBoolean() ? org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission.Code.ALLOW
					: org.l2jmobius.gameserver.phantoms.activity.PhantomOffscreenObserverAdmission.Code.DENY_SOURCE_HUMAN,
				profile, new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(from.x(), from.y(), from.z(), from.instanceId()),
				new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(to.x(), to.y(), to.z(), to.instanceId()), from.instanceId(), System.nanoTime(), 0));
	}

	private void testMixedFarm046(PhantomTestContext context, boolean physical) throws Exception
	{
		requireTest33332();
		final String anchorId = physical ? "generated.farm.ea72d768f3c8ec3d79c1a530.anchor" : "population.farming.human-mystic.20481";
		final var managed = physical ? createSpoilFixture(context, false, anchorId) : stockCaster046(context, anchorId, false);
		final long id = managed.profile().profileId();
		final int oid = managed.profile().characterObjectId();
		final var fault = new AtomicReference<>("");
		final var observerAllows = new java.util.concurrent.atomic.AtomicBoolean(true);
		final var transactions = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CATCHUP_STATE_WRITE && fault.compareAndSet("rollback", ""))
			{ throw new IllegalStateException("046 rollback before commit"); }
			if (point == FaultPoint.BEFORE_OPERATION_COMMIT && fault.compareAndSet("observer", "")) { observerAllows.set(false); }
			if (point == FaultPoint.AFTER_OPERATION_COMMIT && fault.compareAndSet("lost", ""))
			{ throw new IllegalStateException("046 lost reply after commit"); }
		});
		try (var runtime = openRuntime(id, transactions, _production.authority(), isolatedTopology(anchorId)))
		{
			installTestRestObserver(runtime, observerAllows::get);
			final var begun = runtime.historical().begin(id, FROM_MINUTE, FROM_MINUTE + 2, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), begun.reason());
			final var goal = runtime.goals().load(id).orElseThrow().goal();
			final var spec = PhantomBackgroundGoalSpec.parse(goal);
			final var captured = transactions.nativeContext(id, oid);
			final var stock = captured.state();
			final var pnc = captured.context();
			PhantomAssertions.assertTrue(PhantomBackgroundRestChecks.hasRest(pnc),
				"Stock native capture did not attest standing regeneration: " + stock.position());
			PhantomAssertions.assertEquals(physical, stock.combat().modelKind() != PhantomBackgroundState.ModelKind.MAGIC, "Unexpected stock combat mode.");
			final var input = _production.authority().farmInput(stock, spec, physical ? Map.of(42, 1, 254, 1)
				: Map.of(stock.loadout().selectedSkillId(), stock.loadout().selectedSkillLevel()));
			PhantomBackgroundState fixture = null;
			PhantomBackgroundModel.BatchResult legacy = null;
			PhantomBackgroundModel.BatchResult mixed = null;
			boolean terminalTail = false;
			final int startingHp = (int) Math.clamp(Math.floor(PhantomBackgroundModel.estimateEncounter(stock.combat(), input.target()).incomingDamage()) - 24,
				1, Math.max(1, (int) stock.vitals().maximumHp() - 48));
			final int maximumReserve = physical ? Math.min(48, (int) stock.vitals().maximumHp() - startingHp + 1)
				: Math.min(48, (int) Math.floor(stock.vitals().maximumMp() - Math.ceil(stock.loadout().skillMpPerEncounter())) + 1);
			int paidProjections = 0;
			for (int resource = 0; resource < maximumReserve && fixture == null; resource++)
			{
				for (long seed = 1; seed <= 24; seed++)
				{
					final var vitals = stock.vitals();
					final var trialVitals = new PhantomBackgroundState.Vitals(physical ? startingHp + resource : vitals.currentHp(),
						vitals.maximumHp(), physical ? vitals.currentMp() : Math.ceil(stock.loadout().skillMpPerEncounter()) + resource,
						vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp());
					if (physical && !PhantomBackgroundModel.viableEncounter(stock.combat(), trialVitals, stock.loadout().skillMpPerEncounter(), input.target()))
					{ continue; }
					final var trial = stock.after(stock.progress(), trialVitals, stock.position(), stock.inventory(), stock.autoGetSkills(),
						new Clock(seed, 0, 0), stock.receipt());
					final var old = PhantomBackgroundRestChecks.projectFarmWindow(trial, goal, input, pnc, false);
					final var recovered = PhantomBackgroundRestChecks.projectFarmWindow(trial, goal, input, pnc, true);
					if (recovered.farmWindow().recovery() != null) { paidProjections++; }
					if (old.normalVictories() == 0 || old.farmWindow().unusedMillis() == 0 || recovered.dead()
						|| recovered.farmWindow().recovery() == null) { continue; }
					final var recovery = recovered.farmWindow().recovery();
					if (physical ? recovery.after().currentHp() <= recovery.before().currentHp()
						: old.reason() != PhantomBackgroundModel.ResultReason.RESOURCE_RESERVE) { continue; }
					final boolean moreWins = recovery.normalWinsAfter() > 0 && recovered.settlement().experience() > old.settlement().experience();
					if (physical && !moreWins && recovery.normalWinsAfter() == 0 && stock.progress().level() == recovered.progress().level())
					{
						final var oldNext = afterProjection046(trial, old);
						final var recoveredNext = afterProjection046(trial, recovered);
						if ((oldNext.vitals().currentHp() == 0 || PhantomBackgroundRestChecks.needsNativeRecovery(oldNext, input, pnc))
							&& !PhantomBackgroundRestChecks.needsNativeRecovery(recoveredNext, input, pnc))
						{
							final var following = PhantomBackgroundRestChecks.projectFarmWindow(recoveredNext, goal, input, pnc, true);
							terminalTail = following.normalVictories() > 0 && !following.dead()
								&& following.progress().experience() > old.progress().experience()
								&& following.progress().skillPoints() > old.progress().skillPoints();
						}
					}
					if (moreWins || terminalTail)
					{
						fixture = trial;
						legacy = old;
						mixed = recovered;
						break;
					}
				}
			}
			PhantomAssertions.assertTrue(fixture != null, "No positive 60s stock fixture within bounded starting reserves: " + stock.vitals()
				+ "; " + spec + "; projected phases=" + paidProjections + "; combat=" + stock.combat() + "; starting HP=" + startingHp);
			context.record("046.stock", "npc=" + spec.npcId() + "; class=" + stock.identity().activeClassId() + "; skill=" + stock.loadout().selectedSkillId()
				+ "; mpCost=" + stock.loadout().skillMpPerEncounter() + "; initial=" + fixture.vitals() + "; seed=" + fixture.clock().rngState()
				+ "; baseline=" + legacy + "; candidate=" + mixed);
			seedAttestedVitals046(id, oid, fixture, pnc);
			final long occupant = createManaged(context.seed() + 2).profile().profileId();
			runtime.materialization().installSoftCleanupAdmission(_ -> false);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(occupant).status(), "Could not fill TEST cap1.");
			final long occupiedEpoch = runtime.materialization().find(occupant).orElseThrow().materializedAtNanos();
			final long lastAccess = offlineLastAccess034(oid);
			final var cursor = runtime.historical().status(id).orElseThrow();
			final var next = cursor.state().advanceTo(cursor.state().cursorEpochMinute() + 1);
			var before = transactions.nativeContext(id, oid);
			for (String failure : List.of("rollback", "observer"))
			{
				fault.set(failure);
				var result = runtime.background().advanceHistorical(id, goal, cursor, next);
				if ("farm.inventory_projection_refreshed".equals(result.reason()))
				{
					before = transactions.nativeContext(id, oid);
					mixed = PhantomBackgroundRestChecks.projectFarmWindow(before.state(), goal, input, before.context(), true);
					result = runtime.background().advanceHistorical(id, goal, cursor, next);
				}
				PhantomAssertions.assertFalse(result.successful(), "Fault settled mixed FARM: " + failure);
				PhantomAssertions.assertEquals("", fault.get(), "Fault was not exercised: " + failure + "; " + result.reason());
				PhantomAssertions.assertEquals(before.state(), transactions.load(id).state(), "Failed mixed FARM changed state.");
				PhantomAssertions.assertEquals(before.context(), transactions.nativeContext(id, oid).context(), "Failed mixed FARM changed PNC.");
				PhantomAssertions.assertEquals(cursor, runtime.historical().status(id).orElseThrow(), "Failed mixed FARM advanced cursor.");
				PhantomAssertions.assertTrue(_profiles.findComponent(id, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT).isEmpty(), "Failed mixed FARM stored a receipt.");
				PhantomAssertions.assertFalse(runtime.background().snapshot().virtualFarmOutcomes().containsKey("HISTORICAL_FARM.REST_IN_WINDOW.MS"), "Rollback counted recovery.");
				observerAllows.set(true);
			}

			fault.set("lost");
			final var settled = runtime.background().advanceHistorical(id, goal, cursor, next);
			PhantomAssertions.assertEquals("", fault.get(), "Mixed FARM did not exercise lost reply: " + settled.reason());
			PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, settled.status(), settled.reason());
			final var after = transactions.nativeContext(id, oid);
			PhantomAssertions.assertEquals(mixed.progress(), after.state().progress(), "Wrong paid EXP/SP.");
			PhantomAssertions.assertEquals(mixed.nextClock(), after.state().clock(), "Wrong post-recovery RNG.");
			assertCanonicalVitals(mixed.vitals(), after.state().vitals());
			PhantomAssertions.assertTrue(PhantomBackgroundRestChecks.hasRest(after.context()), "Committed FARM lost native facts.");
			PhantomAssertions.assertEquals(next, runtime.historical().status(id).orElseThrow().state(), "Mixed FARM did not pay one minute.");
			verifyChampionRows029(after.state());
			final var receipt = _profiles.findComponent(id, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT).orElseThrow();
			PhantomAssertions.assertEquals(1, receipt.componentSchemaVersion(), "Mixed FARM changed the settlement receipt schema.");
			final var counts = runtime.background().snapshot().virtualFarmOutcomes();
			PhantomAssertions.assertEquals(mixed.farmWindow().recovery().millis(), counts.get("HISTORICAL_FARM.REST_IN_WINDOW.MS"), "Wrong committed paid recovery time.");
			PhantomAssertions.assertEquals(1L, counts.get("HISTORICAL_FARM.REST_IN_WINDOW.WINDOWS"), "Committed mixed window not counted exactly once.");
			PhantomAssertions.assertEquals(1L, counts.get("HISTORICAL_FARM.COMMIT_RECOVERED"), "Lost response was not counted exactly once.");
			final var replay = runtime.background().advanceHistorical(id, goal, cursor, next);
			PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, replay.status(), replay.reason());
			PhantomAssertions.assertEquals(after.state(), transactions.load(id).state(), "Mixed replay changed state.");
			PhantomAssertions.assertEquals(receipt, _profiles.findComponent(id, PhantomBackgroundTransaction.FARM_SETTLEMENT_COMPONENT).orElseThrow(), "Mixed replay changed receipt.");
			PhantomAssertions.assertEquals(counts, runtime.background().snapshot().virtualFarmOutcomes(), "Mixed replay changed counters.");
			if (terminalTail)
			{
				final var followingCursor = runtime.historical().status(id).orElseThrow();
				final var following = runtime.background().advanceHistorical(id, goal, followingCursor,
					followingCursor.state().advanceTo(followingCursor.state().cursorEpochMinute() + 1));
				PhantomAssertions.assertTrue(following.successful() && following.encounters() > 0, "The paid tail did not save the following FARM: " + following.reason());
				final var afterTwo = transactions.load(id).state();
				PhantomAssertions.assertTrue(afterTwo.progress().experience() > legacy.progress().experience()
					&& afterTwo.progress().skillPoints() > legacy.progress().skillPoints() && afterTwo.vitals().currentHp() > 0,
					"Paid tail did not improve the same two-minute clock.");
				context.record("046.hp.tail.following", "cursor=" + runtime.historical().status(id).orElseThrow().state().cursorEpochMinute()
					+ "; progress=" + afterTwo.progress() + "; vitals=" + afterTwo.vitals());
			}
			PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Mixed FARM changed the physical cap.");
			PhantomAssertions.assertEquals(occupiedEpoch, runtime.materialization().find(occupant).orElseThrow().materializedAtNanos(), "Mixed FARM displaced the holder.");
			PhantomAssertions.assertEquals(null, World.getInstance().findObject(oid), "Mixed FARM created a World owner.");
			PhantomAssertions.assertEquals(lastAccess, offlineLastAccess034(oid), "Mixed FARM changed lastAccess.");
		}
	}

	private static PhantomBackgroundState afterProjection046(PhantomBackgroundState state, PhantomBackgroundModel.BatchResult batch)
	{
		final var vitals = batch.vitals();
		return state.after(batch.progress(), new PhantomBackgroundState.Vitals((int) vitals.currentHp(), vitals.maximumHp(),
			(int) vitals.currentMp(), vitals.maximumMp(), (int) vitals.currentCp(), vitals.maximumCp()),
			state.position(), state.inventory(), state.autoGetSkills(), batch.nextClock(), state.receipt());
	}

	private ManagedSnapshot stockCaster046(PhantomTestContext context, String anchorId, boolean depleted) throws Exception
	{
		final var managed = createManaged(context.seed());
		final int oid = managed.profile().characterObjectId();
		final var mage = org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.MAGE;
		final var anchor = _production.topology().findAnchor(anchorId).orElseThrow();
		moveCanonicalFixture(oid, L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0).orElseThrow());
		try (var connection = DatabaseFactory.getConnection(); var character = connection.prepareStatement(
			"UPDATE characters SET classid=?,base_class=?,race=?,level=3,exp=?,curHp=IF(?,1,maxHp),curMp=IF(?,0,maxMp) WHERE charId=? AND online=0");
			var skill = connection.prepareStatement("INSERT INTO character_skills (charId,skill_id,skill_level,class_index) VALUES (?,1177,1,0) ON DUPLICATE KEY UPDATE skill_level=VALUES(skill_level)"))
		{
			character.setInt(1, mage.getId());
			character.setInt(2, mage.getId());
			character.setInt(3, mage.getRace().ordinal());
			character.setLong(4, ExperienceData.getInstance().getExpForLevel(3));
			character.setBoolean(5, depleted);
			character.setBoolean(6, depleted);
			character.setInt(7, oid);
			PhantomAssertions.assertEquals(1, character.executeUpdate(), "Stock caster not offline.");
			skill.setInt(1, oid);
			skill.executeUpdate();
		}
		return managed;
	}

	private void seedAttestedVitals046(long profileId, int oid, PhantomBackgroundState state, PhantomNativeContext nativeContext) throws Exception
	{
		try (var connection = DatabaseFactory.getConnection(); var update = connection.prepareStatement(
			"UPDATE characters SET curHp=?,curMp=? WHERE charId=? AND online=0"))
		{
			update.setDouble(1, state.vitals().currentHp());
			update.setDouble(2, state.vitals().currentMp());
			update.setInt(3, oid);
			PhantomAssertions.assertEquals(1, update.executeUpdate(), "Could not seed stock vitals.");
		}
		final var stateRow = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
		final var scalar = _profiles.findComponent(profileId, PhantomNativeContext.COMPONENT_TYPE).orElseThrow();
		final var rest = _profiles.findComponent(profileId, "background.native-rest").orElseThrow();
		final byte[] bytes = new PhantomBackgroundStateCodec().encode(state);
		final var rebound = nativeContext.rebind(stateRow.rowVersion() + 1, bytes);
		_profiles.updateComponent(profileId, stateRow.componentType(), stateRow.rowVersion(), stateRow.componentSchemaVersion(), bytes);
		_profiles.updateComponent(profileId, scalar.componentType(), scalar.rowVersion(), scalar.componentSchemaVersion(), rebound.encode());
		_profiles.updateComponent(profileId, rest.componentType(), rest.rowVersion(), rest.componentSchemaVersion(),
			PhantomBackgroundRestChecks.encodeRestAttachment(rebound, scalar.rowVersion() + 1));
	}

	private void testRestReattestation046(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final String anchorId = "population.farming.human-mystic.20481";
		final var managed = stockCaster046(context, anchorId, false);
		final long id = managed.profile().profileId();
		final int oid = managed.profile().characterObjectId();
		final var blockCombatWrite = new java.util.concurrent.atomic.AtomicBoolean(true);
		final var privateCommit = new java.util.concurrent.atomic.AtomicInteger();
		final var transactions = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_NATIVE_STATS_COMMIT)
			{
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(oid), "Native REST proof acquired a published World owner.");
				privateCommit.incrementAndGet();
			}
			if (point == FaultPoint.BEFORE_OPERATION_COMMIT && blockCombatWrite.get())
			{ throw new IllegalStateException("046 preserve unspent cursor for reattestation inspection"); }
		});
		try (var runtime = openRuntime(id, transactions, _production.authority(), isolatedTopology(anchorId)))
		{
			installTestRestObserver(runtime, () -> true);
			runtime.historical().bindNativeStatsAdmission((profile, _) -> profile == id);
			final var begun = runtime.historical().begin(id, FROM_MINUTE, FROM_MINUTE + 3, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), begun.reason());
			PhantomAssertions.assertEquals(PhantomBackgroundGoalSpec.GOAL_TYPE, runtime.goals().load(id).orElseThrow().goal().goalType(),
				"Missing REST reattestation requires an already owned active FARM.");
			final var stock = transactions.nativeContext(id, oid);
			final var state = stock.state();
			final var vitals = state.vitals();
			final var depleted = new PhantomBackgroundState.Vitals(1, vitals.maximumHp(), 0, vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp());
			seedAttestedVitals046(id, oid, state.after(state.progress(), depleted, state.position(), state.inventory(), state.autoGetSkills(),
				state.clock(), state.receipt()), stock.context());
			deleteComponent(id, "background.native-rest");
			final var before = transactions.nativeContext(id, oid);
			PhantomAssertions.assertFalse(PhantomBackgroundRestChecks.hasRest(before.context()), "Missing REST fixture retained its facts.");
			final long holder = createManaged(context.seed() + 2).profile().profileId();
			runtime.materialization().installSoftCleanupAdmission(_ -> false);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(holder).status(), "REST reattestation cap1 fixture unavailable.");
			final long epoch = runtime.materialization().find(holder).orElseThrow().materializedAtNanos();
			final long lastAccess = offlineLastAccess034(oid);
			final var cursor = runtime.historical().status(id).orElseThrow();
			final var attempted = runtime.historical().advance(id, 1, 1);
			PhantomAssertions.assertEquals(1, privateCommit.get(), "Expected one private REST proof commit: " + attempted.reason()
				+ "; totals=" + runtime.background().snapshot().virtualFarmOutcomes());
			final var reattested = transactions.nativeContext(id, oid);
			PhantomAssertions.assertTrue(PhantomBackgroundRestChecks.hasRest(reattested.context()), "Private native capture did not reattach standing facts.");
			PhantomAssertions.assertEquals(before.state(), reattested.state(), "Reattestation changed the actor before paid REST.");
			PhantomAssertions.assertEquals(cursor, runtime.historical().status(id).orElseThrow(), "Reattestation changed request/goal/ordinal/cursor.");
			PhantomAssertions.assertEquals(lastAccess, offlineLastAccess034(oid), "Private capture changed lastAccess.");
			PhantomAssertions.assertEquals(epoch, runtime.materialization().find(holder).orElseThrow().materializedAtNanos(), "Private capture displaced the cap holder.");

			blockCombatWrite.set(false);
			final var paid = runtime.historical().advance(id, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, paid.status(), paid.reason());
			final var after = transactions.nativeContext(id, oid);
			PhantomAssertions.assertTrue(after.state().vitals().currentMp() > before.state().vitals().currentMp(), "Standing native MP recovery did not commit.");
			PhantomAssertions.assertEquals(before.state().progress(), after.state().progress(), "Separate REST granted combat rewards.");
			PhantomAssertions.assertEquals(cursor.state().requestId(), paid.snapshot().state().requestId(), "REST replaced the request.");
			PhantomAssertions.assertEquals(cursor.state().cursorEpochMinute() + 1, paid.snapshot().state().cursorEpochMinute(), "REST did not cost one minute.");
			PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "REST acquired a physical slot.");
			PhantomAssertions.assertEquals(lastAccess, offlineLastAccess034(oid), "Paid REST changed lastAccess.");
			PhantomAssertions.assertEquals(null, World.getInstance().findObject(oid), "Paid REST entered World.");
			context.record("046.reattest", "same state/request before paid REST; restored=" + after.state().vitals());
		}
	}

	private void testVirtualSpoil035(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final String anchor = "generated.farm.ea72d768f3c8ec3d79c1a530.anchor";
		final var managed = createSpoilFixture(context, false, anchor);
		final long id = managed.profile().profileId();
		final int oid = managed.profile().characterObjectId();
		try (var connection = DatabaseFactory.getConnection();
			var statement = connection.prepareStatement("UPDATE characters SET curHp=1 WHERE charId=? AND online=0"))
		{
			statement.setInt(1, oid);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "The stock spoiler was not offline.");
		}
		final var transaction = new PhantomBackgroundTransaction();
		try (var runtime = openRuntime(id, transaction, _production.authority(), isolatedTopology(anchor)))
		{
			installTestRestObserver(runtime, () -> true);
			runtime.historical().bindNativeStatsAdmission((profile, _) -> profile == id);
			final var started = runtime.historical().begin(id, FROM_MINUTE, FROM_MINUTE + 16, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, started.status(), started.reason());
			final var initial = transaction.load(id).state();
			final long holder = createManaged(context.seed() + 2).profile().profileId();
			runtime.materialization().installSoftCleanupAdmission(_ -> false);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(holder).status(), "Spoil fixture physical cap was not saturated.");
			for (int call = 0; call < 20; call++)
			{
				final var before = transaction.load(id).state();
				final var step = runtime.historical().advance(id, 1, 1);
				if ("farm.inventory_projection_refreshed".equals(step.reason())) { continue; }
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, step.status(), step.reason());
				PhantomAssertions.assertEquals(started.snapshot().state().requestId(), step.snapshot().state().requestId(), "Spoil changed the historical request.");
				PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Spoil recovery acquired another physical slot.");
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(oid), "Spoiler entered World.");
				final var after = transaction.load(id).state();
				if (call == 0) { PhantomAssertions.assertTrue(after.vitals().currentHp() > initial.vitals().currentHp() && initial.progress().equals(after.progress()), "The spoiler did not restore HP before earning rewards."); }
				if (after.progress().experience() <= before.progress().experience()) { continue; }
				final var goal = runtime.goals().load(id).orElseThrow().goal();
				final var spec = PhantomBackgroundGoalSpec.parse(goal);
				final var input = _production.authority().farmInput(before, spec, Map.of(42, 1, 254, 1));
				final var ordinary = _production.authority().farmInput(before, spec, Map.of()).target().drops().stream().map(PhantomBackgroundModel.Drop::itemId).collect(java.util.stream.Collectors.toSet());
				final var spoilOnly = input.target().drops().stream().filter(drop -> drop.origin() == PhantomBackgroundModel.DropOrigin.ORDINARY_SPOIL && !ordinary.contains(drop.itemId()))
					.filter(drop -> after.inventory().itemCount(drop.itemId()) > before.inventory().itemCount(drop.itemId())).findFirst();
				if (spoilOnly.isEmpty()) { continue; }
				verifyChampionRows029(after);
				context.record("035.spoil", "npc=" + spec.npcId() + "; item=" + spoilOnly.get().itemId() + "; XP=" + (after.progress().experience() - initial.progress().experience()));
				return;
			}
			throw new AssertionError("No earned stock spoil-only item in the bounded recovery window.");
		}
	}

	private void testOfflineRest028(PhantomTestContext context) throws Exception
	{
		requireTest33332();
		final var managed = createManaged(context.seed());
		final long profileId = managed.profile().profileId();
		final int objectId = managed.profile().characterObjectId();
		final var anchor = _production.topology().findAnchor("population.farming.human-mystic.20481").orElseThrow();
		moveCanonicalFixture(objectId, L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0).orElseThrow());
		try (var connection = DatabaseFactory.getConnection();
			var character = connection.prepareStatement("UPDATE characters SET level=3,exp=?,curHp=1,curMp=0 WHERE charId=? AND online=0"))
		{
			character.setLong(1, ExperienceData.getInstance().getExpForLevel(3));
			character.setInt(2, objectId);
			PhantomAssertions.assertEquals(1, character.executeUpdate(), "Rest fixture character was not offline.");
		}
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.AFTER_CANONICAL_WRITES)
			{
				PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "Virtual rest/award ran with a Player in World.");
			}
		});
		try (var runtime = openRuntime(profileId, transaction))
		{
			final long restAdmissionMinute = FROM_MINUTE + 1;
			final var started = runtime.historical().begin(profileId, FROM_MINUTE, restAdmissionMinute, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, started.status(), "Depleted baseline failed: " + started.reason());
			final var depleted = transaction.load(profileId).state();
			final var idle = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, idle.status(), "Depleted history failed: " + idle.reason());
			PhantomAssertions.assertEquals(Status.COMPLETE, idle.snapshot().state().status(), "Idle minute did not complete.");
			final var idleGoal = runtime.goals().load(profileId).orElseThrow().goal();
			final var afterIdle = transaction.load(profileId).state();
			PhantomAssertions.assertTrue(PhantomBackgroundGoalSpec.canonicalHistoricalIdle(profileId, idleGoal), "Depleted character retained an infeasible farm goal.");
			PhantomAssertions.assertEquals(depleted.vitals(), afterIdle.vitals(), "Offline idle created resources.");
			PhantomAssertions.assertEquals(depleted.progress(), afterIdle.progress(), "Offline idle created progression.");
			PhantomAssertions.assertEquals(depleted.inventory(), afterIdle.inventory(), "Offline idle changed inventory.");

			final var candidates = new PhantomCandidateRegistry();
			final var handlers = new PhantomStepHandlerRegistry();
			candidates.seal();
			handlers.seal();
			final var engine = new PhantomDecisionEngine(runtime.goals(), candidates, handlers, new PhantomMetrics(), 1);
			final var navigation = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService(new PhantomMetrics());
			final var travelQuery = PhantomNormalGatekeeperTravel.load(Path.of("data/phantoms/travel/high-five-normal-gk.xml"), _production.topology());
			final var travel = new org.l2jmobius.gameserver.phantoms.background.PhantomVisibleFarmTravel(runtime.materialization(), runtime.background(), travelQuery, navigation, runtime.historical()::permitsNormalOperation, noSignals());
			final var autoPlay = new PhantomVisibleAutoPlay(runtime.materialization(), () -> engine, runtime.historical()::permitsDecision);
			runtime.historical().bindVisibleRecovery(travel, autoPlay);
			engine.start();
			try
			{
				final var nativeAdmission = runtime.materialization().materialize(profileId);
				final var player = World.getInstance().getPlayer(objectId);
				PhantomAssertions.assertEquals(ResultStatus.SUCCESS, nativeAdmission.status(), "Idle did not admit the ordinary Player: " + runtime.lifecycleFailure());
				PhantomAssertions.assertTrue(player != null && !player.isSitting(), "Rest did not start from an active standing Player.");
				PhantomAssertions.assertEquals(PhantomDecisionEngine.AttachResult.ATTACHED, engine.attach(profileId), "Idle goal did not attach to Decision.");
				final double nativeHp = player.getCurrentHp();
				final double nativeMp = player.getCurrentMp();
				runtime.historical().prepareVisibleDecision(profileId, engine);
				PhantomAssertions.assertTrue(player.isSitting(), "Exact historical idle did not reach the stock sit action.");
				final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(2);
				while (needsIdleRest028(player) && System.nanoTime() < deadline)
				{
					Thread.sleep(50);
				}
				PhantomAssertions.assertFalse(needsIdleRest028(player), "Stock native rest did not meet the HP threshold within two minutes.");
				PhantomAssertions.assertTrue(player.getCurrentHp() > nativeHp && player.getCurrentMp() > nativeMp, "Native rest did not restore resources.");
				context.record("028.rest", "hp=" + nativeHp + "->" + player.getCurrentHp() + "; mp=" + nativeMp + "->" + player.getCurrentMp());
				try (var action = runtime.materialization().tryAcquireAction(profileId).orElseThrow())
				{
					action.player().standUp();
				}
				final long standDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
				while (player.isSitting() && System.nanoTime() < standDeadline) { Thread.sleep(25); }
				PhantomAssertions.assertFalse(player.isSitting(), "Stock stand did not release idle REST.");
				final var nativePlan = runtime.planner().planInitial(profileId, player, context.seed(), idle.snapshot().state().planOrdinal());
				context.record("028.restNativePlanning", nativePlan.reasonKey() + "; ready=" + nativePlan.ready());
				runtime.historical().prepareVisibleDecision(profileId, engine);
			}
			finally
			{
				engine.beginStop();
				autoPlay.stop(profileId);
				engine.finishStop();
			}
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "Native rest did not close its owned STORE: " + runtime.lifecycleFailure());
			final var rested = transaction.load(profileId).state();
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.READY, rested.state(), "Rest STORE did not restore offline eligibility.");
			PhantomAssertions.assertTrue(rested.vitals().currentHp() > afterIdle.vitals().currentHp() && rested.vitals().currentMp() > afterIdle.vitals().currentMp(), "Rest STORE did not persist observed resources.");
			PhantomAssertions.assertEquals(afterIdle.progress(), rested.progress(), "Native rest changed progression.");
			final var closed = runtime.historical().status(profileId).orElseThrow().state();
			PhantomAssertions.assertEquals(idle.snapshot().state().requestId(), closed.requestId(), "Native rest replaced the closed historical request.");
			PhantomAssertions.assertEquals(idle.snapshot().state().cursorEpochMinute(), closed.cursorEpochMinute(), "Native rest changed the virtual cursor.");
			PhantomAssertions.assertEquals(idle.snapshot().state().intervalOrdinal(), closed.intervalOrdinal(), "Native rest changed the virtual interval ordinal.");
			final var postRestGoal = runtime.goals().load(profileId).orElseThrow().goal();
			final var offlinePlan = runtime.planner().replaceFromState(profileId, rested, postRestGoal, context.seed(), closed.planOrdinal() + 1);
			context.record("028.restOfflinePlanning", offlinePlan.reasonKey() + "; ready=" + offlinePlan.ready() + "; capturedSkill=" + rested.loadout().selectedSkillId());
			final var nativeInventory = canonicalInventory028(objectId);
			// Allow one complete hourly idle recheck and bounded travel to the next lawful farm.
			final long targetMinute = restAdmissionMinute + 68;
			final var resumed = runtime.historical().begin(profileId, restAdmissionMinute, targetMinute, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, resumed.status(), "Rested character did not renew history: " + resumed.reason());
			long cursor = restAdmissionMinute;
			while (cursor < targetMinute)
			{
				final var result = runtime.historical().advance(profileId, 1, Math.toIntExact(targetMinute - cursor));
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, result.status(), "Rested historical step failed: " + result.reason());
				final var history = result.snapshot().state();
				PhantomAssertions.assertTrue(history.cursorEpochMinute() > cursor, "Rested history did not advance its cursor.");
				cursor = history.cursorEpochMinute();
				final var after = transaction.load(profileId).state();
				if (after.progress().experience() <= rested.progress().experience()) { continue; }
				final var goal = runtime.goals().load(profileId).orElseThrow().goal();
				final var spec = PhantomBackgroundGoalSpec.parse(goal);
				final var identity = new HistoricalIdentity(history.requestId(), history.generation(), history.intervalOrdinal() - 1,
					history.cursorEpochMinute() - 1, history.cursorEpochMinute(), history.planIdentity());
				final var key = new PhantomBackgroundOperationKey(profileId, objectId, goal.goalId(), goal.revision(), 0, 0, ActionKind.HISTORICAL_FARM,
					spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, history.authorityHashes(), null, identity);
				PhantomAssertions.assertEquals(key.digest(), after.receipt().operationKey(), "Post-rest EXP lacked the exact virtual FARM receipt.");
				final var input = _production.authority().tryFarmInput(after, spec, Map.of());
				PhantomAssertions.assertTrue(input.successful(), "Post-rest farm lost its stock drop authority: " + input.reason());
				final var canonical = canonicalInventory028(objectId);
				final var ordinaryLoot = new java.util.TreeMap<Integer, Long>();
				for (var drop : input.input().target().drops())
				{
					final int itemId = drop.itemId();
					if (itemId == 57 || drop.origin() != PhantomBackgroundModel.DropOrigin.ORDINARY
						|| drop.disposition() != PhantomBackgroundModel.DropDisposition.ACQUIRE) { continue; }
					final long count = canonical.getOrDefault(itemId, 0L);
					PhantomAssertions.assertEquals(count, after.inventory().itemCount(itemId), "Virtual loot differs from canonical inventory for " + itemId + ".");
					final long delta = count - nativeInventory.getOrDefault(itemId, 0L);
					if (delta > 0) { ordinaryLoot.put(itemId, delta); }
				}
				PhantomAssertions.assertFalse(ordinaryLoot.isEmpty(), "Post-rest virtual farm had no durable ordinary non-Adena loot.");
				context.record("028.restAward", "npc=" + spec.npcId() + "; exp=" + rested.progress().experience() + "->" + after.progress().experience());
				context.record("028.ordinaryLoot", ordinaryLoot);
				return;
			}
			throw new AssertionError("No virtual award followed the bounded native rest and STORE.");
		}
	}

	private static Map<Integer, Long> canonicalInventory028(int objectId) throws Exception
	{
		final var counts = new java.util.TreeMap<Integer, Long>();
		try (var connection = DatabaseFactory.getConnection();
			var items = connection.prepareStatement("SELECT item_id,SUM(count) FROM items WHERE owner_id=? AND loc='INVENTORY' GROUP BY item_id"))
		{
			items.setInt(1, objectId);
			try (var rows = items.executeQuery())
			{
				while (rows.next()) { counts.put(rows.getInt(1), rows.getLong(2)); }
			}
		}
		return counts;
	}

	private static boolean needsIdleRest028(Player player)
	{
		return org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy.pveIdleRestRequired(true, true, false, player.getCurrentHp(), player.getMaxHp());
	}

	private ManagedSnapshot createSpoilFixture(PhantomTestContext context, boolean nearLevelUp) throws Exception
	{
		return createSpoilFixture(context, nearLevelUp, "population.farming.dwarf.20533");
	}

	private ManagedSnapshot createSpoilFixture(PhantomTestContext context, boolean nearLevelUp, String anchorId) throws Exception
	{
		final var managed = createManaged(context.seed() + 29);
		final int objectId = managed.profile().characterObjectId();
		final var dwarf = org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.DWARVEN_FIGHTER;
		final var anchor = _production.topology().findAnchor(anchorId).orElseThrow();
		moveCanonicalFixture(objectId, L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(anchor, 0).orElseThrow());
		try (var connection = DatabaseFactory.getConnection();
			var character = connection.prepareStatement("UPDATE characters SET classid=?,base_class=?,race=?,level=10,exp=? WHERE charId=? AND online=0");
			var skills = connection.prepareStatement("INSERT INTO character_skills (charId,skill_id,skill_level,class_index) VALUES (?,?,?,0) ON DUPLICATE KEY UPDATE skill_level=VALUES(skill_level)"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Spoil fixture database.");
			character.setInt(1, dwarf.getId()); character.setInt(2, dwarf.getId()); character.setInt(3, dwarf.getRace().ordinal());
			character.setLong(4, nearLevelUp ? ExperienceData.getInstance().getExpForLevel(11) - 1 : ExperienceData.getInstance().getExpForLevel(10));
			character.setInt(5, objectId);
			PhantomAssertions.assertEquals(1, character.executeUpdate(), "Spoil fixture character was not offline.");
			for (int skillId : List.of(254, 42))
			{
				skills.setInt(1, objectId); skills.setInt(2, skillId); skills.setInt(3, 1); skills.addBatch();
			}
			skills.executeBatch();
		}
		return managed;
	}

	private void testAuthorityRecovery034(PhantomTestContext context, String mode) throws Exception
	{
		requireTest33332();
		final String anchorId = "generated.farm.ea72d768f3c8ec3d79c1a530.anchor";
		final var managed = createSpoilFixture(context, false, anchorId);
		final long id = managed.profile().profileId();
		final int oid = managed.profile().characterObjectId();
		if ("UNKNOWN".equals(mode))
		{
			final var template = org.l2jmobius.gameserver.data.xml.PlayerTemplateData.getInstance().getTemplate(
				org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass.DWARVEN_FIGHTER);
			try (var connection = DatabaseFactory.getConnection(); var vitals = connection.prepareStatement(
				"UPDATE characters SET curHp=?,maxHp=?,curMp=?,maxMp=? WHERE charId=? AND online=0"))
			{
				vitals.setInt(1, (int) template.getBaseHpMax(10)); vitals.setInt(2, (int) template.getBaseHpMax(10));
				vitals.setInt(3, (int) template.getBaseMpMax(10)); vitals.setInt(4, (int) template.getBaseMpMax(10)); vitals.setInt(5, oid);
				PhantomAssertions.assertEquals(1, vitals.executeUpdate(), "Could not set the stock Dwarf's initial vitals.");
			}
		}
		final var beforeFarm = new java.util.concurrent.atomic.AtomicBoolean();
		final var lostReply = new java.util.concurrent.atomic.AtomicBoolean();
		final var rolledBackReply = new java.util.concurrent.atomic.AtomicBoolean();
		final var offscreen = new java.util.concurrent.atomic.AtomicBoolean(true);
		final var humanArrived = new java.util.concurrent.atomic.AtomicBoolean();
		final var privateStores = new java.util.concurrent.atomic.AtomicInteger();
		final var exposedPrivate = new java.util.concurrent.atomic.AtomicBoolean();
		final var supersedePnc = new java.util.concurrent.atomic.AtomicBoolean();
		final var committedPnc = new AtomicReference<org.l2jmobius.gameserver.phantoms.profile.PhantomProfileComponent>();
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (point == FaultPoint.BEFORE_CAPTURE_COMMIT && humanArrived.getAndSet(false)) { offscreen.set(false); }
			if (point == FaultPoint.DURING_NATIVE_STATS_COMMIT && rolledBackReply.getAndSet(false))
			{
				throw new IllegalStateException("034 ambiguous rollback");
			}
			if (point == FaultPoint.AFTER_NATIVE_STATS_COMMIT)
			{
				privateStores.incrementAndGet();
				if (World.getInstance().findObject(oid) != null || org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(oid))
				{
					exposedPrivate.set(true);
				}
				if (supersedePnc.getAndSet(false))
				{
					final var row = _profiles.findComponent(id, PhantomNativeContext.COMPONENT_TYPE).orElseThrow();
					_profiles.updateComponent(id, row.componentType(), row.rowVersion(), row.componentSchemaVersion(), row.payload());
					committedPnc.set(row);
					throw new IllegalStateException("034 newer PNC revision after lost reply");
				}
				if (lostReply.getAndSet(false)) { throw new IllegalStateException("034 ambiguous committed reply"); }
			}
			if (point == FaultPoint.AFTER_CANONICAL_WRITES && beforeFarm.getAndSet(false))
			{
				throw new IllegalStateException("034 separate refresh from FARM");
			}
		});
		Monster npc = null;
		try (var runtime = openRuntime(id, transaction, _production.authority(), isolatedTopology(anchorId)))
		{
			final var begun = runtime.historical().begin(id, FROM_MINUTE, FROM_MINUTE + ("UNKNOWN".equals(mode) ? 1 : 16), context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "034 baseline: " + begun.reason());
			final var baseline = transaction.load(id).state();
			final var goal = runtime.goals().load(id).orElseThrow().goal();
			final var target = "HASH".equals(mode) ? runtime.planner().replaceFromState(id, baseline, goal, context.seed(), begun.snapshot().state().planOrdinal() + 1).goal() : goal;
			final var spec = PhantomBackgroundGoalSpec.parse(target);
			final Map<Integer, Integer> learned = Map.of(42, 1, 254, 1);
			final var input = _production.authority().farmInput(baseline, spec, learned);
			final var withoutSpoil = _production.authority().farmInput(baseline, spec, Map.of());
			final var ordinaryItems = withoutSpoil.target().drops().stream().map(PhantomBackgroundModel.Drop::itemId).collect(java.util.stream.Collectors.toSet());
			final var spoilItems = input.target().drops().stream().filter(drop -> drop.origin() == PhantomBackgroundModel.DropOrigin.ORDINARY_SPOIL && !ordinaryItems.contains(drop.itemId()))
				.map(PhantomBackgroundModel.Drop::itemId).toList();
			final var policy = transaction.nativeContext(id, oid).context().afterPolicy();
			final var model = new PhantomBackgroundModel();
			long seed = 0;
			PhantomBackgroundModel.FarmSettlement forecast = null;
			for (; seed < 64; seed++)
			{
				final var trial = copyWithPositionAndClock(baseline, baseline.position(), new Clock(seed, 0, 0));
				final var request = new BatchRequest(trial, input.target(), input.rewardPolicy(), input.deathPolicy(), input.experienceTable(),
					input.levelForExperience(), false, input.mechanics());
				final var projected = model.evaluate(request, policy, input.champions(), target.goalId(), target.revision(), true);
				final var paid = trial.after(projected.progress(), projected.vitals(), trial.position(), trial.inventory(), trial.autoGetSkills(), projected.nextClock(), trial.receipt());
				if (!projected.dead() && projected.champion() == null && projected.normalVictories() > 0 && projected.settlement().creditedLoot().getOrDefault(57, 0L) > 0
					&& spoilItems.stream().anyMatch(item -> projected.settlement().creditedLoot().getOrDefault(item, 0L) > 0)
					&& (!"UNKNOWN".equals(mode) || runtime.planner().remainsSuitable(paid, target)))
				{
					forecast = projected.settlement();
					break;
				}
			}
			PhantomAssertions.assertTrue(forecast != null, "No stock FARM with exclusive spoil for " + spec);
			final var state = seedChampionFixture029(id, baseline, seed);
			npc = new Monster(NpcData.getInstance().getTemplate(spec.npcId()));
			final var spawn = new Spawn(npc.getTemplate());
			final var location = state.position();
			spawn.setXYZ(location.x(), location.y(), location.z());
			npc.setSpawn(spawn);
			npc.disableCoreAI(true);
			npc.spawnMe(location.x(), location.y(), location.z());
			final double npcHp = npc.getCurrentHp();
			final var pncRow = _profiles.findComponent(id, PhantomNativeContext.COMPONENT_TYPE).orElseThrow();
			final var oldPnc = PhantomNativeContext.decode(pncRow.payload());
			final var originals = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			if ("HASH".equals(mode))
			{
				final var hashes = state.hashes();
				final var historical = new Hashes("old-" + hashes.knowledge(), hashes.topology(), hashes.progression(), hashes.commerce());
				replaceFixtureBaseline(id, copyBackgroundWithHashes(state, historical));
				final var claim = originals.load(id).orElseThrow();
				originals.replace(id, claim, copyWithHashes(claim.state(), historical));
			}
			else if ("ABSENT".equals(mode))
			{
				_profiles.deleteComponent(id, pncRow.componentType(), pncRow.rowVersion());
			}
			else
			{
				final var row = _profiles.findComponent(id, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
				final var unknown = PhantomNativeContext.completed(state.identity(), oldPnc.afterPoints(), PhantomNativeContext.Eligibility.UNKNOWN, row.rowVersion(), row.payload());
				_profiles.updateComponent(id, pncRow.componentType(), pncRow.rowVersion(), unknown.schemaVersion(), unknown.encode());
			}
			final var pending = originals.load(id).orElseThrow();
			var before = transaction.load(id).state();
			final long occupant = createManaged(context.seed() + 2).profile().profileId();
			runtime.materialization().installSoftCleanupAdmission(_ -> false);
			final var held = runtime.materialization().materialize(occupant);
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, held.status(), "Could not fill physical cap.");
			PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Expected one occupied physical slot.");
			final long lastAccess = offlineLastAccess034(oid);
			final var refused = runtime.historical().advance(id, 1, 1);
			context.record("034." + mode + ".physical", refused.reason());
			PhantomAssertions.assertEquals("catchup.recovery.materialize_capacity_reached", refused.reason(), "Baseline did not reach the saturated physical gate.");
			PhantomAssertions.assertEquals(pending, originals.load(id).orElseThrow(), "Capacity refusal changed the claim.");
			PhantomAssertions.assertEquals(before, transaction.load(id).state(), "Capacity refusal changed state.");
			if ("HASH".equals(mode))
			{
				final var inventory = before.inventory();
				final var oldWeight = new PhantomBackgroundState.InventoryFacts(inventory.mutableItemIds(), inventory.objects(), inventory.canonicalHash(),
					inventory.currentLoad() + 1, inventory.maximumLoad(), inventory.usedSlots(), inventory.maximumSlots());
				before = replaceFixtureBaseline(id, before.after(before.progress(), before.vitals(), before.position(),
					oldWeight, before.autoGetSkills(), before.clock(), before.receipt()));
			}
			final var beforeProof = transaction.nativeContext(id, oid).context();
			runtime.historical().bindNativeStatsAdmission((profile, _) -> profile == id && offscreen.get());
			rolledBackReply.set(true);
			assertPrivateStoreDeferred(runtime, transaction, id, pending, before, beforeProof);
			PhantomAssertions.assertFalse(rolledBackReply.get(), "Private rollback witness was not exercised.");
			humanArrived.set(true);
			assertPrivateStoreDeferred(runtime, transaction, id, pending, before, beforeProof);
			PhantomAssertions.assertFalse(offscreen.get(), "Human proximity did not change during private STORE.");
			offscreen.set(true);
			if ("ABSENT".equals(mode))
			{
				supersedePnc.set(true);
				final var ambiguous = runtime.historical().advance(id, 1, 1);
				PhantomAssertions.assertEquals(ResultStatusCode.RETRY, ambiguous.status(), ambiguous.reason());
				PhantomAssertions.assertEquals(pending, originals.load(id).orElseThrow(), "Unverified STORE advanced the claim.");
				PhantomAssertions.assertTrue(runtime.materialization().find(id).isPresent() && !runtime.materialization().hasPhysicalLifetime(id),
					"An unresolved private owner was released or counted as physical.");
				PhantomAssertions.assertEquals("catchup.native_stats.store_pending", runtime.historical().prepareCurrentAuthority(id).reason(),
					"Authority preparation escaped the retained STORE.");
				final var exact = committedPnc.get();
				PhantomAssertions.assertTrue(exact != null, "Third-state probe did not supersede the committed PNC revision.");
				try (var connection = DatabaseFactory.getConnection(); var restore = connection.prepareStatement(
					"UPDATE phantom_profile_components SET row_version=? WHERE profile_id=? AND component_type=? AND row_version=? AND payload=?"))
				{
					restore.setLong(1, exact.rowVersion()); restore.setLong(2, id); restore.setString(3, exact.componentType());
					restore.setLong(4, exact.rowVersion() + 1); restore.setBytes(5, exact.payload());
					PhantomAssertions.assertEquals(1, restore.executeUpdate(), "Could not expose the original committed PNC witness on TEST33332.");
				}
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().prepareCurrentAuthority(id).status(),
					"Authority preparation did not reconcile the retained private owner.");
				PhantomAssertions.assertTrue(runtime.materialization().find(id).isEmpty(), "Exact late readback leaked the private owner.");
			}
			else { lostReply.set(true); }
			beforeFarm.set(true);
			runtime.historical().advance(id, 1, 1);
			PhantomAssertions.assertFalse(beforeFarm.get(), "Private recovery did not reach the canonical FARM writer.");
			PhantomAssertions.assertEquals(1, privateStores.get(), "Expected one committed private refresh.");
			PhantomAssertions.assertFalse(exposedPrivate.get(), "Private refresh published a World Player or autosave.");
			final var ready = transaction.load(id).state();
			final var recovered = originals.load(id).orElseThrow();
			final var readyGoal = runtime.goals().load(id).orElseThrow().goal();
			PhantomAssertions.assertEquals(target, readyGoal, "Fresh authority chose a different goal from the same exact facts.");
			final var readyContext = transaction.nativeContext(id, oid).context();
			PhantomAssertions.assertEquals(state.hashes(), ready.hashes(), "Recapture did not use current authority.");
			PhantomAssertions.assertEquals(state.hashes(), recovered.state().authorityHashes(), "Replan kept old claim authority.");
			PhantomAssertions.assertEquals(pending.state().requestId(), recovered.state().requestId(), "Refresh replaced the original request.");
			PhantomAssertions.assertEquals(pending.state().cursorEpochMinute(), recovered.state().cursorEpochMinute(), "Refresh spent time.");
			PhantomAssertions.assertEquals(before.progress(), ready.progress(), "Refresh changed earned EXP/SP.");
			PhantomAssertions.assertEquals(before.vitals(), ready.vitals(), "Fixture native vitals drifted.");
			PhantomAssertions.assertEquals(before.identity(), ready.identity(), "Refresh changed identity.");
			PhantomAssertions.assertEquals(before.position(), ready.position(), "Refresh changed committed position.");
			PhantomAssertions.assertEquals(before.combat(), ready.combat(), "Private and prior native combat scalars differed in unchanged stock.");
			PhantomAssertions.assertEquals(before.loadout(), ready.loadout(), "Private and prior native loadouts differed in unchanged stock.");
			PhantomAssertions.assertEquals(state.inventory(), ready.inventory(), "Refresh did not reproduce current stock inventory facts.");
			PhantomAssertions.assertEquals(before.inventory().canonicalHash(), ready.inventory().canonicalHash(), "Refresh changed canonical items.");
			PhantomAssertions.assertEquals(before.receipt(), ready.receipt(), "Refresh changed prior receipt.");
			PhantomAssertions.assertEquals(before.clock(), ready.clock(), "Refresh changed clock.");
			PhantomAssertions.assertEquals(oldPnc.afterPolicy(), readyContext.afterPolicy(), "Refresh did not reproduce stock PNC.");
			PhantomAssertions.assertEquals(lastAccess, offlineLastAccess034(oid), "Refresh changed lastAccess.");
			final var advanced = runtime.historical().advance(id, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, advanced.status(), advanced.reason());
			final var after = transaction.load(id).state();
			PhantomAssertions.assertEquals(recovered.state().cursorEpochMinute() + 1, advanced.snapshot().state().cursorEpochMinute(), "FARM did not spend exactly one minute.");
			PhantomAssertions.assertEquals(pending.state().requestId(), advanced.snapshot().state().requestId(), "FARM replaced the original request.");
			PhantomAssertions.assertEquals(forecast.experience(), after.progress().experience() - ready.progress().experience(), "Unexpected durable FARM EXP.");
			PhantomAssertions.assertEquals(forecast.skillPoints(), after.progress().skillPoints() - ready.progress().skillPoints(), "Unexpected durable FARM SP.");
			for (var reward : forecast.creditedLoot().entrySet())
			{
				PhantomAssertions.assertEquals(reward.getValue(), after.inventory().itemCount(reward.getKey()) - ready.inventory().itemCount(reward.getKey()), "Unexpected durable FARM item " + reward.getKey());
			}
			final var ranks = transaction.readAcquisitionEligibility(id, oid, 0, after.identity().activeClassId(), List.of(42, 254), after.hashes().progression(), after.hashes());
			PhantomAssertions.assertTrue(ranks.successful() && learned.equals(ranks.snapshot().skillLevels()), "The canonical learned spoil ranks changed.");
			PhantomAssertions.assertTrue(World.getInstance().findObject(npc.getObjectId()) == npc && !npc.isDead() && npc.getCurrentHp() == npcHp,
				"Virtual FARM changed the live NPC.");
			verifyChampionRows029(after);
			final var replay = runtime.background().advanceHistorical(id, readyGoal, recovered, advanced.snapshot().state());
			PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, replay.status(), "FARM replay: " + replay.reason());
			PhantomAssertions.assertEquals(after, transaction.load(id).state(), "FARM replay paid twice.");
			PhantomAssertions.assertEquals(held.snapshot().materializedAtNanos(), runtime.materialization().find(occupant).orElseThrow().materializedAtNanos(), "Private route replaced the physical holder.");
			PhantomAssertions.assertEquals(1, runtime.materialization().occupiedPhysicalSlots(), "Private route changed physical occupancy.");
			PhantomAssertions.assertEquals(null, PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(oid), "Private route leaked identity.");
			PhantomAssertions.assertEquals(lastAccess, offlineLastAccess034(oid), "Virtual FARM changed lastAccess.");
			PhantomAssertions.assertEquals(1L, runtime.background().snapshot().virtualFarmOutcomes()
				.getOrDefault("NATIVE_STATS." + ("HASH".equals(mode) ? "HASH" : "UNKNOWN") + ".SAME_REQUEST_FARM_MINUTES", 0L), "Missing earned time for the recovered request.");
			if ("UNKNOWN".equals(mode))
			{
				final var complete = advanced.snapshot();
				PhantomAssertions.assertEquals(Status.COMPLETE, complete.state().status(), "The paid request did not complete.");
				PhantomAssertions.assertTrue(!after.receipt().operationKey().isBlank(), "Expected a prior paid FARM receipt.");
				final var hashes = after.hashes();
				replaceFixtureBaseline(id, copyBackgroundWithHashes(after, new Hashes("old-" + hashes.knowledge(), hashes.topology(), hashes.progression(), hashes.commerce())));
				final var preparation = runtime.historical().prepareCurrentAuthority(id);
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, preparation.status(), "COMPLETE authority refresh: " + preparation.reason()
					+ "; clock=" + after.clock() + "; vitality=" + transaction.nativeContext(id, oid).canonicalPoints()
					+ "; metrics=" + runtime.background().snapshot().virtualFarmOutcomes());
				PhantomAssertions.assertEquals(complete, originals.load(id).orElseThrow(), "Authority preparation rewrote completed history.");
				PhantomAssertions.assertEquals(after, transaction.load(id).state(), "Authority preparation altered the paid state.");
				PhantomAssertions.assertEquals(2, privateStores.get(), "COMPLETE did not use one private STORE under the same cap.");
				PhantomAssertions.assertEquals(held.snapshot().materializedAtNanos(), runtime.materialization().find(occupant).orElseThrow().materializedAtNanos(), "COMPLETE replaced the physical holder.");
			}
			context.record("034." + mode + ".earned", "npc=" + spec.npcId() + "; seed=" + seed + "; cursor=" + advanced.snapshot().state().cursorEpochMinute()
				+ "; EXP=" + forecast.experience() + "; SP=" + forecast.skillPoints() + "; loot=" + forecast.creditedLoot() + "; stockExclusiveSpoil=" + spoilItems);
		}
		finally { if (npc != null) { npc.deleteMe(); } }
	}

	private static long offlineLastAccess034(int objectId) throws Exception
	{
		try (var connection = DatabaseFactory.getConnection();
			var query = connection.prepareStatement("SELECT lastAccess FROM characters WHERE charId=? AND online=0"))
		{
			query.setInt(1, objectId);
			try (var rows = query.executeQuery())
			{
				PhantomAssertions.assertTrue(rows.next(), "Fixture changed online state.");
				return rows.getLong(1);
			}
		}
	}

	private static void requireTest33332() throws Exception
	{
		try (var connection = DatabaseFactory.getConnection();
			var query = connection.prepareStatement("SELECT @@port"); var rows = query.executeQuery())
		{
			PhantomAssertions.assertTrue(rows.next(), "Could not attest historical recovery TEST port.");
			PhantomAssertions.assertEquals(33332, rows.getInt(1), "Historical recovery fixture requires isolated TEST33332.");
		}
	}

	private void testRenewalOwnedPending(PhantomTestContext context, String side) throws Exception
	{
		final long profileId = createManaged(context.seed() + 41).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final Snapshot complete = completeWindow(runtime, profileId, context.seed());
			final var goal = runtime.goals().load(profileId).orElseThrow().goal();
			final var before = runtime.transaction().load(profileId).state();
			final var position = before.position();
			final var afterPosition = new Position(position.instanceId(), position.x() + 8, position.y(), position.z(), position.heading(), position.committedAnchorId());
			final var intended = copyWithPositionAndClock(before, afterPosition, before.clock());
			final var prepared = runtime.transaction().prepareOwnedStore(intended, goal, 123456789L, before.state());
			PhantomAssertions.assertTrue(prepared.successful(), "Cold owned-pending fixture rejected PREPARE: " + prepared.status());
			if (side.equals("AFTER")) { moveCanonicalFixture(before.identity().characterObjectId(), afterPosition); }
			if (side.equals("NEITHER")) { moveCanonicalFixture(before.identity().characterObjectId(), new Position(position.instanceId(), position.x() + 16, position.y(), position.z(), position.heading(), position.committedAnchorId())); }
			final var progress = runtime.transaction().load(profileId).state().progress();
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			context.record("renewal.owned." + side, begun.status() + "/" + begun.reason());
			if (side.equals("NEITHER"))
			{
				PhantomAssertions.assertEquals(ResultStatusCode.REPLAN_REQUIRED, begun.status(), "Unknown canonical projection was admitted.");
				PhantomAssertions.assertEquals(complete, runtime.historical().status(profileId).orElseThrow(), "Rejected renewal rewrote the COMPLETE prefix.");
				PhantomAssertions.assertTrue(_profiles.findComponent(profileId, org.l2jmobius.gameserver.phantoms.background.PhantomOwnedStoreIntent.COMPONENT_TYPE).isPresent(), "Unknown projection discarded its receipt.");
			}
			else
			{
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "COMPLETE renewal rejected recoverable owned " + side + ": " + begun.reason());
				PhantomAssertions.assertEquals(FROM_MINUTE + 4, begun.snapshot().state().cursorEpochMinute(), "Reconciliation replayed the completed prefix.");
				PhantomAssertions.assertEquals(complete.state().goalId(), begun.snapshot().state().goalId(), "Reconciliation replaced the owned goal.");
				PhantomAssertions.assertEquals(progress, runtime.transaction().load(profileId).state().progress(), "Reconciliation awarded progression twice.");
				PhantomAssertions.assertFalse(_profiles.findComponent(profileId, org.l2jmobius.gameserver.phantoms.background.PhantomOwnedStoreIntent.COMPONENT_TYPE).isPresent(), "Reconciliation retained a resolved receipt.");
			}
		}
	}

	private void testRunningVerifyPending(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 32).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "VERIFY_PENDING fixture did not begin history.");
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "VERIFY_PENDING fixture did not commit its first interval.");
			final Snapshot before = runtime.historical().status(profileId).orElseThrow();
			final var component = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
			final var codec = new PhantomBackgroundStateCodec();
			final PhantomBackgroundState committed = codec.decode(component.payload());
			_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, component.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, codec.encode(committed.withState(PhantomBackgroundState.State.VERIFY_PENDING)));
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.VERIFY_PENDING, runtime.transaction().load(profileId).state().state(), "TEST did not expose a committed pending marker.");
			final var resumed = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, resumed.status(), "RUNNING history rejected a verifiable pending commit: " + resumed.reason());
			PhantomAssertions.assertEquals(before.state().requestId(), resumed.snapshot().state().requestId(), "Pending reconciliation replaced request ownership.");
			PhantomAssertions.assertEquals(before.state().cursorEpochMinute() + 1, resumed.snapshot().state().cursorEpochMinute(), "Pending reconciliation did not advance the same cursor once.");
		}
	}

	private void testFailedRecoveryVerifyPending(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 33).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Failed pending fixture did not begin history.");
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Failed pending fixture did not commit its first interval.");
			final Snapshot before = runtime.historical().status(profileId).orElseThrow();
			final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			store.replace(profileId, before, before.state().failed("transaction.item_conflict"));
			final var component = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
			final var codec = new PhantomBackgroundStateCodec();
			_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, component.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, codec.encode(codec.decode(component.payload()).withState(PhantomBackgroundState.State.VERIFY_PENDING)));
			final var resumed = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, resumed.status(), "Failed recovery rejected a verifiable pending commit: " + resumed.reason());
			PhantomAssertions.assertEquals(before.state().requestId(), resumed.snapshot().state().requestId(), "Failed pending recovery replaced the request.");
			PhantomAssertions.assertEquals(before.state().cursorEpochMinute() + 1, resumed.snapshot().state().cursorEpochMinute(), "Failed pending recovery lost the cursor.");
		}
	}

	private void testPrerequisiteRecovery(PhantomTestContext context, String missing, boolean durableFailure) throws Exception
	{
		final long profileId = createManaged(context.seed() + missing.hashCode() + (durableFailure ? 0 : 40)).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Prerequisite fixture did not begin history.");
			if (!"goal".equals(missing)) { PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Prerequisite fixture did not commit its prefix."); }
			final Snapshot before = runtime.historical().status(profileId).orElseThrow();
			if (durableFailure)
			{
				final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
				store.replace(profileId, before, before.state().failed("transaction.item_conflict"));
			}
			switch (missing)
			{
				case "background" -> deleteComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE);
				case "goal" -> deleteComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE);
				case "revision" ->
				{
					final var current = runtime.goals().load(profileId).orElseThrow();
					final var state = runtime.background().acquisitionSnapshot(profileId).orElseThrow();
					final var plan = runtime.planner().replaceFromState(profileId, state, current.goal(), context.seed(), before.state().planOrdinal() + 1);
					PhantomAssertions.assertTrue(plan.ready(), "Stale revision fixture had no deterministic replacement.");
					runtime.goals().replace(profileId, current.rowVersion(), plan.goal());
				}
				default -> throw new IllegalArgumentException(missing);
			}
			final var resumed = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, resumed.status(), "Known " + missing + " recovery remained terminal: " + resumed.reason());
			PhantomAssertions.assertEquals(before.state().requestId(), resumed.snapshot().state().requestId(), "Known " + missing + " recovery replaced the request.");
			PhantomAssertions.assertEquals(before.state().cursorEpochMinute() + 1, resumed.snapshot().state().cursorEpochMinute(), "Known " + missing + " recovery lost the cursor.");
		}
	}

	private void testMidstreamGoalMissing(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 37).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Midstream fixture did not begin.");
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Midstream fixture did not commit a prefix.");
			final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot before = store.load(profileId).orElseThrow();
			final Snapshot failed = store.replace(profileId, before, before.state().failed("transaction.item_conflict"));
			deleteComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE);
			final var rejected = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.REPLAN_REQUIRED, rejected.status(), "Midstream missing goal silently recreated a possibly different plan.");
			PhantomAssertions.assertEquals("catchup.recovery.goal_missing", rejected.reason(), "Midstream missing goal lost its typed boundary.");
			PhantomAssertions.assertEquals(failed, store.load(profileId).orElseThrow(), "Midstream missing goal rewrote the accepted cursor.");
		}
	}

	private void testReadyLocalDemandRebuild(PhantomTestContext context, boolean legacyRecovery, boolean latentRecovery, boolean runningPendingRecovery) throws Exception
	{
		testReadyLocalDemandRebuild(context, legacyRecovery, latentRecovery, runningPendingRecovery, false);
	}

	private void testReadyLocalDemandRebuild(PhantomTestContext context, boolean legacyRecovery, boolean latentRecovery, boolean runningPendingRecovery, boolean syntheticHuman) throws Exception
	{
		testReadyLocalDemandRebuild(context, legacyRecovery, latentRecovery, runningPendingRecovery, syntheticHuman, false);
	}

	private void testReadyLocalDemandRebuild(PhantomTestContext context, boolean legacyRecovery, boolean latentRecovery, boolean runningPendingRecovery, boolean syntheticHuman, boolean executor) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 29);
		final long profileId = managed.profile().profileId();
		final var ecologyCatalog = PhantomPopulationEcologyCatalog.load(context.moduleRoot().resolve("dist/game/data/phantoms/population/high-five-ecology-v1.xml"), _catalog, PhantomSocialCatalog.load(context.moduleRoot().resolve("dist/game/data/phantoms/social/high-five-social-v1.xml")));
		final long day = Instant.parse("2026-01-05T00:00:00Z").getEpochSecond() / 60;
		long from = 0;
		for (int offset = 0; offset < 7 * 1440; offset += 5)
		{
			final long minute = day + offset;
			final var schedule = _catalog.evaluate(managed.state().scheduleTemplate(), Instant.ofEpochSecond(minute * 60), ZoneOffset.UTC, managed.state().schedulePhaseMinutes());
			if ((schedule.state() == PhantomActivityState.ACTIVE) && (schedule.nextBoundary().getEpochSecond() >= (minute + 20) * 60)) { from = minute; break; }
		}
		PhantomAssertions.assertTrue(from > 0, "TEST profile has no bounded calendar-online interval.");
		final long completedAt = from;
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()); var humanSession = new org.l2jmobius.gameserver.localplay.LocalPlaySyntheticHumanSession(_environment.observer().objectId(), _environment.observer().characterName()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, completedAt - 4, completedAt, context.seed()).status(), "Local-demand fixture did not begin history.");
			final Position provenIngress = runtime.transaction().load(profileId).state().position();
			final Snapshot old = runtime.historical().advance(profileId, 4, 4).snapshot();
			PhantomAssertions.assertEquals(Status.COMPLETE, old.state().status(), "Local-demand fixture has no completed window.");
			context.record("historical.linkedBaseline." + profileId, runtime.transaction().load(profileId).state());
			deleteComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE);
			deleteComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			// Native creation origins are random; four intervals can end at an overlapping route/farm anchor.
			// This missing-projection fixture requires an unambiguous canonical ingress already proven by begin().
			PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Fixture reset retained a baseline owner.");
			PhantomAssertions.assertEquals(null, PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(managed.profile().characterObjectId()), "Fixture reset retained an identity owner.");
			PhantomAssertions.assertEquals(null, World.getInstance().getPlayer(managed.profile().characterObjectId()), "Fixture reset retained a World Player.");
			PhantomAssertions.assertFalse(org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(managed.profile().characterObjectId()), "Fixture reset retained an autosave owner.");
			moveCanonicalFixture(managed.profile().characterObjectId(), provenIngress);
			if (syntheticHuman)
			{
				final Player human = humanSession.start();
				human.teleToLocation(managed.state().creationX(), managed.state().creationY(), managed.state().creationZ()); human.onTeleported();
				PhantomAssertions.assertTrue(humanSession.valid(), "Linked TEST synthetic human was not an ordinary World Player.");
				context.record("synthetic.linkedHuman", org.l2jmobius.gameserver.localplay.LocalPlayPilotActions.snapshot(human));
			}
			recordLinkedTransition(context, "01-human-demand", profileId, runtime, "READY linked, calendar online", "local demand pending");
			final var assignment = ecologyCatalog.assign(PhantomPopulationEcologyState.Preset.LIVING, managed.state().populationGeneration(), managed.state().creationOrdinal(), context.seed(), completedAt, 0, 0, managed.state().scheduleTemplate());
			final var ecologyState = new PhantomPopulationEcologyState(assignment.catalogHash(), assignment.preset(), assignment.ecologyGeneration(), assignment.assignmentOrdinal(), assignment.assignedAtEpochMinute(), assignment.virtualJoinEpochMinute(), completedAt, completedAt, PhantomPopulationEcologyState.Pace.OUTLIER, 10000, assignment.productiveBlockMinutes(), assignment.personality(), assignment.initialSocialTraits(), assignment.scheduleTemplate(), assignment.disposition(), assignment.turnoverEligibleEpochMinute(), assignment.replacesProfileId(), "", 0, 0, 0, "");
			final var ecologyStore = new PhantomPopulationEcologyStore(_profiles);
			ecologyStore.insert(profileId, ecologyState);
			final boolean[] injectedPending = {false};
			final List<String> historyCalls = new ArrayList<>();
			final var historicalPort = new PhantomPopulationEcologyService.HistoricalPort()
			{
				@Override public Optional<Snapshot> status(long id) { return runtime.historical().status(id); }
				@Override public PhantomHistoricalBackgroundService.Result begin(long id, long start, long target, long seed)
				{
					final var begun = runtime.historical().begin(id, start, target, seed);
					historyCalls.add("begin=" + begun.status() + "/" + begun.reason() + "/" + (begun.snapshot() == null ? "absent" : begun.snapshot().state().status()));
					context.record("historical.linkedCalls." + profileId, String.join(";", historyCalls));
					if ((id == profileId) && begun.reason().startsWith("catchup.renewal.")) { recordLinkedTransition(context, "03-historical-renewal", id, runtime, begun.status().name(), begun.reason()); }
					if (runningPendingRecovery && (id == profileId) && begun.successful() && !injectedPending[0])
					{
						injectedPending[0] = true;
						final var prefix = runtime.historical().advance(id, 1, 1);
						PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, prefix.status(), "Linked RUNNING fixture did not commit a prefix interval.");
						final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
						store.replace(id, prefix.snapshot(), prefix.snapshot().state().failed("transaction.item_conflict"));
						final var component = _profiles.findComponent(id, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
						final var codec = new PhantomBackgroundStateCodec();
						_profiles.updateComponent(id, PhantomBackgroundState.COMPONENT_TYPE, component.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, codec.encode(codec.decode(component.payload()).withState(PhantomBackgroundState.State.VERIFY_PENDING)));
						recordLinkedTransition(context, "03a-running-pending", id, runtime, "RUNNING_PREFIX_VERIFY_PENDING", "transaction.item_conflict");
					}
					return begun;
				}
				@Override public PhantomHistoricalBackgroundService.Result advance(long id, int intervals, int minutes)
				{
					final var advanced = runtime.historical().advance(id, intervals, minutes);
					historyCalls.add("advance=" + advanced.status() + "/" + advanced.reason() + "/" + (advanced.snapshot() == null ? "absent" : advanced.snapshot().state().status()));
					context.record("historical.linkedCalls." + profileId, String.join(";", historyCalls));
					return advanced;
				}
			};
			final var ecology = new PhantomPopulationEcologyService(ecologyCatalog, _catalog, ecologyStore, historicalPort, id -> runtime.materialization().find(id).isPresent(), id -> "", java.time.Clock.fixed(Instant.ofEpochSecond((completedAt + 10) * 60), ZoneOffset.UTC), ZoneOffset.UTC, PhantomPopulationEcologyState.Preset.LIVING, 0, 10, worker -> { worker.run(); return true; });
			ecology.installRuntime(id -> id == profileId ? Optional.of(managed) : Optional.empty(), new PhantomPopulationEcologyService.PopulationEvents()
			{
				@Override public void requestArchive(long id) {}
				@Override public void reconcilePopulation() {}
				@Override public void ecologyFenceChanged(long id) {}
			});
			ecology.enablePeriodicDueMode();
			ecology.register(managed);
			try
			{
				if (syntheticHuman)
				{
					final var signals = new org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort()
					{
						public SignalDelivery submit(long id, org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal signal) { return SignalDelivery.ACCEPTED; }
						public SignalDelivery withdraw(long id, String source, long sequence) { return SignalDelivery.ACCEPTED; }
					};
					final var topology = org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyService.fromSnapshotForTesting(_production.topology().snapshot(), _production.topologyBackend(), org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPolicy.productionDefaults(), signals);
					PhantomAssertions.assertTrue(topology.start(), "Linked native human topology did not start.");
					try
					{
						topology.registerProfile(profileId);
						topology.updateProfile(profileId, new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(managed.state().creationX(), managed.state().creationY(), managed.state().creationZ(), 0), 1);
						final var locality = new org.l2jmobius.gameserver.phantoms.topology.PhantomHumanLocalityControl(topology, signals, org.l2jmobius.gameserver.phantoms.PhantomSystem::onlineHumanPoints, System::currentTimeMillis, id -> id == profileId);
						locality.installPreparationDemand(ecology::updateMaterializationDemand, () -> 1);
						locality.onPulse();
						PhantomAssertions.assertTrue(locality.isLocal(profileId), "Production World human supplier did not drive linked ecology demand.");
					}
					finally { topology.beginStop(); topology.finishStop(); }
				}
				else { ecology.updateMaterializationDemand(List.of(new PhantomPopulationEcologyService.DemandFact(profileId, 1, true, 1, 1)), 1); }
				PhantomAssertions.assertFalse(ecology.requestMaterializationDue(profileId).complete(), "Missing renewal crossed readiness before repair.");
				recordLinkedTransition(context, "02-ecology-due", profileId, runtime, ecology.dueSnapshot(profileId).toString(), ecology.dueSnapshot(profileId).reason());
				PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "NORMAL Player appeared before readiness.");
				for (int pulse = 0; (pulse < 512) && !ecology.requestMaterializationDue(profileId).complete(); pulse++) { ecology.onPopulationPulse(); }
				PhantomAssertions.assertTrue(context.measurements().containsKey("m1.linked.03-historical-renewal"), "Ecology did not publish a typed historical renewal result.");
				if (runningPendingRecovery) { PhantomAssertions.assertTrue(injectedPending[0], "Linked fixture did not exercise an already RUNNING request."); }
				PhantomAssertions.assertTrue(ecology.requestMaterializationDue(profileId).complete(), "Local demand did not finish the same renewal: due=" + ecology.dueSnapshot(profileId) + ",progress=" + ecology.progressSnapshot(profileId) + ",preparation=" + ecology.preparationSnapshot() + ",failure=" + ecology.snapshot().lastFailure());
				recordLinkedTransition(context, "04-readiness-complete", profileId, runtime, ecology.dueSnapshot(profileId).toString(), ecology.dueSnapshot(profileId).reason());
				final Snapshot renewed = runtime.historical().status(profileId).orElseThrow();
				PhantomAssertions.assertEquals(Status.COMPLETE, renewed.state().status(), "Demand did not finish historical window.");
				PhantomAssertions.assertTrue(!old.state().requestId().equals(renewed.state().requestId()), "Demand reused prior completed request.");
				PhantomAssertions.assertEquals(renewed.state().targetEpochMinute(), ecologyStore.load(profileId).orElseThrow().state().calendarCursorEpochMinute(), "Ecology lost the requested horizon.");
				PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Historical baseline Player remained before NORMAL admission.");
				if (legacyRecovery)
				{
					recoverLegacyFixture(profileId, managed.profile().characterObjectId(), runtime, context);
				}
				if (latentRecovery)
				{
					recoverLatentFixture(profileId, managed.profile().characterObjectId(), runtime, context);
				}
				final var engineRef = new AtomicReference<PhantomDecisionEngine>();
				final var navigation = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService(new PhantomMetrics());
				final var travelQuery = org.l2jmobius.gameserver.phantoms.background.PhantomNormalGatekeeperTravel.load(Path.of("data/phantoms/travel/high-five-normal-gk.xml"), _production.topology());
				final var travel = new org.l2jmobius.gameserver.phantoms.background.PhantomVisibleFarmTravel(runtime.materialization(), runtime.background(), travelQuery, navigation, runtime.historical()::permitsNormalOperation, noSignals());
				final var autoPlay = new PhantomVisibleAutoPlay(runtime.materialization(), engineRef::get, runtime.historical()::permitsNormalOperation);
				final var candidates = new PhantomCandidateRegistry();
				final var handlers = new PhantomStepHandlerRegistry();
				if (executor)
				{
					final var binding = org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundDecision.bindVisibleLife(runtime.background(), travel, autoPlay, runtime.historical(), engineRef::get);
					binding.registerCandidates(candidates); binding.registerHandlers(handlers);
				}
				candidates.seal(); handlers.seal();
				final var engine = new PhantomDecisionEngine(runtime.goals(), candidates, handlers, new PhantomMetrics(), 1);
				engineRef.set(engine); engine.start();
				PhantomAssertions.assertEquals(PhantomDecisionEngine.AttachResult.ATTACHED, engine.attach(profileId), "Rebuilt goal did not attach to Decision.");
				final var port = new org.l2jmobius.gameserver.phantoms.activity.PhantomReconcileFirstActivityPort(new org.l2jmobius.gameserver.phantoms.activity.PhantomMaterializationServiceActivityPort(runtime.materialization()));
				port.installReadiness(id -> ecology.requestMaterializationDue(id).complete() ? org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.TransitionOutcome.success() : org.l2jmobius.gameserver.phantoms.activity.PhantomActivityMaterializationPort.TransitionOutcome.deferred());
				final var workCount = new java.util.concurrent.atomic.AtomicInteger();
				final var scheduler = new org.l2jmobius.gameserver.phantoms.PhantomScheduler(1, 100, 1, new PhantomMetrics(), new org.l2jmobius.gameserver.phantoms.PhantomDiagnosticTrace(false, 64, 16, new PhantomMetrics()), port, item -> { workCount.incrementAndGet(); engine.accept(item); });
				if (executor)
				{
					navigation.start(); scheduler.start(); scheduler.register(profileId);
					scheduler.submitSignal(profileId, new org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal("test.world.local", 1, PhantomActivityState.ACTIVE, navigation.policy().maximumAttemptDurationMillis() + 20000));
					final long materializationDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
					while (!runtime.materialization().find(profileId).map(value -> value.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE).orElse(false) && (System.nanoTime() < materializationDeadline)) { Thread.sleep(10); }
					PhantomAssertions.assertTrue(runtime.materialization().find(profileId).map(value -> value.state() == org.l2jmobius.gameserver.phantoms.player.PhantomMaterializedPlayer.State.ACTIVE).orElse(false), "Actual activity readiness did not finish materializing the linked Player.");
					context.record("executor.manualMaterialize", false);
				}
				else
				{
					final var normal = runtime.materialization().materialize(profileId);
					recordLinkedTransition(context, "05-normal-materialization", profileId, runtime, normal.status().name(), normal.status().name());
					PhantomAssertions.assertEquals(PhantomMaterializationService.ResultStatus.SUCCESS, normal.status(), "Complete readiness did not admit a real NORMAL Player.");
				}
				if (latentRecovery)
				{
					final var busyWitness = latentWitness(profileId, managed.profile().characterObjectId());
					final long beforeBusy = componentRowVersion(profileId, PhantomBackgroundState.COMPONENT_TYPE);
					final var busy = runtime.background().recoverAttestedLegacyMaterializedDrift(busyWitness);
					PhantomAssertions.assertEquals("recovery.legacy.identity_busy", busy.reason(), "Runtime Player identity lease did not fence latent repair.");
					PhantomAssertions.assertEquals(beforeBusy, componentRowVersion(profileId, PhantomBackgroundState.COMPONENT_TYPE), "Runtime-busy latent repair wrote a component.");
				}
				Player nativePlayer;
				try (var action = runtime.materialization().tryAcquireAction(profileId).orElseThrow())
				{
					nativePlayer = action.player();
					PhantomAssertions.assertEquals(managed.profile().characterObjectId(), action.player().getObjectId(), "NORMAL Player changed the linked identity.");
					PhantomAssertions.assertTrue(World.getInstance().getPlayer(action.player().getObjectId()) == action.player(), "NORMAL Player is absent from World.");
				}
				var goal = runtime.goals().load(profileId).orElseThrow().goal();
				PhantomAssertions.assertEquals(PhantomBackgroundGoalSpec.GOAL_TYPE, goal.goalType(), "Rebuilt local goal did not select native farm AutoPlay.");
				if (runtime.materialization().tryAcquireAction(profileId).map(action -> { try (action) { return action.player().isDead(); } }).orElse(false))
				{
					final var recovered = runtime.background().recover(profileId, goal, PhantomActivityState.ACTIVE);
					PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.SUCCESS, recovered.status(), "Native death recovery failed before AutoPlay: " + recovered.reason());
					try (var action = runtime.materialization().tryAcquireAction(profileId).orElseThrow()) { nativePlayer = action.player(); }
					goal = runtime.goals().load(profileId).orElseThrow().goal();
				}
				Monster monster = null;
				try
				{
					final var decision = engine.find(profileId).orElseThrow();
					recordLinkedTransition(context, "06-decision-runtime", profileId, runtime, decision.runtimeState().name(), decision.reasonKey());
					final boolean current = (decision.goalId() == goal.goalId()) && (decision.goalRevision() == goal.revision()) && (decision.goalStatus() == PhantomGoalStatus.ACTIVE) && PhantomBackgroundGoalSpec.GOAL_TYPE.equals(decision.goalType()) && ecology.requestMaterializationDue(profileId).complete();
					recordLinkedTransition(context, "07-autoplay-current", profileId, runtime, Boolean.toString(current), current ? "all current() guards satisfied" : "decision goal or readiness mismatch");
					PhantomAssertions.assertTrue(current, "AutoPlay.current guard did not match the active Decision goal and readiness.");
					final var nativeSnapshot = runtime.materialization().find(profileId).orElseThrow();
					try (var action = runtime.materialization().tryAcquireAction(profileId).orElseThrow())
					{
						PhantomAssertions.assertTrue(action.player().hasHeadlessOutboundSession() && action.player().isOnline() && !action.player().isDead(), "Rebuilt Player lacks native AutoPlay admission: headless=" + action.player().hasHeadlessOutboundSession() + ",online=" + action.player().isOnline() + ",dead=" + action.player().isDead());
					}
					monster = new Monster(NpcData.getInstance().getTemplate(PhantomBackgroundGoalSpec.parse(goal).npcId()));
					if (executor) { monster.disableCoreAI(true); }
					monster.setInstanceId(nativePlayer.getInstanceId());
					final var nativeSpawn = new Spawn(monster.getTemplate());
					nativeSpawn.setXYZ(nativePlayer.getX() + 20, nativePlayer.getY(), nativePlayer.getZ());
					monster.setSpawn(nativeSpawn);
					monster.setCurrentHpMp(monster.getMaxHp(), monster.getMaxMp());
					monster.spawnMe(nativePlayer.getX() + 20, nativePlayer.getY(), nativePlayer.getZ());
					final double initialHp = monster.getCurrentHp();
					final Player nativeActor = nativePlayer;
					final int exactNpcId = monster.getId();
					final var damageBefore = new java.util.LinkedHashMap<Monster, Long>();
					if (executor)
					{
						for (Monster target : World.getInstance().getVisibleObjectsInRange(nativeActor, Monster.class, 1000))
						{
							if (target.getId() == exactNpcId) { final var aggro = target.getAggroList().get(nativeActor); damageBefore.put(target, aggro == null ? 0L : aggro.getDamage()); }
						}
					}
					final long startDeadline = System.nanoTime() + (executor ? navigation.policy().maximumAttemptDurationNanos() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5) : java.util.concurrent.TimeUnit.SECONDS.toNanos(30));
					if (executor) { while (!autoPlay.running(profileId, goal) && (System.nanoTime() < startDeadline)) { Thread.sleep(100); goal = runtime.goals().load(profileId).orElseThrow().goal(); } }
					context.record("executor.firstGuard", runtime.background().directive(profileId, goal, PhantomActivityState.ACTIVE) + "/" + travel.reason(profileId) + "/" + engine.find(profileId));
					final boolean started = executor ? autoPlay.running(profileId, goal) : autoPlay.start(profileId, goal);
					if (executor) { context.record("executor.manualAutoPlayStart", false); context.record("executor.activityWorkCount", workCount.get()); PhantomAssertions.assertTrue(workCount.get() > 0, "No actual activity work reached engine."); }
					recordLinkedTransition(context, "08-autoplay-start", profileId, runtime, Boolean.toString(started), started ? "native pools admitted" : "start guard: snapshot=" + nativeSnapshot + ",decision=" + decision + ",headless=" + nativePlayer.hasHeadlessOutboundSession() + ",online=" + nativePlayer.isOnline() + ",dead=" + nativePlayer.isDead());
					PhantomAssertions.assertTrue(started, "Rebuilt goal did not start native AutoPlay: materialization=" + nativeSnapshot + ",decision=" + decision + ",goal=" + goal.goalType() + "/" + goal.revision());
					PhantomAssertions.assertTrue(autoPlay.running(profileId, goal), "Native AutoPlay was not running for rebuilt Player.");
					final long actionDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
					final int activeNpcId = PhantomBackgroundGoalSpec.parse(goal).npcId();
					Monster damagedTarget = null;
					while ((System.nanoTime() < actionDeadline) && (executor || (monster.getCurrentHp() >= initialHp)))
					{
						if (executor)
						{
							for (Monster target : World.getInstance().getVisibleObjectsInRange(nativeActor, Monster.class, 1000)) { if (target.getId() == activeNpcId) { damageBefore.putIfAbsent(target, 0L); } }
							damagedTarget = damageBefore.entrySet().stream().filter(entry -> (entry.getKey().getId() == activeNpcId) && (entry.getKey().getAggroList().get(nativeActor) != null) && (entry.getKey().getAggroList().get(nativeActor).getDamage() > entry.getValue())).map(Map.Entry::getKey).findFirst().orElse(null);
							if (damagedTarget != null) { break; }
						}
						Thread.sleep(20);
					}
					if (executor && (damagedTarget != null)) { context.record("executor.nativeDamage", "actor=" + nativeActor.getObjectId() + ",target=" + damagedTarget.getObjectId() + ",npc=" + damagedTarget.getId() + ",damage=" + damagedTarget.getAggroList().get(nativeActor).getDamage() + ",hp=" + damagedTarget.getCurrentHp()); }
					recordLinkedTransition(context, "09-first-native-action", profileId, runtime, "monsterHp=" + monster.getCurrentHp(), monster.getCurrentHp() < initialHp ? "native attack damage=" + (initialHp - monster.getCurrentHp()) : "no attack: online=" + nativePlayer.isOnline() + ",dead=" + nativePlayer.isDead() + ",moving=" + nativePlayer.isMoving() + ",auto=" + nativePlayer.isAutoPlaying() + ",target=" + nativePlayer.getTarget() + ",peace=" + nativePlayer.isInsideZone(org.l2jmobius.gameserver.model.zone.ZoneId.PEACE));
					PhantomAssertions.assertTrue(executor ? damagedTarget != null : monster.getCurrentHp() < initialHp, "Native AutoPlay did not perform its first attributed exact-NPC attack.");
				}
				catch (Exception | AssertionError failure)
				{
					if (executor) { context.record("executor.actionFailure", failure.toString()); }
					throw failure;
				}
				finally
				{
					engine.beginStop();
					autoPlay.stop(profileId);
					if (monster != null) { monster.deleteMe(); }
					try (var action = runtime.materialization().tryAcquireAction(profileId).orElse(null))
					{
						if ((action != null) && !executor)
						{
							final var player = action.player();
							player.abortAttack(); player.abortCast(); player.stopMove(null); player.setTarget(null);
							player.getAI().setIntention(org.l2jmobius.gameserver.ai.Intention.IDLE);
							player.getAI().setAutoAttacking(false);
							org.l2jmobius.gameserver.taskmanagers.AttackStanceTaskManager.getInstance().removeAttackStanceTask(player);
						}
					}
					engine.beginStop(); engine.finishStop();
					if (executor)
					{
						scheduler.unregister(profileId);
						final long cleanupDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45);
						while (runtime.materialization().find(profileId).isPresent() && (System.nanoTime() < cleanupDeadline)) { scheduler.retryTransition(profileId); Thread.sleep(100); }
						scheduler.beginStop(); scheduler.finishStop();
						recordLinkedTransition(context, "10-cleanup", profileId, runtime, scheduler.snapshot().state().name(), "actual activity cleanup");
						PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Actual scheduler cleanup retained Player: " + runtime.materialization().find(profileId) + ",lifecycle=" + runtime.lifecycleFailure());
					}
					else
					{
						final var cleanup = runtime.materialization().dematerialize(profileId);
						recordLinkedTransition(context, "10-cleanup", profileId, runtime, cleanup.status().name(), cleanup.status().name());
						PhantomAssertions.assertEquals(ResultStatus.SUCCESS, cleanup.status(), "Native action cleanup retained Player: " + cleanup + ", lifecycle=" + runtime.lifecycleFailure());
					}
					PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty() && World.getInstance().getPlayer(managed.profile().characterObjectId()) == null, "Native action cleanup left a runtime Player.");
					PhantomAssertions.assertTrue(runtime.transaction().load(profileId).state().state() != PhantomBackgroundState.State.MATERIALIZED, "Native action cleanup left an orphaned MATERIALIZED background state.");
					if (executor) { scheduler.retryTransition(profileId); scheduler.finishStop(); navigation.beginStop(); navigation.finishStop(); }
				}
			}
			finally { ecology.beginStop(); ecology.finishStop(); }
		}
	}

	private static void recoverLegacyFixture(long profileId, int objectId, RuntimeHarness runtime, PhantomTestContext context) throws Exception
	{
		PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.SUCCESS, runtime.transaction().markMaterialized(profileId, objectId).status(), "Linked legacy fixture could not enter MATERIALIZED.");
		try (Connection connection = DatabaseFactory.getConnection();
			PreparedStatement statement = connection.prepareStatement("UPDATE characters SET x=x+16,heading=heading+1 WHERE charId=?"))
		{
			statement.setInt(1, objectId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "Linked legacy fixture did not drift canonical position.");
		}
		PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.INCONSISTENT, runtime.transaction().abortMaterialization(profileId, objectId).status(), "Linked legacy fixture did not fail closed before repair.");
		final PhantomBackgroundTransaction.LegacyHeadlessWitness witness;
		try (Connection connection = DatabaseFactory.getConnection();
			PreparedStatement statement = connection.prepareStatement("SELECT pc.row_version,pc.payload,c.curHp,c.curMp,c.curCp,c.x,c.y,c.z,c.heading FROM phantom_profile_components pc JOIN characters c ON c.charId=? WHERE pc.profile_id=? AND pc.component_type='background.state'"))
		{
			statement.setInt(1, objectId);
			statement.setLong(2, profileId);
			try (ResultSet result = statement.executeQuery())
			{
				PhantomAssertions.assertTrue(result.next(), "Linked legacy fixture witness is absent.");
				witness = new PhantomBackgroundTransaction.LegacyHeadlessWitness(profileId, objectId, result.getLong("row_version"), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(result.getBytes("payload"))), result.getDouble("curHp"), result.getDouble("curMp"), result.getDouble("curCp"), result.getInt("x"), result.getInt("y"), result.getInt("z"), result.getInt("heading"));
			}
		}
		final var recovered = runtime.background().recoverAttestedLegacyHeadlessDrift(witness);
		recordLinkedTransition(context, "04a-legacy-recovery", profileId, runtime, recovered.status().name(), recovered.reason());
		PhantomAssertions.assertTrue(recovered.successful(), "Attested linked legacy fixture did not recover: " + recovered.reason());
	}

	private static void recoverLatentFixture(long profileId, int objectId, RuntimeHarness runtime, PhantomTestContext context) throws Exception
	{
		PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.SUCCESS, runtime.transaction().markMaterialized(profileId, objectId).status(), "Linked latent fixture could not enter MATERIALIZED.");
		try (Connection connection = DatabaseFactory.getConnection();
			PreparedStatement statement = connection.prepareStatement("UPDATE characters SET x=x+16,heading=heading+1 WHERE charId=?"))
		{
			statement.setInt(1, objectId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "Linked latent fixture did not drift canonical position.");
		}
		final var recovered = runtime.background().recoverAttestedLegacyMaterializedDrift(latentWitness(profileId, objectId));
		recordLinkedTransition(context, "04b-latent-recovery", profileId, runtime, recovered.status().name(), recovered.reason());
		PhantomAssertions.assertTrue(recovered.successful(), "Attested linked latent fixture did not recover: " + recovered.reason());
	}

	private static PhantomBackgroundTransaction.LegacyMaterializedWitness latentWitness(long profileId, int objectId) throws Exception
	{
		try (Connection connection = DatabaseFactory.getConnection();
			PreparedStatement statement = connection.prepareStatement("SELECT pc.row_version,pc.payload,c.curHp,c.curMp,c.curCp,c.x,c.y,c.z,c.heading FROM phantom_profile_components pc JOIN characters c ON c.charId=? WHERE pc.profile_id=? AND pc.component_type='background.state'"))
		{
			statement.setInt(1, objectId);
			statement.setLong(2, profileId);
			try (ResultSet result = statement.executeQuery())
			{
				PhantomAssertions.assertTrue(result.next(), "Linked latent fixture witness is absent.");
				final byte[] payload = result.getBytes("payload");
				PhantomAssertions.assertEquals(0, (int) payload[8], "Linked latent fixture was not MATERIALIZED.");
				final byte[] marker = payload.clone();
				marker[8] = 4;
				return new PhantomBackgroundTransaction.LegacyMaterializedWitness(profileId, objectId, result.getLong("row_version"), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload)), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(marker)), result.getDouble("curHp"), result.getDouble("curMp"), result.getDouble("curCp"), result.getInt("x"), result.getInt("y"), result.getInt("z"), result.getInt("heading"));
			}
		}
	}

	private static long componentRowVersion(long profileId, String type) throws Exception
	{
		try (Connection connection = DatabaseFactory.getConnection();
			PreparedStatement statement = connection.prepareStatement("SELECT row_version FROM phantom_profile_components WHERE profile_id=? AND component_type=?"))
		{
			statement.setLong(1, profileId);
			statement.setString(2, type);
			try (ResultSet result = statement.executeQuery())
			{
				PhantomAssertions.assertTrue(result.next(), "Linked component row is absent.");
				return result.getLong(1);
			}
		}
	}

	private static void recordLinkedTransition(PhantomTestContext context, String step, long profileId, RuntimeHarness runtime, String owner, String reason)
	{
		final var goal = runtime.goals().load(profileId).map(stored -> stored.goal()).orElse(null);
		final var background = runtime.transaction().load(profileId).state();
		final var materialization = runtime.materialization().find(profileId).orElse(null);
		context.record("m1.linked." + step, "profile=" + profileId + " owner=" + owner + " goal=" + (goal == null ? "absent" : goal.goalId() + "/" + goal.revision() + "/" + goal.status() + "/" + goal.goalType()) + " background=" + (background == null ? "absent" : background.state()) + " materialization=" + (materialization == null ? "absent/objectId=0" : materialization.state() + "/objectId=" + materialization.characterObjectId() + "/world=" + materialization.worldPresent()) + " reason=" + reason);
	}

	private void testRenewalWithoutGoalAndBackground(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 24).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final Snapshot complete = completeWindow(runtime, profileId, context.seed());
			deleteComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE);
			deleteComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final var invalid = new PhantomBackgroundCatchupState(Status.PENDING, complete.state().requestId(), context.seed(), FROM_MINUTE + 4, FROM_MINUTE + 8, FROM_MINUTE + 4, complete.state().planOrdinal() + 1, 0, complete.state().generation() + 1, complete.state().knowledgeGeneration(), complete.state().topologyGeneration(), 0, 0, "", complete.state().modelVersion(), complete.state().authorityHashes(), "");
			PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> store.renewCompletedUnplanned(profileId, complete, invalid), "Unplanned renewal reused a completed request ID.");
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Absent goal/background renewal failed: " + begun.reason());
			PhantomAssertions.assertEquals("catchup.renewal.goal_missing.background_missing.recovered", begun.reason(), "Missing goal/background recovery was not typed.");
			PhantomAssertions.assertEquals(Status.RUNNING, begun.snapshot().state().status(), "Rebuilt renewal did not enter RUNNING.");
			PhantomAssertions.assertEquals(FROM_MINUTE + 4, begun.snapshot().state().cursorEpochMinute(), "Rebuild advanced the historical cursor.");
			PhantomAssertions.assertTrue(!complete.state().requestId().equals(begun.snapshot().state().requestId()), "Renewal reused the completed request.");
			PhantomAssertions.assertEquals(begun.snapshot().state().requestId(), runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed()).snapshot().state().requestId(), "Rebuild did not retain the same new request.");
			PhantomAssertions.assertEquals(Status.COMPLETE, runtime.historical().advance(profileId, 4, 4).snapshot().state().status(), "Rebuilt history did not complete.");
			PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Historical baseline retained a Player.");
		}
	}

	private void testAmbiguousBaselineCleanup(PhantomTestContext context) throws Exception
	{
		final var managed = createManaged(context.seed() + 40);
		final long profileId = managed.profile().profileId();
		final int objectId = managed.profile().characterObjectId();
		final var ambiguous = _production.topology().findAnchor("population.route.human-fighter.c3").orElseThrow();
		moveCanonicalFixture(objectId, L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(ambiguous, 0).orElseThrow());
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final var rejected = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.RETRY, rejected.status(), "Ambiguous baseline weakened the production anchor guard.");
			PhantomAssertions.assertEquals("catchup.baseline.plan_or_persist_retry", rejected.reason(), "Ambiguous baseline lost its existing boundary.");
			PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Rejected baseline retained materialization ownership.");
			PhantomAssertions.assertEquals(null, PhantomIdentityLeaseRegistry.getInstance().getOwnerSnapshot(objectId), "Rejected baseline retained identity ownership.");
			PhantomAssertions.assertEquals(null, World.getInstance().findObject(objectId), "Rejected baseline retained a World object.");
			PhantomAssertions.assertFalse(org.l2jmobius.gameserver.taskmanagers.PlayerAutoSaveTaskManager.getInstance().containsObjectId(objectId), "Rejected baseline retained autosave ownership.");
			moveCanonicalFixture(objectId, new Position(0, managed.state().creationX(), managed.state().creationY(), managed.state().creationZ(), 0, ambiguous.id()));
			final var retried = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, retried.status(), "Unambiguous TEST retry inherited a retained baseline: " + retried.reason());
			PhantomAssertions.assertEquals(rejected.snapshot().state().requestId(), retried.snapshot().state().requestId(), "Baseline retry replaced the owned request.");
		}
	}

	private void testRenewalWithoutGoalWithBackground(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 30).profile().profileId();
		final var fault = new AtomicReference<FaultPoint>();
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (fault.compareAndSet(point, null)) { throw new IllegalStateException("Injected one-time baseline capture interruption."); }
		});
		try (RuntimeHarness runtime = openRuntime(profileId, transaction))
		{
			completeWindow(runtime, profileId, context.seed());
			PhantomBackgroundState before = runtime.transaction().load(profileId).state();
			if (before.state() == PhantomBackgroundState.State.DEAD)
			{
				final var goal = runtime.goals().load(profileId).orElseThrow().goal();
				final var recovery = runtime.background().recover(profileId, goal, PhantomActivityState.WARM);
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.SUCCESS, recovery.status(), "Goal-only fixture could not complete native death recovery: " + recovery.reason());
				before = runtime.transaction().load(profileId).state();
			}
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.READY, before.state(), "Goal-only fixture is not a safe READY baseline.");
			// Historical work can cross a level boundary; prove the ordinary native baseline before deleting its goal.
			PhantomAssertions.assertEquals(PhantomMaterializationService.ResultStatus.SUCCESS, runtime.materialization().materialize(profileId).status(), "Levelled READY baseline failed NORMAL admission: " + runtime.lifecycleFailure());
			PhantomAssertions.assertEquals(PhantomMaterializationService.ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "Levelled READY baseline failed owned store.");
			before = runtime.transaction().load(profileId).state();
			deleteComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE);
			fault.set(FaultPoint.BEFORE_OWNED_FINALIZE_COMMIT);
			final var interrupted = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.RETRY, interrupted.status(), "One-time baseline capture failure did not retain the same renewal.");
			PhantomAssertions.assertTrue(interrupted.reason().endsWith("catchup.baseline.store_retry"), "Interrupted baseline did not report the store boundary: " + interrupted.reason());
			context.record("m1.goalOnlyRetry", "reason=" + interrupted.reason() + " background=" + runtime.transaction().load(profileId).state().state() + " materialization=" + runtime.materialization().find(profileId) + " lifecycle=" + runtime.lifecycleFailure());
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Absent goal with canonical baseline did not rebuild: " + begun.reason());
			PhantomAssertions.assertEquals("catchup.ready", begun.reason(), "Retried goal-only recovery did not resume the same ready request.");
			final PhantomBackgroundState after = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(before.progress(), after.progress(), "Goal rebuild fabricated progression.");
			PhantomAssertions.assertEquals(before.inventory().canonicalHash(), after.inventory().canonicalHash(), "Goal rebuild changed canonical item counts.");
			PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Goal rebuild retained historical Player.");
			PhantomAssertions.assertEquals(Status.COMPLETE, runtime.historical().advance(profileId, 4, 4).snapshot().state().status(), "Goal-only renewal did not finish.");
		}
	}

	private void testRenewalWithoutGoalWithDeadBackground(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 31).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final Snapshot complete = completeWindow(runtime, profileId, context.seed());
			final var component = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
			final var before = runtime.transaction().load(profileId).state();
			final var vitals = before.vitals();
			final var deadVitals = new PhantomBackgroundState.Vitals(0, vitals.maximumHp(), vitals.currentMp(), vitals.maximumMp(), vitals.currentCp(), vitals.maximumCp());
			final var dead = before.after(before.progress(), deadVitals, before.position(), before.inventory(), before.autoGetSkills(), before.clock(), before.receipt());
			_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, component.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, new PhantomBackgroundStateCodec().encode(dead));
			deleteComponent(profileId, PhantomGoalStateStore.COMPONENT_TYPE);
			final var rejected = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.REPLAN_REQUIRED, rejected.status(), "Goal-free DEAD baseline entered an unbounded retry.");
			PhantomAssertions.assertEquals("catchup.renewal.background_state_invalid", rejected.reason(), "Unverifiable DEAD baseline was not typed.");
			PhantomAssertions.assertEquals(complete, runtime.historical().status(profileId).orElseThrow(), "Rejected DEAD baseline mutated completed history.");
		}
	}

	private void testRenewalWithoutBackground(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 25).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final Snapshot complete = completeWindow(runtime, profileId, context.seed());
			final var goal = runtime.goals().load(profileId).orElseThrow().goal();
			deleteComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Absent background renewal failed: " + begun.reason());
			PhantomAssertions.assertEquals("catchup.renewal.background_missing.recovered", begun.reason(), "Missing background recovery was not typed.");
			PhantomAssertions.assertEquals(complete.state().goalId(), begun.snapshot().state().goalId(), "Background rebuild replaced goal identity.");
			PhantomAssertions.assertEquals(goal, runtime.goals().load(profileId).orElseThrow().goal(), "Background rebuild changed the valid goal.");
			PhantomAssertions.assertEquals(Status.COMPLETE, runtime.historical().advance(profileId, 4, 4).snapshot().state().status(), "Background rebuild did not finish history.");
		}
	}

	private void testRenewalWithStaleGoal(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 26).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final Snapshot complete = completeWindow(runtime, profileId, context.seed());
			final var storedGoal = runtime.goals().load(profileId).orElseThrow();
			runtime.goals().replace(profileId, storedGoal.rowVersion(), storedGoal.goal().withStatus(PhantomGoalStatus.ACTIVE));
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Safe stale goal did not replan: " + begun.reason());
			PhantomAssertions.assertEquals("catchup.renewal.goal_mismatch.recovered", begun.reason(), "Safe stale goal recovery was not typed.");
			PhantomAssertions.assertEquals(complete.state().goalId(), begun.snapshot().state().goalId(), "Stale renewal replaced goal identity.");
			PhantomAssertions.assertEquals(Status.COMPLETE, runtime.historical().advance(profileId, 4, 4).snapshot().state().status(), "Replanned history did not complete.");
		}
	}

	private void testRenewalWithInvalidBackground(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 27).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final Snapshot complete = completeWindow(runtime, profileId, context.seed());
			final var component = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
			final var invalid = runtime.transaction().load(profileId).state().withState(PhantomBackgroundState.State.INCONSISTENT);
			_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, component.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, new PhantomBackgroundStateCodec().encode(invalid));
			final var rejected = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.REPLAN_REQUIRED, rejected.status(), "Inconsistent background was accepted.");
			PhantomAssertions.assertEquals("catchup.renewal.background_state_invalid", rejected.reason(), "Invalid background was not typed.");
			PhantomAssertions.assertEquals(complete, new PhantomBackgroundCatchupStore(_profiles, runtime.goals()).load(profileId).orElseThrow(), "Invalid background changed completed history.");
		}
	}

	private void testRenewalWithOrphanedMaterializedBackground(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 28).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			completeWindow(runtime, profileId, context.seed());
			final int objectId = _profiles.find(profileId).orElseThrow().characterObjectId();
			PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.SUCCESS, runtime.transaction().markMaterialized(profileId, objectId).status(), "TEST orphan fixture was not created.");
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Verified orphaned MATERIALIZED state was not recovered: " + begun.reason());
			PhantomAssertions.assertEquals("catchup.renewal.background_state_invalid.recovered", begun.reason(), "Orphaned state recovery was not typed.");
			PhantomAssertions.assertEquals(Status.COMPLETE, runtime.historical().advance(profileId, 4, 4).snapshot().state().status(), "Recovered orphan did not finish history.");
		}
	}

	private Snapshot completeWindow(RuntimeHarness runtime, long profileId, long seed)
	{
		PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, seed).status(), "Renewal fixture baseline failed.");
		final var complete = runtime.historical().advance(profileId, 4, 4);
		PhantomAssertions.assertEquals(Status.COMPLETE, complete.snapshot().state().status(), "Renewal fixture did not complete.");
		return complete.snapshot();
	}

	private void deleteComponent(long profileId, String componentType)
	{
		final var component = _profiles.findComponent(profileId, componentType).orElseThrow();
		_profiles.deleteComponent(profileId, componentType, component.rowVersion());
	}

	private void testRecoverableFailure(PhantomTestContext context, String reason) throws Exception
	{
		final long profileId = createManaged(context.seed() + reason.hashCode()).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Recovery baseline failed.");
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Recovery prefix failed.");
			final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot prefix = store.load(profileId).orElseThrow();
			final byte[] canonical = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			final Snapshot failed = store.replace(profileId, prefix, prefix.state().failed(reason));
			final var result = runtime.historical().advance(profileId, 1, 1);
			if (reason.endsWith("unknown"))
			{
				PhantomAssertions.assertEquals(ResultStatusCode.REPLAN_REQUIRED, result.status(), "Unknown authority failure became successful.");
				PhantomAssertions.assertEquals(failed, result.snapshot(), "Unknown failure changed history ownership.");
				PhantomAssertions.assertTrue(Arrays.equals(canonical, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Unknown failure changed canonical character facts.");
				final Hashes currentHashes = prefix.state().authorityHashes();
				final Hashes staleHashes = new Hashes("old-" + currentHashes.knowledge(), currentHashes.topology(), currentHashes.progression(), currentHashes.commerce());
				final Snapshot staleUnknown = store.replace(profileId, failed, copyWithHashes(failed.state(), staleHashes));
				final var staleResult = runtime.historical().advance(profileId, 1, 1);
				PhantomAssertions.assertEquals(ResultStatusCode.REPLAN_REQUIRED, staleResult.status(), "Stale generation erased an unknown failure.");
				PhantomAssertions.assertEquals(staleUnknown, staleResult.snapshot(), "Unknown failure changed history ownership during stale-generation recovery.");
				return;
			}
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, result.status(), "Recoverable durable failure remained terminal: " + reason + ":" + result.reason());
			PhantomAssertions.assertEquals(prefix.state().requestId(), result.snapshot().state().requestId(), "Recovery recreated the history request.");
			PhantomAssertions.assertEquals(prefix.state().cursorEpochMinute() + 1, result.snapshot().state().cursorEpochMinute(), "Recovery replayed or skipped a minute.");
			PhantomAssertions.assertEquals(prefix.state().intervalOrdinal() + 1, result.snapshot().state().intervalOrdinal(), "Recovery reset the interval ordinal.");
			PhantomAssertions.assertEquals(prefix.state().generation(), result.snapshot().state().generation(), "Recovery replaced cursor ownership.");
		}
	}

	private void testNoRouteHistoricalIdle(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 18).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 3, context.seed()).status(), "Idle baseline failed.");
			final var state = runtime.transaction().load(profileId).state();
			final var topology = isolatedTopology(state.position().committedAnchorId());
			final var planner = new PhantomHistoricalBackgroundPlanner(_production.knowledge(), topology, _production.authority());
			final var historical = new PhantomHistoricalBackgroundService(_profiles, runtime.goals(), planner, runtime.background(), runtime.materialization());
			final var store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot prefix = store.load(profileId).orElseThrow();
			store.replace(profileId, prefix, prefix.state().failed("planner.target_or_route.absent"));
			final var result = historical.advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, result.status(), "No-route historical time remained permanently fenced: " + result.reason());
			final var after = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(state.progress(), after.progress(), "Idle granted experience or SP.");
			PhantomAssertions.assertEquals(state.vitals(), after.vitals(), "Idle changed vitals.");
			PhantomAssertions.assertEquals(state.inventory(), after.inventory(), "Idle changed inventory or adena.");
			PhantomAssertions.assertEquals(state.position(), after.position(), "Idle moved the character.");
			PhantomAssertions.assertEquals(state.clock(), after.clock(), "Idle consumed RNG or combat time.");
			PhantomAssertions.assertEquals(prefix.state().requestId(), result.snapshot().state().requestId(), "Idle recreated history.");
			PhantomAssertions.assertEquals(FROM_MINUTE + 1, result.snapshot().state().cursorEpochMinute(), "Idle did not advance exactly one minute.");
			final var idleGoal = runtime.goals().load(profileId).orElseThrow().goal();
			final var committed = result.snapshot().state();
			final var identity = new HistoricalIdentity(committed.requestId(), committed.generation(), committed.intervalOrdinal() - 1, committed.cursorEpochMinute() - 1, committed.cursorEpochMinute(), committed.planIdentity());
			final var key = new PhantomBackgroundOperationKey(profileId, state.identity().characterObjectId(), idleGoal.goalId(), idleGoal.revision(), 0, 0, ActionKind.HISTORICAL_IDLE, 0, state.position().committedAnchorId(), PhantomBackgroundState.MODEL_VERSION, committed.authorityHashes(), null, identity);
			PhantomAssertions.assertEquals(key.digest(), after.receipt().operationKey(), "Idle receipt lost its distinct replay identity.");
			final var beforeIdle = prefix.state().withPlan(idleGoal.goalId(), idleGoal.revision(), committed.planOrdinal(), committed.planIdentity(), committed.knowledgeGeneration(), committed.topologyGeneration(), committed.authorityHashes());
			final var replay = runtime.transaction().verifyCommittedHistoricalReplay(profileId, state.identity().characterObjectId(), idleGoal, key, new PhantomBackgroundTransaction.CatchupMutation(beforeIdle, result.snapshot().rowVersion() - 1, committed));
			PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.IDEMPOTENT, replay.status(), "Historical idle replay was not idempotent.");
			PhantomAssertions.assertEquals(after, replay.state(), "Idle replay changed canonical character facts.");
			PhantomAssertions.assertEquals(result.snapshot(), store.load(profileId).orElseThrow(), "Idle replay changed catch-up ownership.");
		}
	}

	private org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery isolatedTopology(String anchorId)
	{
		final var source = _production.topology().snapshot();
		final var backend = new org.l2jmobius.gameserver.phantoms.topology.L2jTopologyValidationBackend();
		final var snapshot = org.l2jmobius.gameserver.phantoms.topology.PhantomTopologySnapshot.create(1, "test-isolated-history", 1, source.generation(), source.nodes(), List.of(_production.topology().findAnchor(anchorId).orElseThrow()), List.of(), backend, org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPolicy.productionDefaults());
		return new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery(snapshot, backend, new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyMetrics());
	}

	private void testPlannerLowerTier(PhantomTestContext context) throws Exception
	{
		final long profileId = createManaged(context.seed() + 19).profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 16, context.seed()).status(), "Tier baseline failed.");
			final var goal = runtime.goals().load(profileId).orElseThrow().goal();
			final var spec = PhantomBackgroundGoalSpec.parse(goal);
			for (int step = 0; step < 15 && !runtime.transaction().load(profileId).state().position().committedAnchorId().equals(spec.anchorId()); step++)
			{
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Tier fixture travel failed.");
			}
			final var state = runtime.transaction().load(profileId).state();
			final var planner = new PhantomHistoricalBackgroundPlanner(_production.knowledge(), isolatedTopology(spec.anchorId()), _production.authority());
			final int targetLevel = _production.knowledge().findNpc(spec.npcId()).orElseThrow().level();
			for (int difference : List.of(0, 5, 10))
			{
				final var progress = new PhantomBackgroundState.Progress(targetLevel + difference, state.progress().experience(), state.progress().skillPoints(), state.progress().experienceBeforeDeath());
				final var projected = state.after(progress, state.vitals(), state.position(), state.inventory(), state.autoGetSkills(), state.clock(), state.receipt());
				final var result = planner.replan(profileId, projected, goal, context.seed(), 1);
				PhantomAssertions.assertTrue(result.ready(), "Reachable lower-tier target was excluded: L-" + difference);
				PhantomAssertions.assertEquals(spec.anchorId(), result.spec().anchorId(), "Isolated tier selected a target outside the only authoritative anchor.");
				PhantomAssertions.assertTrue(planner.remainsSuitable(projected, result.goal()), "Lower-tier target was immediately considered unsuitable.");
			}
			final var excluded = planner.replan(profileId, state, goal, context.seed(), 1, Set.of(spec.npcId() + "@" + spec.anchorId()), Set.of());
			PhantomAssertions.assertTrue(!excluded.ready() || (excluded.spec().npcId() != spec.npcId()) || !excluded.spec().anchorId().equals(spec.anchorId()), "Target-specific exclusion selected the excluded NPC and anchor.");
		}
	}

	private void testCompleteStaleAuthorityRenewsNextDue(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 13);
		final long profileId = managed.profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "First durable window did not begin.");
			final var first = runtime.historical().advance(profileId, 4, 4);
			PhantomAssertions.assertEquals(Status.COMPLETE, first.snapshot().state().status(), "First durable window did not complete.");
			final PhantomBackgroundCatchupStore store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot complete = store.load(profileId).orElseThrow();
			final Hashes current = runtime.planner().generation().authorityHashes();
			final Hashes stale = new Hashes("old-" + current.knowledge(), current.topology(), current.progression(), current.commerce());
			store.replace(profileId, complete, copyWithHashes(complete.state(), stale));
			final var renewed = runtime.historical().begin(profileId, FROM_MINUTE + 4, FROM_MINUTE + 8, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, renewed.status(), "Completed stale authority blocked the next ecology due: " + renewed.reason());
			PhantomAssertions.assertEquals(Status.RUNNING, renewed.snapshot().state().status(), "Renewed due did not enter RUNNING.");
			PhantomAssertions.assertEquals(FROM_MINUTE + 4, renewed.snapshot().state().cursorEpochMinute(), "Renewal replayed or skipped completed time.");
			PhantomAssertions.assertEquals(current, renewed.snapshot().state().authorityHashes(), "Renewal kept stale authority hashes.");
			PhantomAssertions.assertEquals(complete.state().goalId(), renewed.snapshot().state().goalId(), "Renewal replaced the durable goal identity.");
			PhantomAssertions.assertEquals(complete.state().goalRevision() + 1, renewed.snapshot().state().goalRevision(), "Renewal did not atomically advance the goal revision.");
		}
	}

	private void testD2PaidGatekeeperAtomicReplay(PhantomTestContext context) throws Exception
	{
		ManagedSnapshot dwarf = null;
		for (int attempt = 0; (attempt < 32) && (dwarf == null); attempt++)
		{
			final ManagedSnapshot candidate = createManaged(context.seed() + 200 + attempt);
			if (candidate.state().classId() == 53)
			{
				dwarf = candidate;
			}
		}
		PhantomAssertions.assertTrue(dwarf != null, "Paid D2 fixture did not create a managed Dwarf.");
		final long profileId = dwarf.profile().profileId();
		final int characterId = dwarf.profile().characterObjectId();
		final var travel = PhantomNormalGatekeeperTravel.load(Path.of("data/phantoms/travel/high-five-normal-gk.xml"), _production.topology());
		final var paidLeg = travel.legs().stream().filter(leg -> leg.transitionId().equals("transition.e904d3aed33a9cecd852c15c")).findFirst().orElseThrow();
		final var source = _production.topology().findAnchor(paidLeg.fromAnchorId()).orElseThrow();
		final var sourcePosition = L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(source, 0).orElseThrow();
		final int adenaObjectId = IdManager.getInstance().getNextId();
		try (Connection connection = DatabaseFactory.getConnection(); PreparedStatement character = connection.prepareStatement("UPDATE characters SET level=?,exp=?,expBeforeDeath=0,x=?,y=?,z=?,heading=? WHERE charId=?"); PreparedStatement item = connection.prepareStatement("INSERT INTO items (owner_id,item_id,count,loc,loc_data,enchant_level,object_id,custom_type1,custom_type2,mana_left,time) VALUES (?,57,12000,'INVENTORY',0,0,?,0,0,-1,-1)"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Paid D2 fixture touched a non-test database.");
			character.setInt(1, 24);
			character.setLong(2, ExperienceData.getInstance().getExpForLevel(24));
			character.setInt(3, sourcePosition.x());
			character.setInt(4, sourcePosition.y());
			character.setInt(5, sourcePosition.z());
			character.setInt(6, sourcePosition.heading());
			character.setInt(7, characterId);
			PhantomAssertions.assertEquals(1, character.executeUpdate(), "Paid D2 fixture character is absent.");
			item.setInt(1, characterId);
			item.setInt(2, adenaObjectId);
			PhantomAssertions.assertEquals(1, item.executeUpdate(), "Paid D2 Adena fixture was not inserted.");
		}
		final var authority = new L2jPhantomBackgroundAuthority(_production::knowledge, _production::topology, _production::progression, _production::commerce, travel);
		final AtomicReference<FaultPoint> fault = new AtomicReference<>();
		final var transaction = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (fault.compareAndSet(point, null))
			{
				throw new IllegalStateException("d2.paid." + point.name().toLowerCase());
			}
		});
		try (RuntimeHarness runtime = openRuntime(profileId, transaction, authority))
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 12, 0);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Paid D2 Dwarf baseline failed: " + begun.reason());
			final var goal = runtime.goals().load(profileId).orElseThrow().goal();
			PhantomAssertions.assertEquals(paidLeg.toAnchorId(), PhantomBackgroundGoalSpec.parse(goal).anchorId(), "Paid D2 planner did not select the e904 witness.");
			final var atSource = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(paidLeg.fromAnchorId(), atSource.position().committedAnchorId(), "Paid D2 fixture did not reach factual GK source.");
			final var paidSkills = authority.autoGetSkills(atSource.identity(), 41);
			final var paidState = atSource.after(new PhantomBackgroundState.Progress(41, ExperienceData.getInstance().getExpForLevel(41), atSource.progress().skillPoints(), atSource.progress().experienceBeforeDeath()), atSource.vitals(), atSource.position(), atSource.inventory(), paidSkills, atSource.clock(), atSource.receipt());
			try (Connection connection = DatabaseFactory.getConnection(); PreparedStatement statement = connection.prepareStatement("UPDATE characters SET level=41,exp=? WHERE charId=?"); PreparedStatement skill = connection.prepareStatement("INSERT INTO character_skills (charId,skill_id,skill_level,class_index) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE skill_level=VALUES(skill_level)"))
			{
				PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Paid D2 level fixture touched a non-test database.");
				statement.setLong(1, paidState.progress().experience());
				statement.setInt(2, characterId);
				PhantomAssertions.assertEquals(1, statement.executeUpdate(), "Paid D2 fixture level did not update.");
				for (var entry : paidSkills)
				{
					skill.setInt(1, characterId);
					skill.setInt(2, entry.skillId());
					skill.setInt(3, entry.skillLevel());
					skill.setInt(4, atSource.identity().classIndex());
					skill.addBatch();
				}
				skill.executeBatch();
			}
			final var component = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
			_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, component.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, new PhantomBackgroundStateCodec().encode(paidState));
			PhantomAssertions.assertEquals(12000L, runtime.transaction().load(profileId).state().inventory().itemCount(57), "Paid D2 baseline did not track Adena.");
			final PhantomBackgroundCatchupStore catchupStore = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			for (int interval = 0; interval < 3; interval++)
			{
				final var current = catchupStore.load(profileId).orElseThrow();
				final var state = runtime.transaction().load(profileId).state();
				if (state.clock().residualTravelMillis() > 0 && state.clock().residualTravelMillis() <= PhantomBackgroundService.FARM_TRAVEL_BUDGET_MILLIS)
				{
					break;
				}
				final var partial = runtime.background().advanceHistorical(profileId, goal, current, current.state().advanceTo(current.state().cursorEpochMinute() + 1));
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.SUCCESS, partial.status(), "Paid D2 partial GK interval failed: " + partial.reason());
				PhantomAssertions.assertEquals(12000L, runtime.transaction().load(profileId).state().inventory().itemCount(57), "Partial paid GK charged early.");
			}
			final var expected = catchupStore.load(profileId).orElseThrow();
			final var next = expected.state().advanceTo(expected.state().cursorEpochMinute() + 1);
			final byte[] beforeState = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			final byte[] beforeCursor = componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
			fault.set(FaultPoint.AFTER_CATCHUP_STATE_WRITE);
			final var failed = runtime.background().advanceHistorical(profileId, goal, expected, next);
			PhantomAssertions.assertFalse(failed.status() == PhantomBackgroundService.OperationStatus.SUCCESS, "Pre-commit paid GK fault reported success.");
			PhantomAssertions.assertTrue(Arrays.equals(beforeState, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)) && Arrays.equals(beforeCursor, componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE)), "Pre-commit paid GK fault changed state or cursor.");
			fault.set(FaultPoint.AFTER_OPERATION_COMMIT);
			final var completed = runtime.background().advanceHistorical(profileId, goal, expected, next);
			PhantomAssertions.assertTrue((completed.status() == PhantomBackgroundService.OperationStatus.SUCCESS) || (completed.status() == PhantomBackgroundService.OperationStatus.IDEMPOTENT), "Ambiguous paid GK completion did not reconcile: " + completed.reason());
			final var after = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(0L, after.inventory().itemCount(57), "Paid GK did not debit exact Adena once.");
			PhantomAssertions.assertEquals(paidLeg.toAnchorId(), after.position().committedAnchorId(), "Paid GK did not commit factual destination.");
			PhantomAssertions.assertEquals(next.cursorEpochMinute(), catchupStore.load(profileId).orElseThrow().state().cursorEpochMinute(), "Paid GK cursor was not atomic with item and move.");
			PhantomAssertions.assertFalse(after.receipt().operationKey().isBlank(), "Paid GK did not persist a receipt.");
			final byte[] afterState = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			final byte[] afterCursor = componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
			final var duplicate = runtime.background().advanceHistorical(profileId, goal, expected, next);
			PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, duplicate.status(), "Paid GK replay was not idempotent.");
			PhantomAssertions.assertTrue(Arrays.equals(afterState, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)) && Arrays.equals(afterCursor, componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE)), "Paid GK replay changed state or cursor.");
			context.record("d2.paid.beforeAdena", 12000);
			context.record("d2.paid.afterAdena", after.inventory().itemCount(57));
			context.record("d2.paid.beforeAnchor", paidLeg.fromAnchorId());
			context.record("d2.paid.afterAnchor", after.position().committedAnchorId());
			context.record("d2.paid.beforeCursor", expected.state().cursorEpochMinute());
			context.record("d2.paid.afterCursor", next.cursorEpochMinute());
			context.record("d2.paid.receipt", after.receipt().operationKey());
		}
	}

	private void testD2ManagedDwarfNormalGatekeeper(PhantomTestContext context) throws Exception
	{
		ManagedSnapshot dwarf = null;
		for (int attempt = 0; (attempt < 32) && (dwarf == null); attempt++)
		{
			final ManagedSnapshot candidate = createManaged(context.seed() + 100 + attempt);
			if (candidate.state().classId() == 53)
			{
				dwarf = candidate;
			}
		}
		PhantomAssertions.assertTrue(dwarf != null, "Guarded population fixture did not create a Dwarf class.");
		final long profileId = dwarf.profile().profileId();
		final int characterId = dwarf.profile().characterObjectId();
		final var ingress = _production.topology().findAnchor("population.ingress.dwarf.01").orElseThrow();
		final var ingressPosition = L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(ingress, 0).orElseThrow();
		try (Connection connection = DatabaseFactory.getConnection(); PreparedStatement statement = connection.prepareStatement("UPDATE characters SET level=?,exp=?,expBeforeDeath=0,x=?,y=?,z=?,heading=? WHERE charId=?"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "D2 Dwarf fixture touched a non-test database.");
			statement.setInt(1, 12);
			statement.setLong(2, ExperienceData.getInstance().getExpForLevel(12));
			statement.setInt(3, ingressPosition.x());
			statement.setInt(4, ingressPosition.y());
			statement.setInt(5, ingressPosition.z());
			statement.setInt(6, ingressPosition.heading());
			statement.setInt(7, characterId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "D2 Dwarf fixture character is absent.");
		}
		final var travel = PhantomNormalGatekeeperTravel.load(Path.of("data/phantoms/travel/high-five-normal-gk.xml"), _production.topology());
		final var authority = new L2jPhantomBackgroundAuthority(_production::knowledge, _production::topology, _production::progression, _production::commerce, travel);
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction(), authority))
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 8, 0);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "D2 Dwarf historical baseline failed: " + begun.reason());
			final var goal = runtime.goals().load(profileId).orElseThrow().goal();
			final var spec = PhantomBackgroundGoalSpec.parse(goal);
			PhantomAssertions.assertTrue(authority.travelQuery(_production.topology()).route(ingress.id(), spec.anchorId()).orElseThrow().stream().anyMatch(step -> step.id().startsWith("leg.")), "Managed Dwarf planner did not select factual GK travel.");
			boolean arrived = false;
			for (int interval = 0; interval < 8; interval++)
			{
				final var before = runtime.transaction().load(profileId).state();
				final var cursorBefore = runtime.historical().status(profileId).orElseThrow().state().cursorEpochMinute();
				final var advanced = runtime.historical().advance(profileId, 1, 1);
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, advanced.status(), "D2 managed GK interval failed: " + advanced.reason());
				final var after = runtime.transaction().load(profileId).state();
				if (after.receipt().operationKey().isBlank() || !after.position().committedAnchorId().equals(spec.anchorId()))
				{
					continue;
				}
				PhantomAssertions.assertEquals(before.inventory().itemCount(57), after.inventory().itemCount(57), "Free Dwarf NORMAL GK charged Adena.");
				PhantomAssertions.assertEquals(cursorBefore + 1, advanced.snapshot().state().cursorEpochMinute(), "GK completion did not commit cursor with position.");
				PhantomAssertions.assertFalse(before.position().equals(after.position()), "GK completion did not commit destination position.");
				context.record("d2.managed.profileId", profileId);
				context.record("d2.managed.beforeAdena", before.inventory().itemCount(57));
				context.record("d2.managed.afterAdena", after.inventory().itemCount(57));
				context.record("d2.managed.beforeAnchor", before.position().committedAnchorId());
				context.record("d2.managed.afterAnchor", after.position().committedAnchorId());
				context.record("d2.managed.beforeCursor", cursorBefore);
				context.record("d2.managed.afterCursor", advanced.snapshot().state().cursorEpochMinute());
				context.record("d2.managed.receipt", after.receipt().operationKey());
				arrived = true;
				break;
			}
			PhantomAssertions.assertTrue(arrived, "Managed Dwarf did not complete factual NORMAL GK within bounded historical intervals.");
			while (runtime.historical().status(profileId).orElseThrow().state().status() != Status.COMPLETE)
			{
				final var advanced = runtime.historical().advance(profileId, 1, 1);
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, advanced.status(), "D2 managed Dwarf catch-up did not complete: " + advanced.reason());
			}
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(profileId).status(), "D2 managed Dwarf failed canonical materialization parity.");
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "D2 managed Dwarf failed dematerialization parity.");
		}
	}
	private void testCodecAndIdentity(PhantomTestContext context)
	{
		final var generation = new PhantomHistoricalBackgroundPlanner(_production.knowledge(), _production.topology(), _production.authority()).generation();
		final String requestId = "a".repeat(64);
		final String planIdentity = "b".repeat(64);
		final PhantomBackgroundCatchupState pending = new PhantomBackgroundCatchupState(Status.PENDING, requestId, SEED, FROM_MINUTE, FROM_MINUTE + 2, FROM_MINUTE, 0, 0, 1, generation.knowledgeGeneration(), generation.topologyGeneration(), 0, 0, "", PhantomBackgroundState.MODEL_VERSION, generation.authorityHashes(), "");
		final PhantomBackgroundCatchupState running = pending.withPlan(101, 0, 0, planIdentity, generation.knowledgeGeneration(), generation.topologyGeneration()).running();
		final PhantomBackgroundCatchupState complete = running.advanceTo(FROM_MINUTE + 1).advanceTo(FROM_MINUTE + 2);
		final PhantomBackgroundCatchupStateCodec codec = new PhantomBackgroundCatchupStateCodec();
		PhantomAssertions.assertEquals(complete, codec.decode(codec.encode(complete)), "background.catchup v1 codec changed state.");
		final byte[] trailing = Arrays.copyOf(codec.encode(complete), codec.encode(complete).length + 1);
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> codec.decode(trailing), "Catch-up codec accepted trailing bytes.");
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> running.advanceTo(running.cursorEpochMinute()), "Catch-up cursor accepted a non-positive interval.");

		final PhantomBackgroundOperationKey live = new PhantomBackgroundOperationKey(1, 2, 101, 0, 1, 1, ActionKind.FARM, 10, "farm.anchor", PhantomBackgroundState.MODEL_VERSION, generation.authorityHashes());
		final HistoricalIdentity historical = new HistoricalIdentity(requestId, 1, 0, FROM_MINUTE, FROM_MINUTE + 1, planIdentity);
		final PhantomBackgroundOperationKey catchup = new PhantomBackgroundOperationKey(1, 2, 101, 0, 0, 0, ActionKind.HISTORICAL_FARM, 10, "farm.anchor", PhantomBackgroundState.MODEL_VERSION, generation.authorityHashes(), null, historical);
		PhantomAssertions.assertFalse(live.digest().equals(catchup.digest()), "Live and historical operation identities collided.");
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> new PhantomBackgroundOperationKey(1, 2, 101, 0, 0, 0, ActionKind.FARM, 10, "farm.anchor", PhantomBackgroundState.MODEL_VERSION, generation.authorityHashes(), null, historical), "Historical identity was accepted by a live action kind.");
		context.record("goal033a.catchupCodecBytes", codec.encode(complete).length);
		context.record("goal033a.historicalOperationDigest", catchup.digest());
	}

	private void testPlannerBaselineAndFences(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed());
		try (RuntimeHarness runtime = openRuntime(managed.profile().profileId(), new PhantomBackgroundTransaction()))
		{
			final long profileId = managed.profile().profileId();
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(profileId).status(), "Ordinary materialization preflight failed before catch-up claim.");
			PhantomAssertions.assertEquals(ResultStatusCode.NORMAL_MATERIALIZED, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Catch-up began while the profile was normally materialized.");
			try (var action = runtime.materialization().tryAcquireAction(profileId).orElseThrow())
			{
				final var directPlan = runtime.planner().planInitial(profileId, action.player(), context.seed(), 0);
				PhantomAssertions.assertTrue(directPlan.ready(), "Direct canonical planner failed before baseline persist: " + directPlan.reasonKey());
			}
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "Ordinary preflight dematerialization failed.");

			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Canonical historical baseline did not initialize: " + begun.reason());
			PhantomAssertions.assertEquals(Status.RUNNING, begun.snapshot().state().status(), "Initialized catch-up did not enter RUNNING.");
			PhantomAssertions.assertTrue(runtime.materialization().find(profileId).isEmpty(), "Historical baseline left a runtime Player materialized.");
			final PhantomBackgroundState baseline = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertTrue((baseline.state() == PhantomBackgroundState.State.READY) || (baseline.state() == PhantomBackgroundState.State.DEAD), "afterStore did not capture a canonical READY/DEAD baseline.");
			final PhantomGoal goal = runtime.goals().load(profileId).orElseThrow().goal();
			final PhantomBackgroundGoalSpec spec = PhantomBackgroundGoalSpec.parse(goal);
			PhantomAssertions.assertEquals(PhantomGoalStatus.ACTIVE, goal.status(), "Planner did not persist an ACTIVE farm.background goal.");
			assertPlannerEvidence(baseline, spec);
			observeGeneratedPlannerRoute(baseline, runtime.planner(), context);

			final var replanned = runtime.planner().replan(profileId, baseline, goal, context.seed(), 1);
			final var restartedPlan = runtime.planner().replan(profileId, baseline, goal, context.seed(), 1);
			PhantomAssertions.assertTrue(replanned.ready(), "Own-state replan did not find current real data: " + replanned.reasonKey());
			PhantomAssertions.assertEquals(replanned, restartedPlan, "Planner result changed across a deterministic restart.");
			PhantomAssertions.assertEquals(goal.goalId(), replanned.goal().goalId(), "Replan replaced the durable goal identity.");
			PhantomAssertions.assertEquals(goal.revision() + 1, replanned.goal().revision(), "Replan did not advance the goal revision once.");

			PhantomAssertions.assertFalse(runtime.historical().permitsNormalOperation(profileId), "PENDING/RUNNING catch-up admitted normal Decision work.");
			PhantomAssertions.assertEquals(ResultStatus.CATCHUP_FENCED, runtime.materialization().materialize(profileId).status(), "RUNNING catch-up admitted NORMAL materialization.");
			PhantomAssertions.assertEquals(ResultStatus.CATCHUP_FENCED, runtime.materialization().materialize(profileId, MaterializationPurpose.HISTORICAL_BASELINE, "0".repeat(64)).status(), "Historical maintenance accepted the wrong owner claim.");

			final var advanced = runtime.historical().advance(profileId, 4, 4);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, advanced.status(), "Bounded historical intervals did not complete: " + advanced.reason());
			PhantomAssertions.assertEquals(4, advanced.advancedIntervals(), "Catch-up did not execute exactly one interval per simulated minute.");
			PhantomAssertions.assertEquals(Status.COMPLETE, advanced.snapshot().state().status(), "Catch-up did not stop exactly at its target cursor.");
			PhantomAssertions.assertTrue(runtime.historical().permitsNormalOperation(profileId), "COMPLETE catch-up did not reopen normal Decision work.");
			PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.SUCCESS, runtime.transaction().reconcileVerifyPending(profileId, baseline.identity().characterObjectId()).status(), "COMPLETE catch-up left an unreconciled canonical Background state.");
			if (runtime.transaction().load(profileId).state().state() == PhantomBackgroundState.State.DEAD)
			{
				final var recovery = runtime.background().recover(profileId, runtime.goals().load(profileId).orElseThrow().goal(), PhantomActivityState.WARM);
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.SUCCESS, recovery.status(), "Post-catch-up native death recovery failed: " + recovery.reason());
			}
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(profileId).status(), "COMPLETE catch-up did not reopen NORMAL materialization.");
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "Post-catch-up ordinary dematerialization failed.");
			context.record("goal033a.selectedNpcId", spec.npcId());
			context.record("goal033a.selectedFarmAnchor", spec.anchorId());
			context.record("goal033a.initialIngressAnchor", baseline.position().committedAnchorId());
		}
	}

	protected void testGeneratedRoute(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed());
		try (RuntimeHarness runtime = openRuntime(managed.profile().profileId(), new PhantomBackgroundTransaction()))
		{
			final long profileId = managed.profile().profileId();
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().materialize(profileId).status(), "Generated route preflight materialization failed.");
			PhantomAssertions.assertEquals(ResultStatus.SUCCESS, runtime.materialization().dematerialize(profileId).status(), "Generated route preflight dematerialization failed.");
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Generated route canonical baseline failed: " + begun.reason());
			observeGeneratedPlannerRoute(runtime.transaction().load(profileId).state(), runtime.planner(), context);
		}
	}
	private void testAtomicFaultReplayAndRestart(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 1);
		final long profileId = managed.profile().profileId();
		final AtomicReference<FaultPoint> fault = new AtomicReference<>();
		final PhantomBackgroundTransaction faulting = new PhantomBackgroundTransaction(DatabaseFactory::getConnection, ObjectIdAllocator.production(), point ->
		{
			if (fault.compareAndSet(point, null))
			{
				throw new IllegalStateException("goal033a." + point.name().toLowerCase());
			}
		});
		RuntimeHarness runtime = openRuntime(profileId, faulting);
		try
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Atomic fixture baseline failed: " + begun.reason());
			final PhantomBackgroundCatchupStore catchupStore = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot initialCatchup = catchupStore.load(profileId).orElseThrow();
			final var initialGoal = runtime.goals().load(profileId).orElseThrow();
			final PhantomBackgroundState initialBackground = runtime.transaction().load(profileId).state();
			boolean branchSwitchPlanSelected = false;
			branchSwitchSearch:
			for (var departureAnchor : _production.topology().snapshot().anchorById().values().stream().sorted(Comparator.comparing(value -> value.id())).toList())
			{
				final Position departurePosition = L2jPhantomBackgroundAuthority.canonicalCommittedAnchorPosition(departureAnchor, initialBackground.position().heading()).orElse(null);
				if (departurePosition == null)
				{
					continue;
				}
				final Clock initialClock = initialBackground.clock();
				final PhantomBackgroundState oneIntervalTravel = copyWithPositionAndClock(initialBackground, departurePosition, new Clock(initialClock.rngState(), 1, initialClock.residualEncounterMillis()));
				for (long planOrdinal = 1; planOrdinal <= 64; planOrdinal++)
				{
					final var candidate = runtime.planner().replan(profileId, oneIntervalTravel, initialGoal.goal(), context.seed(), planOrdinal);
					if (!candidate.ready() || (candidate.routeEdgeIds().size() != 1))
					{
						continue;
					}
					final var travel = _production.authority().advanceTravel(oneIntervalTravel, candidate.spec(), PhantomBackgroundService.FARM_TRAVEL_BUDGET_MILLIS);
					if (!oneIntervalTravel.position().committedAnchorId().equals(candidate.spec().anchorId()) && travel.mutated() && travel.position().committedAnchorId().equals(candidate.spec().anchorId()))
					{
						final PhantomBackgroundCatchupState replanned = initialCatchup.state().withPlan(candidate.goal().goalId(), candidate.goal().revision(), planOrdinal, candidate.planIdentity(), candidate.generation().knowledgeGeneration(), candidate.generation().topologyGeneration());
						catchupStore.replacePlan(profileId, initialCatchup, replanned, initialGoal, candidate.goal());
						moveCanonicalFixture(oneIntervalTravel.identity().characterObjectId(), departurePosition);
						final var backgroundComponent = _profiles.findComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE).orElseThrow();
						_profiles.updateComponent(profileId, PhantomBackgroundState.COMPONENT_TYPE, backgroundComponent.rowVersion(), PhantomBackgroundState.SCHEMA_VERSION, new PhantomBackgroundStateCodec().encode(oneIntervalTravel));
						branchSwitchPlanSelected = true;
						break branchSwitchSearch;
					}
				}
			}
			PhantomAssertions.assertTrue(branchSwitchPlanSelected, "Atomic replay fixture found no one-interval travel-to-farm branch switch.");
			final byte[] catchupBeforeFault = componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
			final byte[] backgroundBeforeFault = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);

			fault.set(FaultPoint.AFTER_CATCHUP_STATE_WRITE);
			final var rolledBack = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertFalse(rolledBack.successful(), "Pre-commit catch-up fault was reported as success.");
			final byte[] catchupAfterFault = componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
			PhantomAssertions.assertTrue(Arrays.equals(catchupBeforeFault, catchupAfterFault), "Pre-commit failure changed catch-up state. before=" + new PhantomBackgroundCatchupStateCodec().decode(catchupBeforeFault) + ", after=" + new PhantomBackgroundCatchupStateCodec().decode(catchupAfterFault));
			PhantomAssertions.assertTrue(Arrays.equals(backgroundBeforeFault, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Pre-commit failure changed canonical Background/player state.");

			final Snapshot expected = catchupStore.load(profileId).orElseThrow();
			final PhantomBackgroundCatchupState next = expected.state().advanceTo(expected.state().cursorEpochMinute() + 1);
			final PhantomGoal goal = runtime.goals().load(profileId).orElseThrow().goal();
			fault.set(FaultPoint.AFTER_OPERATION_COMMIT);
			final var ambiguous = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, ambiguous.status(), "Committed ambiguous outcome was not reconciled: " + ambiguous.reason());
			PhantomAssertions.assertEquals(expected.state().cursorEpochMinute() + 1, ambiguous.snapshot().state().cursorEpochMinute(), "Ambiguous outcome did not observe exactly one cursor advance.");
			final byte[] catchupAfterCommit = componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE);
			final byte[] backgroundAfterCommit = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);

			final var duplicate = runtime.background().advanceHistorical(profileId, goal, expected, next);
			PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.IDEMPOTENT, duplicate.status(), "Duplicate historical identity was not idempotent: " + duplicate.reason());
			PhantomAssertions.assertTrue(Arrays.equals(catchupAfterCommit, componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE)), "Duplicate operation advanced the cursor twice.");
			PhantomAssertions.assertTrue(Arrays.equals(backgroundAfterCommit, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Duplicate operation changed EXP/items/resources twice.");

			runtime.close();
			runtime = openRuntime(profileId, new PhantomBackgroundTransaction());
			PhantomAssertions.assertTrue(Arrays.equals(catchupAfterCommit, componentPayload(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE)), "Restart changed the durable catch-up state.");
			PhantomAssertions.assertTrue(Arrays.equals(backgroundAfterCommit, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Restart changed the canonical Background state.");
			PhantomAssertions.assertEquals(goal, runtime.goals().load(profileId).orElseThrow().goal(), "Restart changed the durable goal identity/revision.");
			var completed = runtime.historical().status(profileId).orElseThrow();
			while (completed.state().status() != Status.COMPLETE)
			{
				final Snapshot beforeCatchup = completed;
				final PhantomBackgroundState beforeBackground = runtime.transaction().load(profileId).state();
				final PhantomGoal beforeGoal = runtime.goals().load(profileId).orElseThrow().goal();
				final var advanced = runtime.historical().advance(profileId, 1, 1);
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, advanced.status(), "Split/restart continuation failed: " + advanced.reason());
				PhantomAssertions.assertEquals(1, advanced.advancedIntervals(), "Restart continuation did not commit exactly one interval.");
				completed = advanced.snapshot();
				final PhantomGoal afterGoal = runtime.goals().load(profileId).orElseThrow().goal();
				PhantomAssertions.assertEquals(beforeGoal.goalId(), afterGoal.goalId(), "Own-progression replan replaced the durable goal identity.");
				PhantomAssertions.assertTrue((afterGoal.revision() == beforeGoal.revision()) || (afterGoal.revision() == (beforeGoal.revision() + 1)), "One interval changed the goal revision by more than one.");
				assertContinuousInterval(profileId, beforeCatchup.state(), completed.state(), beforeBackground, runtime.transaction().load(profileId).state(), afterGoal);
			}
			PhantomAssertions.assertEquals(FROM_MINUTE + 4, completed.state().cursorEpochMinute(), "Restart continuation overshot or undershot target cursor.");
			context.record("goal033a.preCommitFault", FaultPoint.AFTER_CATCHUP_STATE_WRITE);
			context.record("goal033a.ambiguousFault", FaultPoint.AFTER_OPERATION_COMMIT);
			context.record("goal033a.restartFinalReceipt", runtime.transaction().load(profileId).state().receipt().operationKey());
		}
		finally
		{
			runtime.close();
		}
	}

	private void assertContinuousInterval(long profileId, PhantomBackgroundCatchupState beforeCatchup, PhantomBackgroundCatchupState afterCatchup, PhantomBackgroundState before, PhantomBackgroundState after, PhantomGoal goal)
	{
		PhantomAssertions.assertEquals(beforeCatchup.cursorEpochMinute() + 1, afterCatchup.cursorEpochMinute(), "Restart continuation cursor is not one monotonic interval.");
		PhantomAssertions.assertEquals(beforeCatchup.intervalOrdinal() + 1, afterCatchup.intervalOrdinal(), "Restart continuation interval ordinal is not monotonic.");
		final PhantomBackgroundGoalSpec spec = PhantomBackgroundGoalSpec.parse(goal);
		final boolean deadIdle = before.state() == PhantomBackgroundState.State.DEAD;
		final boolean travel = !deadIdle && !before.position().committedAnchorId().equals(spec.anchorId());
		Map<Integer, Long> expectedItemDeltas = Map.of();
		if (deadIdle)
		{
			PhantomAssertions.assertEquals(before.progress(), after.progress(), "DEAD idle interval changed level/EXP/SP across restart.");
			PhantomAssertions.assertEquals(before.vitals(), after.vitals(), "DEAD idle interval changed vitals/death across restart.");
			PhantomAssertions.assertEquals(before.position(), after.position(), "DEAD idle interval changed position across restart.");
			PhantomAssertions.assertEquals(before.clock(), after.clock(), "DEAD idle interval consumed RNG/time across restart.");
			PhantomAssertions.assertEquals(before.autoGetSkills(), after.autoGetSkills(), "DEAD idle interval changed auto-get skills across restart.");
			PhantomAssertions.assertEquals(PhantomBackgroundState.State.DEAD, after.state(), "DEAD idle interval revived the Phantom.");
		}
		else if (travel)
		{
			final var expected = _production.authority().advanceTravel(before, spec, PhantomBackgroundService.FARM_TRAVEL_BUDGET_MILLIS);
			PhantomAssertions.assertTrue(expected.mutated(), "Continuous restart oracle could not advance factual travel.");
			PhantomAssertions.assertEquals(before.progress(), after.progress(), "Travel interval changed level/EXP/SP across restart.");
			PhantomAssertions.assertEquals(before.vitals(), after.vitals(), "Travel interval changed vitals/death across restart.");
			PhantomAssertions.assertEquals(expected.position(), after.position(), "Travel position differs from continuous deterministic transition.");
			PhantomAssertions.assertEquals(expected.clock(), after.clock(), "Travel RNG/time differs from continuous deterministic transition.");
			PhantomAssertions.assertEquals(before.autoGetSkills(), after.autoGetSkills(), "Travel interval changed auto-get skills across restart.");
		}
		else
		{
			final var input = _production.authority().farmInput(before, spec);
			final var expected = new PhantomBackgroundModel().evaluate(new BatchRequest(before, input.target(), input.rewardPolicy(), input.deathPolicy(), input.experienceTable(), input.levelForExperience(), false));
			PhantomAssertions.assertTrue(expected.mutated(), "Continuous restart oracle produced no canonical farm transition.");
			PhantomAssertions.assertEquals(expected.progress(), after.progress(), "Farm level/EXP/SP differs from continuous deterministic transition.");
			assertCanonicalVitals(expected.vitals(), after.vitals());
			PhantomAssertions.assertEquals(before.position(), after.position(), "Farm interval changed canonical position across restart.");
			PhantomAssertions.assertEquals(new Clock(expected.nextRngState(), 0, 0), after.clock(), "Farm RNG differs from continuous deterministic transition.");
			PhantomAssertions.assertEquals(_production.authority().autoGetSkills(before.identity(), expected.progress().level()), after.autoGetSkills(), "Farm auto-get skills differ from continuous deterministic transition.");
			PhantomAssertions.assertEquals(expected.dead() ? PhantomBackgroundState.State.DEAD : PhantomBackgroundState.State.READY, after.state(), "Farm death state differs from continuous deterministic transition.");
			expectedItemDeltas = expected.inventoryDelta().itemDeltas();
		}
		final TreeSet<Integer> tracked = new TreeSet<>(before.inventory().mutableItemIds());
		tracked.addAll(after.inventory().mutableItemIds());
		for (int itemId : tracked)
		{
			PhantomAssertions.assertEquals(before.inventory().itemCount(itemId) + expectedItemDeltas.getOrDefault(itemId, 0L), after.inventory().itemCount(itemId), "Tracked inventory/resource delta differs from continuous deterministic transition for item " + itemId + ".");
		}
		final HistoricalIdentity historical = new HistoricalIdentity(afterCatchup.requestId(), afterCatchup.generation(), afterCatchup.intervalOrdinal() - 1, afterCatchup.cursorEpochMinute() - 1, afterCatchup.cursorEpochMinute(), afterCatchup.planIdentity());
		final ActionKind kind = deadIdle ? ActionKind.HISTORICAL_DEAD_IDLE : travel ? ActionKind.HISTORICAL_TRAVEL : ActionKind.HISTORICAL_FARM;
		final PhantomBackgroundOperationKey expectedKey = new PhantomBackgroundOperationKey(profileId, before.identity().characterObjectId(), goal.goalId(), goal.revision(), 0, 0, kind, spec.npcId(), spec.anchorId(), PhantomBackgroundState.MODEL_VERSION, _production.authority().hashes(), null, historical);
		PhantomAssertions.assertEquals(expectedKey.digest(), after.receipt().operationKey(), "Historical receipt identity differs from continuous deterministic transition.");
		PhantomAssertions.assertFalse(after.receipt().expectedAfterHash().isBlank(), "Historical restart receipt lost its canonical after-hash.");
		PhantomAssertions.assertEquals(goal.goalId(), afterCatchup.goalId(), "Catch-up cursor and goal identity diverged.");
		PhantomAssertions.assertEquals(goal.revision(), afterCatchup.goalRevision(), "Catch-up cursor and goal revision diverged.");
	}

	private static void assertCanonicalVitals(PhantomBackgroundState.Vitals expected, PhantomBackgroundState.Vitals actual)
	{
		PhantomAssertions.assertEquals(Math.round(expected.currentHp()), (long) actual.currentHp(), "Farm HP differs from continuous deterministic transition.");
		PhantomAssertions.assertEquals(expected.maximumHp(), actual.maximumHp(), "Farm maximum HP changed across restart.");
		PhantomAssertions.assertEquals(Math.round(expected.currentMp()), (long) actual.currentMp(), "Farm MP differs from continuous deterministic transition.");
		PhantomAssertions.assertEquals(expected.maximumMp(), actual.maximumMp(), "Farm maximum MP changed across restart.");
		PhantomAssertions.assertEquals(Math.round(expected.currentCp()), (long) actual.currentCp(), "Farm CP differs from continuous deterministic transition.");
		PhantomAssertions.assertEquals(expected.maximumCp(), actual.maximumCp(), "Farm maximum CP changed across restart.");
	}
	private void testStaleHashAndResetCascade(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 2);
		final long profileId = managed.profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 2, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Stale-hash fixture baseline failed: " + begun.reason());
			final PhantomBackgroundCatchupStore store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot current = store.load(profileId).orElseThrow();
			final Hashes hashes = current.state().authorityHashes();
			final Hashes staleHashes = new Hashes("stale-" + hashes.knowledge(), hashes.topology(), hashes.progression(), hashes.commerce());
			store.replace(profileId, current, copyWithHashes(current.state(), staleHashes));
			final var recovered = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, recovered.status(), "Stale authority hash did not recover from canonical state: " + recovered.reason());
			PhantomAssertions.assertEquals(current.state().cursorEpochMinute() + 1, recovered.snapshot().state().cursorEpochMinute(), "Stale recovery did not advance exactly one interval.");
			PhantomAssertions.assertEquals(hashes, recovered.snapshot().state().authorityHashes(), "Stale recovery did not install current authority hashes.");
			PhantomAssertions.assertFalse(runtime.historical().permitsNormalOperation(profileId), "Incomplete catch-up silently reopened normal work.");
		}

		deleteProfileOnly(profileId);
		PhantomAssertions.assertTrue(_profiles.findComponent(profileId, PhantomBackgroundCatchupState.COMPONENT_TYPE).isEmpty(), "Profile reset did not cascade-delete pending catch-up state.");
		context.record("goal033a.staleHashReason", "catchup.authority_hash_or_generation_stale");
		context.record("goal033a.resetCascadeProfile", profileId);
	}

	private void testStaleAfterCommitRecovers(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 3);
		final long profileId = managed.profile().profileId();
		RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction());
		try
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Recovery fixture baseline failed.");
			final var first = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, first.status(), "Recovery fixture did not commit its first interval.");
			final PhantomBackgroundCatchupStore store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot committed = store.load(profileId).orElseThrow();
			final byte[] canonicalAfterCommit = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			final Hashes hashes = committed.state().authorityHashes();
			final Hashes stale = new Hashes("stale-" + hashes.knowledge(), hashes.topology(), hashes.progression(), hashes.commerce());
			final Snapshot failed = store.replace(profileId, committed, copyWithHashes(committed.state(), stale).failed("catchup.authority_hash_or_generation_stale"));
			PhantomAssertions.assertEquals(committed.state().cursorEpochMinute(), failed.state().cursorEpochMinute(), "Stale fixture advanced the cursor.");
			PhantomAssertions.assertTrue(Arrays.equals(canonicalAfterCommit, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Stale fixture changed committed canonical rewards.");
			runtime.close();
			runtime = openRuntime(profileId, new PhantomBackgroundTransaction());
			final var recovered = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, recovered.status(), "Failed stale request did not recover after restart: " + recovered.reason());
			PhantomAssertions.assertEquals(committed.state().cursorEpochMinute() + 1, recovered.snapshot().state().cursorEpochMinute(), "Recovery did not commit exactly the next interval.");
			PhantomAssertions.assertEquals(committed.state().intervalOrdinal() + 1, recovered.snapshot().state().intervalOrdinal(), "Recovery replayed an interval ordinal.");
			PhantomAssertions.assertEquals(committed.state().deterministicSeed(), recovered.snapshot().state().deterministicSeed(), "Recovery changed request lineage seed.");
			final byte[] backgroundAfterRecovery = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			runtime.close();
			runtime = openRuntime(profileId, new PhantomBackgroundTransaction());
			PhantomAssertions.assertTrue(Arrays.equals(backgroundAfterRecovery, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Restart replayed canonical rewards after recovery.");
			PhantomAssertions.assertEquals(recovered.snapshot().state().cursorEpochMinute(), runtime.historical().status(profileId).orElseThrow().state().cursorEpochMinute(), "Restart changed the recovered cursor.");
			final var continued = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, continued.status(), "Recovery continuation failed after second restart: " + continued.reason());
			PhantomAssertions.assertEquals(recovered.snapshot().state().cursorEpochMinute() + 1, continued.snapshot().state().cursorEpochMinute(), "Second restart replayed the recovered interval.");
		}
		finally
		{
			runtime.close();
		}
	}

	private void testIndivisibleObjectCap(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 4);
		final long profileId = managed.profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 16, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Object-cap fixture baseline failed: " + begun.reason());
			final PhantomBackgroundGoalSpec spec = PhantomBackgroundGoalSpec.parse(runtime.goals().load(profileId).orElseThrow().goal());
			for (int step = 0; (step < 16) && !runtime.transaction().load(profileId).state().position().committedAnchorId().equals(spec.anchorId()); step++)
			{
				PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Object-cap fixture could not reach its factual farm anchor.");
			}
			final PhantomBackgroundState baseline = runtime.transaction().load(profileId).state();
			PhantomAssertions.assertEquals(spec.anchorId(), baseline.position().committedAnchorId(), "Object-cap fixture did not reach its factual farm anchor.");
			final var input = _production.authority().farmInput(baseline, spec);
			final Target original = input.target();
			final List<Drop> drops = new ArrayList<>();
			for (int ordinal = 0; ordinal < 17; ordinal++)
			{
				drops.add(new Drop(57 + ordinal, ordinal, 0, 100, 100, 1, 1, 1, null, 1, 100, true, 0));
			}
			final Target oversized = new Target(original.npcId(), original.level(), original.normalMonster(), original.maximumHp(), original.maximumMp(), original.physicalOffense(), original.magicOffense(), original.physicalDefense(), original.magicDefense(), original.attackSpeed(), original.castSpeed(), original.baseExperience(), original.baseSkillPoints(), drops, 17);
			final var batch = new PhantomBackgroundModel().evaluate(new BatchRequest(baseline, oversized, input.rewardPolicy(), input.deathPolicy(), input.experienceTable(), input.levelForExperience(), false));
			PhantomAssertions.assertTrue(batch.mutated(), "A single oversized ordinary encounter still blocked history.");
			PhantomAssertions.assertEquals(16, batch.inventoryDelta().itemDeltas().size(), "Ordinary encounter exceeded the canonical mutation envelope.");
			PhantomAssertions.assertEquals((long) batch.encounters(), batch.groundLosses().get(73), "Excess ordinary loot was not recorded as ground loss.");
			final Drop oneObject = new Drop(500000, 0, 0, 100, 100, 1, 1, 1, null, 1, 100, false, 0);
			final Target cumulative = new Target(original.npcId(), original.level(), true, 1, 0, 0, 0, 0, 0, 1, 1, 0, 0, List.of(oneObject), 1);
			final var bounded = new PhantomBackgroundModel().evaluate(new BatchRequest(baseline, cumulative, input.rewardPolicy(), input.deathPolicy(), input.experienceTable(), input.levelForExperience(), false));
			PhantomAssertions.assertTrue(bounded.encounters() > PhantomBackgroundModel.MAX_NEW_NON_STACKABLE_OBJECTS, "Cumulative ordinary loot overflow stopped historical time.");
			PhantomAssertions.assertTrue(bounded.mutated(), "A completed prefix was discarded at the object safety cap.");
			PhantomAssertions.assertEquals((long) bounded.encounters() - PhantomBackgroundModel.MAX_NEW_NON_STACKABLE_OBJECTS, bounded.groundLosses().get(500000), "Cumulative overflow did not conserve ordinary drops.");
			PhantomAssertions.assertEquals(baseline, runtime.transaction().load(profileId).state(), "An uncommitted object-cap encounter changed canonical state.");
		}
	}

	private void testItemReservationAndMismatch(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 5);
		final long profileId = managed.profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final var begun = runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 2, context.seed());
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, begun.status(), "Item conflict fixture baseline failed: " + begun.reason());
			final PhantomBackgroundState baseline = runtime.transaction().load(profileId).state();
			final PhantomGoal goal = runtime.goals().load(profileId).orElseThrow().goal();
			final int objectId = baseline.identity().characterObjectId();
			final PhantomBackgroundOperationKey key = new PhantomBackgroundOperationKey(profileId, objectId, goal.goalId(), goal.revision(), 1, 1, ActionKind.FARM, PhantomBackgroundGoalSpec.parse(goal).npcId(), PhantomBackgroundGoalSpec.parse(goal).anchorId(), PhantomBackgroundState.MODEL_VERSION, baseline.hashes());
			final PhantomBackgroundTransaction.Command command = new PhantomBackgroundTransaction.Command(baseline, goal, key, baseline.progress(), baseline.vitals(), baseline.position(), baseline.clock(), Map.of(57, 1L), baseline.autoGetSkills());
			final PhantomEconomyPolicy policy = PhantomEconomyPolicy.load(context.moduleRoot().resolve("dist/game/data/phantoms/economy/high-five-economy-v1.xml"));
			final PhantomEconomyReservationService reservations = new PhantomEconomyReservationService(policy);
			final long now = System.currentTimeMillis();
			final PhantomEconomyOperation operation = new PhantomEconomyOperation(new Identity(profileId, objectId, goal.goalId(), goal.revision(), 1, "economy.live0030c", 1, 1), Kind.SELF_CRAFT, State.PREPARED, PhantomEconomyOperation.sha256("authority:live0030c"), PhantomEconomyOperation.sha256("intent:live0030c"), PhantomEconomyOperation.utf8Payload("before"), PhantomEconomyOperation.utf8Payload("intent"), now, now, now + 120000, 0);
			final Reservation held = new Reservation(profileId, objectId, baseline.identity().classIndex(), ResourceKind.ITEM_COUNT, 0, 57, 1, baseline.inventory().itemCount(57), 0, "INVENTORY");
			try
			{
				PhantomAssertions.assertTrue(reservations.start(), "Item conflict reservation service did not start.");
				PhantomAssertions.assertEquals(PhantomEconomyReservationService.Status.RESERVED, reservations.reserve(operation, List.of(held)).status(), "Item conflict reservation was not acquired.");
				PhantomEconomyConflictPort.install(reservations);
				PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.ITEM_BUSY, runtime.transaction().execute(command).status(), "Temporary item reservation was classified as a canonical mismatch.");
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.RETRY, runtime.background().mapTransactionFailure(PhantomBackgroundTransaction.Status.ITEM_BUSY).status(), "Temporary item reservation did not preserve retry semantics.");
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.RETRY, runtime.background().mapTransactionFailure(PhantomBackgroundTransaction.Status.ITEM_EXPECTED_COUNT_STALE).status(), "Stale acquisition expected count did not preserve retry semantics.");
				PhantomAssertions.assertEquals(PhantomBackgroundService.ServiceState.RUNNING, runtime.background().snapshot().state(), "Temporary item reservation failed the whole Background service.");
				PhantomAssertions.assertEquals(baseline, runtime.transaction().load(profileId).state(), "Blocked item claim changed canonical rewards.");
				reservations.transition(operation.operationId(), State.RESERVED, State.ABORTED, System.currentTimeMillis(), new PhantomEconomyOperation.Audit(PhantomEconomyOperation.Result.ERROR, "operation.conflict", new byte[0]));
				final PhantomBackgroundTransaction.Command mismatch = new PhantomBackgroundTransaction.Command(baseline, goal, key, baseline.progress(), baseline.vitals(), baseline.position(), baseline.clock(), Map.of(999999, -1L), baseline.autoGetSkills());
				PhantomAssertions.assertEquals(PhantomBackgroundTransaction.Status.ITEM_CONFLICT, runtime.transaction().execute(mismatch).status(), "Genuine nonmutable inventory mismatch did not fail closed.");
				PhantomAssertions.assertEquals(PhantomBackgroundService.OperationStatus.INCONSISTENT, runtime.background().mapTransactionFailure(PhantomBackgroundTransaction.Status.ITEM_CONFLICT).status(), "Canonical inventory mismatch was classified as retryable.");
			}
			finally
			{
				PhantomEconomyConflictPort.uninstall(reservations);
				reservations.shutdown(System.currentTimeMillis());
			}
		}
	}

	private void testCurrentAuthorityRecapturesCanonicalBaseline(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 6);
		final long profileId = managed.profile().profileId();
		RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction());
		try
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Authority refresh fixture baseline failed.");
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Authority refresh fixture did not commit its first interval.");
			final Snapshot committed = runtime.historical().status(profileId).orElseThrow();
			final PhantomBackgroundState canonical = runtime.transaction().load(profileId).state();
			final Hashes oldHashes = canonical.hashes();
			final Hashes currentHashes = new Hashes("new-" + oldHashes.knowledge(), oldHashes.topology(), oldHashes.progression(), oldHashes.commerce());
			runtime.close();
			runtime = openRuntime(profileId, new PhantomBackgroundTransaction(), authorityWithHashes(currentHashes));
			final var recovered = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, recovered.status(), "Stale canonical baseline was not recaptured: " + recovered.reason());
			PhantomAssertions.assertEquals(committed.state().cursorEpochMinute() + 1, recovered.snapshot().state().cursorEpochMinute(), "Canonical refresh replayed or skipped an interval.");
			PhantomAssertions.assertEquals(committed.state().deterministicSeed(), recovered.snapshot().state().deterministicSeed(), "Canonical refresh changed lineage seed.");
			PhantomAssertions.assertEquals(currentHashes, runtime.transaction().load(profileId).state().hashes(), "Canonical refresh did not install current authority hashes.");
			PhantomAssertions.assertTrue(runtime.transaction().load(profileId).state().progress().experience() >= canonical.progress().experience(), "Canonical refresh rewound committed EXP.");
			PhantomAssertions.assertTrue(runtime.transaction().load(profileId).state().progress().skillPoints() >= canonical.progress().skillPoints(), "Canonical refresh rewound committed SP.");
		}
		finally
		{
			runtime.close();
		}
	}

	private void testUnplannedTopologyBlockReopens(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 7);
		final long profileId = managed.profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			final var current = runtime.planner().generation();
			final PhantomBackgroundCatchupState blocked = new PhantomBackgroundCatchupState(Status.FAILED_REPLAN_REQUIRED, "f".repeat(64), context.seed(), FROM_MINUTE, FROM_MINUTE + 4, FROM_MINUTE, 0, 0, 1, current.knowledgeGeneration(), current.topologyGeneration() + 1, 0, 0, "", PhantomBackgroundState.MODEL_VERSION, current.authorityHashes(), "planner.target_or_route.absent");
			final PhantomBackgroundCatchupStore store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			store.claim(profileId, blocked);
			PhantomAssertions.assertTrue(runtime.historical().status(profileId).orElseThrow().state().blocksNormalOperation(), "Unplanned topology block admitted normal work.");
			final var recovered = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, recovered.status(), "Factual topology generation did not resume the same request: " + recovered.reason());
			PhantomAssertions.assertEquals(blocked.requestId(), recovered.snapshot().state().requestId(), "Topology recovery replaced the durable request identity.");
			PhantomAssertions.assertEquals(blocked.deterministicSeed(), recovered.snapshot().state().deterministicSeed(), "Topology recovery changed the lineage seed.");
			PhantomAssertions.assertEquals(FROM_MINUTE + 1, recovered.snapshot().state().cursorEpochMinute(), "Topology recovery replayed or skipped a minute.");
		}
	}

	private void testLegacyItemConflictRetries(PhantomTestContext context) throws Exception
	{
		final ManagedSnapshot managed = createManaged(context.seed() + 8);
		final long profileId = managed.profile().profileId();
		try (RuntimeHarness runtime = openRuntime(profileId, new PhantomBackgroundTransaction()))
		{
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().begin(profileId, FROM_MINUTE, FROM_MINUTE + 4, context.seed()).status(), "Legacy item-conflict fixture baseline failed.");
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, runtime.historical().advance(profileId, 1, 1).status(), "Legacy item-conflict fixture did not commit its first interval.");
			final PhantomBackgroundCatchupStore store = new PhantomBackgroundCatchupStore(_profiles, runtime.goals());
			final Snapshot committed = store.load(profileId).orElseThrow();
			final byte[] canonicalBefore = componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE);
			store.replace(profileId, committed, committed.state().failed("transaction.item_conflict"));
			PhantomAssertions.assertTrue(Arrays.equals(canonicalBefore, componentPayload(profileId, PhantomBackgroundState.COMPONENT_TYPE)), "Legacy item-conflict fixture changed canonical rewards.");
			final var retried = runtime.historical().advance(profileId, 1, 1);
			PhantomAssertions.assertEquals(ResultStatusCode.SUCCESS, retried.status(), "Legacy transient item conflict did not retry: " + retried.reason());
			PhantomAssertions.assertEquals(committed.state().cursorEpochMinute() + 1, retried.snapshot().state().cursorEpochMinute(), "Legacy item-conflict retry replayed the committed minute.");
			PhantomAssertions.assertEquals(committed.state().deterministicSeed(), retried.snapshot().state().deterministicSeed(), "Legacy item-conflict retry changed lineage seed.");
		}
	}

	private PhantomBackgroundAuthority authorityWithHashes(Hashes currentHashes)
	{
		final PhantomBackgroundAuthority delegate = _production.authority();
		return new PhantomBackgroundAuthority()
		{
			@Override
			public Hashes hashes()
			{
				return currentHashes;
			}

			@Override
			public PhantomBackgroundState capture(long profileId, Player player, PhantomGoal goal, PhantomBackgroundState previous)
			{
				return copyBackgroundWithHashes(delegate.capture(profileId, player, goal, previous), currentHashes);
			}

			@Override
			public PlanningSnapshot planningSnapshot(Player player)
			{
				return delegate.planningSnapshot(player);
			}

			@Override
			public boolean matchesRuntime(Player player, PhantomBackgroundState state)
			{
				return delegate.matchesRuntime(player, state);
			}

			@Override
			public FarmInput farmInput(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal)
			{
				return delegate.farmInput(copyBackgroundWithHashes(state, delegate.hashes()), goal);
			}

			@Override
			public TravelAdvance advanceTravel(PhantomBackgroundState state, PhantomBackgroundGoalSpec goal, long elapsedBudgetMillis)
			{
				return delegate.advanceTravel(copyBackgroundWithHashes(state, delegate.hashes()), goal, elapsedBudgetMillis);
			}

			@Override
			public Optional<Position> canonicalRecoveryPosition(int x, int y, int z, int instanceId, int heading)
			{
				return delegate.canonicalRecoveryPosition(x, y, z, instanceId, heading);
			}

			@Override
			public List<PhantomBackgroundState.AutoGetSkill> autoGetSkills(PhantomBackgroundState.Identity identity, int level)
			{
				return delegate.autoGetSkills(identity, level);
			}
		};
	}

	private static PhantomBackgroundState copyBackgroundWithHashes(PhantomBackgroundState state, Hashes hashes)
	{
		return new PhantomBackgroundState(state.state(), state.identity(), state.progress(), state.vitals(), state.position(), state.combat(), state.loadout(), state.inventory(), state.autoGetSkills(), state.clock(), state.receipt(), hashes);
	}
	private void assertPlannerEvidence(PhantomBackgroundState baseline, PhantomBackgroundGoalSpec spec)
	{
		final var npc = _production.knowledge().snapshot().npcById().get(spec.npcId());
		PhantomAssertions.assertTrue((npc != null) && npc.attackable() && npc.targetable(), "Planner selected a non-authoritative monster.");
		PhantomAssertions.assertTrue(Math.abs(npc.level() - baseline.progress().level()) <= 2, "Planner selected a target outside the Phantom's own level window.");
		final var anchor = _production.topology().findAnchor(spec.anchorId()).orElseThrow();
		PhantomAssertions.assertEquals(PhantomTopologyAnchorRole.FARMING, anchor.role(), "Planner selected a non-FARMING anchor.");
		PhantomAssertions.assertTrue(_production.knowledge().snapshot().spawnAreasByNpc().getOrDefault(spec.npcId(), List.of()).stream().anyMatch(area -> (area.instanceId() == 0) && (area.totalConfiguredAmount() > 0) && anchor.nodeId().equals(area.topologyNodeId())), "Selected FARMING anchor has no real spawn evidence.");
		final var route = _production.topology().routeHint(baseline.position().committedAnchorId(), spec.anchorId()).orElseThrow();
		String currentAnchor = baseline.position().committedAnchorId();
		for (String edgeId : route.edgeIds())
		{
			final var edge = _production.topology().snapshot().edgeById().get(edgeId);
			PhantomAssertions.assertTrue((edge != null) && edge.backgroundEligible() && (edge.mode() == PhantomTopologyEdgeMode.BACKGROUND) && edge.fromAnchorId().equals(currentAnchor) && _production.topology().isTraversable(edgeId), "Planner route contains a non-factual BACKGROUND segment.");
			currentAnchor = edge.toAnchorId();
		}
		PhantomAssertions.assertEquals(spec.anchorId(), currentAnchor, "Planner route does not terminate at the selected FARMING anchor.");
	}

	private void observeGeneratedPlannerRoute(PhantomBackgroundState baseline, PhantomHistoricalBackgroundPlanner planner, PhantomTestContext context)
	{
		final int level = baseline.progress().level();
		final var targets = _production.knowledge().suitableTargets(new TargetQuery(Math.max(1, level - 2), level + 2, level, null, null, Set.of(NpcKind.MONSTER), true, true, null, null, null, PageRequest.first(16))).values();
		int inspected = 0;
		for (var target : targets)
		{
			for (var area : target.representativeAreas())
			{
				if ((area.topologyNodeId() == null) || !area.topologyNodeId().startsWith("generated.") || (area.instanceId() != 0) || (area.totalConfiguredAmount() <= 0))
				{
					continue;
				}
				for (var anchor : _production.topology().snapshot().anchorsByNode().getOrDefault(area.topologyNodeId(), List.of()))
				{
					final var route = _production.topology().routeHint(baseline.position().committedAnchorId(), anchor.id()).orElse(null);
					if ((route == null) || route.edgeIds().isEmpty() || route.edgeIds().stream().noneMatch(edgeId -> edgeId.startsWith("generated.")))
					{
						continue;
					}
					if (++inspected > 8)
					{
						context.record("goal033a.generatedRoute", "not-observed-in-bounded-sample");
						return;
					}
					final int npcId = target.npc().npcId();
					final PhantomGoal goal = new PhantomGoal(1, PhantomBackgroundGoalSpec.GOAL_TYPE, PhantomGoalStatus.ACTIVE, new PhantomDomainRef("profile", "1"), new PhantomDomainRef(PhantomBackgroundGoalSpec.NPC_NAMESPACE, Integer.toString(npcId)), 1, 0, "background.farm", List.of(new PhantomDomainRef(PhantomBackgroundGoalSpec.SOURCE_NAMESPACE, npcId + "@" + anchor.id())), new PhantomDomainRef(PhantomBackgroundGoalSpec.ANCHOR_NAMESPACE, anchor.id()), "farm.background", 500, 0, 0, 0, Map.of(), "background.catchup.plan", 0);
				if (planner.remainsSuitable(baseline, goal))
				{
					context.record("goal033a.generatedRoute", String.join(",", route.edgeIds()));
					context.record("goal033a.generatedAnchor", anchor.id());
					context.record("goal033a.generatedNpcId", npcId);
					return;
				}
				}
			}
		}
		context.record("goal033a.generatedRoute", "none-for-managed-class-and-ingress");
	}

	private ManagedSnapshot createManaged(long seed)
	{
		final PhantomPopulationStore store = new PhantomPopulationStore(_profiles, _catalog);
		ManagedSnapshot snapshot;
		final String origin = System.getProperty("phantom.historical.creationOrigin", "");
		final boolean custom = StartingLocationConfig.CUSTOM_STARTING_LOC;
		final int previousX = StartingLocationConfig.CUSTOM_STARTING_LOC_X;
		final int previousY = StartingLocationConfig.CUSTOM_STARTING_LOC_Y;
		final int previousZ = StartingLocationConfig.CUSTOM_STARTING_LOC_Z;
		try
		{
			if (!origin.isBlank())
			{
				final String[] coordinates = origin.split(",");
				if (coordinates.length != 3) { throw new IllegalArgumentException("TEST creation origin requires x,y,z."); }
				StartingLocationConfig.CUSTOM_STARTING_LOC = true;
				StartingLocationConfig.CUSTOM_STARTING_LOC_X = Integer.parseInt(coordinates[0]);
				StartingLocationConfig.CUSTOM_STARTING_LOC_Y = Integer.parseInt(coordinates[1]);
				StartingLocationConfig.CUSTOM_STARTING_LOC_Z = Integer.parseInt(coordinates[2]);
			}
			snapshot = store.createShell(1, ++_creationOrdinal, seed);
		}
		finally
		{
			StartingLocationConfig.CUSTOM_STARTING_LOC = custom;
			StartingLocationConfig.CUSTOM_STARTING_LOC_X = previousX;
			StartingLocationConfig.CUSTOM_STARTING_LOC_Y = previousY;
			StartingLocationConfig.CUSTOM_STARTING_LOC_Z = previousZ;
		}
		contextRecordFixture(snapshot);
		final int ownerIndex = _managed.size();
		_managed.add(snapshot);
		for (int step = 0; (step < 20) && (snapshot.state().state() != PhantomPopulationState.State.READY) && (snapshot.state().state() != PhantomPopulationState.State.INCONSISTENT); step++)
		{
			final var result = store.advanceCreation(snapshot);
			PhantomAssertions.assertTrue(result.outcome() != CreationOutcome.INCONSISTENT, "Goal033A population creation became inconsistent: " + result.snapshot().state().lastFailure());
			snapshot = result.snapshot();
			_managed.set(ownerIndex, snapshot);
		}
		PhantomAssertions.assertEquals(PhantomPopulationState.State.READY, snapshot.state().state(), "Goal033A population creation did not reach READY.");
		PhantomAssertions.assertEquals(snapshot.profile().characterObjectId(), snapshot.state().actualCharacterObjectId(), "Goal033A managed profile link differs from the created character.");
		return snapshot;
	}

	private void contextRecordFixture(ManagedSnapshot snapshot)
	{
		// Fixture class/schedule also depend on profileId, not only the advertised suite seed.
		if (!_testOrder.isEmpty())
		{
			System.out.println("HISTORICAL_FIXTURE test=" + _testOrder.getLast() + " ordinal=" + _creationOrdinal + " profile=" + snapshot.profile().profileId() + " class=" + snapshot.state().classId() + " schedule=" + snapshot.state().scheduleTemplate());
		}
	}

	private RuntimeHarness openRuntime(long profileId, PhantomBackgroundTransaction transaction)
	{
		return openRuntime(profileId, transaction, _production.authority());
	}

	private RuntimeHarness openRuntime(long profileId, PhantomBackgroundTransaction transaction, PhantomBackgroundAuthority authority)
	{
		return openRuntime(profileId, transaction, authority, _production.topology());
	}

	private RuntimeHarness openRuntime(long profileId, PhantomBackgroundTransaction transaction, PhantomBackgroundAuthority authority,
		org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyQuery topology)
	{
		final PhantomGoalStateStore goals = new PhantomGoalStateStore(_profiles);
		final PhantomMaterializationLifecycleBridge lifecycle = new PhantomMaterializationLifecycleBridge();
		final PhantomMetrics metrics = new PhantomMetrics();
		final PhantomMaterializationService materialization = new PhantomMaterializationService(_profiles, PhantomIdentityLeaseRegistry.getInstance(), metrics, new PhantomDiagnosticTrace(false, 64, 16, metrics), 1, point ->
		{
		}, lifecycle, 5_000, 10_000);
		final AtomicReference<PhantomMaterializationService> materializationRef = new AtomicReference<>(materialization);
		final PhantomBackgroundService background = new PhantomBackgroundService(_profiles, goals, PhantomIdentityLeaseRegistry.getInstance(), transaction, authority, new PhantomBackgroundCompetitionRegistry(), noSignals(), materializationRef::get);
		PhantomAssertions.assertTrue(background.start(), "Goal033A Background service did not start.");
		final PhantomHistoricalBackgroundPlanner planner = new PhantomHistoricalBackgroundPlanner(_production.knowledge(), topology, authority);
		final PhantomHistoricalBackgroundService historical = new PhantomHistoricalBackgroundService(_profiles, goals, planner, background, materialization);
		final var lifecycleFailure = new AtomicReference<String>();
		final var delegated = PhantomMaterializationLifecyclePort.chain(historical, background);
		lifecycle.install(new PhantomMaterializationLifecyclePort()
		{
			@Override public void beforeMaterialize(long id, int objectId) { delegated.beforeMaterialize(id, objectId); }
			@Override public void beforeMaterialize(long id, int objectId, MaterializationPurpose purpose, String claim) { delegated.beforeMaterialize(id, objectId, purpose, claim); }
			@Override public void afterPlayerLoad(long id, Player player)
			{
				try
				{
					delegated.afterPlayerLoad(id, player);
					System.out.println("HISTORICAL_NATIVE profile=" + id + " object=" + player.getObjectId() + " level=" + player.getLevel() + " dead=" + player.isDead() + " xyz=" + player.getX() + "," + player.getY() + "," + player.getZ() + " heading=" + player.getHeading());
				}
				catch (RuntimeException exception)
				{
					lifecycleFailure.set("afterPlayerLoad:" + exception + " background=" + transaction.load(id).state() + " native=" + player.getLevel() + "/" + player.getExp() + "/HP" + player.getCurrentHp() + "/" + player.getMaxHp() + "/MP" + player.getCurrentMp() + "/" + player.getMaxMp() + "/CP" + player.getCurrentCp() + "/" + player.getMaxCp() + "/XYZ" + player.getX() + "," + player.getY() + "," + player.getZ());
					throw exception;
				}
			}
			@Override public void materializeSucceeded(long id, int objectId) { delegated.materializeSucceeded(id, objectId); }
			@Override public void materializeAborted(long id, int objectId) { delegated.materializeAborted(id, objectId); }
			@Override public void beforeStore(long id, Player player) { delegated.beforeStore(id, player); }
			@Override public void afterStore(long id, Player player)
			{
				try { delegated.afterStore(id, player); }
				catch (RuntimeException exception) { lifecycleFailure.compareAndSet(null, exception.toString()); throw exception; }
			}
		});
		PhantomAssertions.assertTrue(materialization.start(), "Goal033A materialization service did not start.");
		final RuntimeHarness runtime = new RuntimeHarness(profileId, goals, transaction, background, materialization, planner, historical, lifecycleFailure);
		_runtimes.add(runtime);
		return runtime;
	}

	private byte[] componentPayload(long profileId, String componentType)
	{
		return _profiles.findComponent(profileId, componentType).orElseThrow().payload();
	}

	private static PhantomBackgroundCatchupState copyWithHashes(PhantomBackgroundCatchupState state, Hashes hashes)
	{
		return new PhantomBackgroundCatchupState(state.status(), state.requestId(), state.deterministicSeed(), state.fromEpochMinute(), state.targetEpochMinute(), state.cursorEpochMinute(), state.planOrdinal(), state.intervalOrdinal(), state.generation(), state.knowledgeGeneration(), state.topologyGeneration(), state.goalId(), state.goalRevision(), state.planIdentity(), state.modelVersion(), hashes, state.failureReason());
	}

	private static PhantomBackgroundState copyWithPositionAndClock(PhantomBackgroundState state, Position position, Clock clock)
	{
		return new PhantomBackgroundState(state.state(), state.identity(), state.progress(), state.vitals(), position, state.combat(), state.loadout(), state.inventory(), state.autoGetSkills(), clock, state.receipt(), state.hashes());
	}

	private static void moveCanonicalFixture(int characterObjectId, Position position) throws Exception
	{
		try (Connection connection = DatabaseFactory.getConnection(); PreparedStatement statement = connection.prepareStatement("UPDATE characters SET x=?,y=?,z=?,heading=? WHERE charId=?"))
		{
			PhantomAssertions.assertEquals(PhantomTestDatabaseGuard.TARGET_DATABASE, connection.getCatalog(), "Goal033A position fixture touched a non-test database.");
			statement.setInt(1, position.x());
			statement.setInt(2, position.y());
			statement.setInt(3, position.z());
			statement.setInt(4, position.heading());
			statement.setInt(5, characterObjectId);
			PhantomAssertions.assertEquals(1, statement.executeUpdate(), "Goal033A position fixture character is absent.");
		}
	}

	private void deleteProfileOnly(long profileId)
	{
		PhantomProfile current = _profiles.find(profileId).orElse(null);
		if (current == null)
		{
			return;
		}
		if (current.characterObjectId() != null)
		{
			current = _profiles.updateCharacterLink(profileId, current.rowVersion(), null);
		}
		_profiles.delete(profileId, current.rowVersion());
	}

	private void cleanupManaged() throws Exception
	{
		for (int index = _managed.size() - 1; index >= 0; index--)
		{
			final ManagedSnapshot saved = _managed.get(index);
			final long profileId = saved.profile().profileId();
			PhantomPopulationState state = saved.state();
			PhantomProfile profile = _profiles.find(profileId).orElse(null);
			if (profile != null)
			{
				final var component = _profiles.findComponent(profileId, PhantomPopulationState.COMPONENT_TYPE).orElse(null);
				if (component != null)
				{
					state = new org.l2jmobius.gameserver.phantoms.population.PhantomPopulationStateCodec().decode(component.payload());
				}
				if (profile.characterObjectId() != null)
				{
					profile = _profiles.updateCharacterLink(profileId, profile.rowVersion(), null);
				}
				_profiles.delete(profileId, profile.rowVersion());
			}
			final Integer objectId = state.actualCharacterObjectId() != null ? state.actualCharacterObjectId() : state.expectedCharacterObjectId();
			if (objectId != null)
			{
				final Player worldPlayer = World.getInstance().getPlayer(objectId);
				if (worldPlayer != null)
				{
					_environment.cleanupLoadedPlayer(worldPlayer);
				}
				GameClient.deleteCharByObjId(objectId);
			}
			try (Connection connection = DatabaseFactory.getConnection(); PreparedStatement statement = connection.prepareStatement("DELETE FROM accounts WHERE login=?"))
			{
				statement.setString(1, state.reservedAccount());
				statement.executeUpdate();
			}
		}
		_managed.clear();
	}

	private static PhantomRelevanceSignalPort noSignals()
	{
		return new PhantomRelevanceSignalPort()
		{
			@Override
			public SignalDelivery submit(long profileId, org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal signal)
			{
				return SignalDelivery.ACCEPTED;
			}

			@Override
			public SignalDelivery withdraw(long profileId, String sourceKey, long sequence)
			{
				return SignalDelivery.ACCEPTED;
			}
		};
	}

	private static final class RuntimeHarness implements AutoCloseable
	{
		private final long _profileId;
		private final PhantomGoalStateStore _goals;
		private final PhantomBackgroundTransaction _transaction;
		private final PhantomBackgroundService _background;
		private final PhantomMaterializationService _materialization;
		private final PhantomHistoricalBackgroundPlanner _planner;
		private final PhantomHistoricalBackgroundService _historical;
		private final AtomicReference<String> _lifecycleFailure;
		private boolean _closed;

		private RuntimeHarness(long profileId, PhantomGoalStateStore goals, PhantomBackgroundTransaction transaction, PhantomBackgroundService background, PhantomMaterializationService materialization, PhantomHistoricalBackgroundPlanner planner, PhantomHistoricalBackgroundService historical, AtomicReference<String> lifecycleFailure)
		{
			_profileId = profileId;
			_goals = goals;
			_transaction = transaction;
			_background = background;
			_materialization = materialization;
			_planner = planner;
			_historical = historical;
			_lifecycleFailure = lifecycleFailure;
		}

		private PhantomGoalStateStore goals()
		{
			return _goals;
		}

		private PhantomBackgroundTransaction transaction()
		{
			return _transaction;
		}

		private PhantomBackgroundService background()
		{
			return _background;
		}

		private PhantomMaterializationService materialization()
		{
			return _materialization;
		}

		private PhantomHistoricalBackgroundPlanner planner()
		{
			return _planner;
		}

		private PhantomHistoricalBackgroundService historical()
		{
			return _historical;
		}

		private String lifecycleFailure()
		{
			return _lifecycleFailure.get();
		}

		@Override
		public void close()
		{
			if (_closed)
			{
				return;
			}
			_closed = true;
			if (_materialization.find(_profileId).isPresent())
			{
				_materialization.dematerialize(_profileId);
			}
			_materialization.shutdown();
			_background.beginStop();
			if (!_background.finishStop())
			{
				throw new IllegalStateException("Goal033A Background service did not stop cleanly.");
			}
		}
	}
}
