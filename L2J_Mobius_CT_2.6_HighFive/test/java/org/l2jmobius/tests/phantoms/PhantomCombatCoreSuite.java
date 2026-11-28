/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.tests.phantoms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RespawnOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ShotOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.TargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ThreatObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCapabilityResolver;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCapabilityResolver.CapabilityEvidence;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMetrics;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPhase;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatRequest;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatResult;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.CancelStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.DispatchHandle;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.DispatchResult;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.DispatchState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ServiceState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.StartStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatThreatTable;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOwnedAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomRespawnRequest;
import org.l2jmobius.gameserver.phantoms.learning.ActionExplorationV4.AuditControl;
import org.l2jmobius.gameserver.phantoms.learning.LearningPolicy;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3.StockAuditAuthority;

public final class PhantomCombatCoreSuite implements PhantomTestSuite
{
	private final boolean _normalTargetPreflightOnly;

	public PhantomCombatCoreSuite()
	{
		this(false);
	}

	public PhantomCombatCoreSuite(boolean normalTargetPreflightOnly)
	{
		_normalTargetPreflightOnly = normalTargetPreflightOnly;
	}

	@Override
	public String id()
	{
		return _normalTargetPreflightOnly ? "combat-target-preflight058" : "combat-core";
	}

	@Override
	public void register(PhantomTestRegistry registry)
	{
		if (!_normalTargetPreflightOnly) { new PhantomPveReadiness093Suite().register(registry); }
		if (!_normalTargetPreflightOnly) { registry.add("131-audit-s-pve-restores-capped-round-robin", _ -> testArchivedPveOffensivePicker()); }
		if (!_normalTargetPreflightOnly) { registry.add("124-content-retreat-guard-cannot-cancel-or-consume-replacement", _ ->
		{
			final Fixture fixture = fixture(1);
			try
			{
				final var request = new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, false, 30_000, fixture.token);
				final var first = fixture.service.startContentRetreatSession(request, "supplies.retreat.124");
				PhantomAssertions.assertTrue(first.accepted(), "Canonical supply retreat was not admitted.");
				final long generation = first.session().generation();
				PhantomAssertions.assertEquals(CancelStatus.NOT_FOUND, fixture.service.cancelContentSession(1, generation, 100, "questinstance.foreign"), "Foreign owner cancelled a supply retreat.");
				PhantomAssertions.assertEquals(CancelStatus.NOT_FOUND, fixture.service.cancelContentSession(1, generation, 101, "supplies.retreat.124"), "Wrong target cancelled a supply retreat.");
				PhantomAssertions.assertTrue(!fixture.service.find(1).orElseThrow().result().terminal(), "Rejected cancellation changed native ownership.");
				fixture.service.cancelContentSession(1, generation, 100, "supplies.retreat.124");
				PhantomAssertions.assertTrue(fixture.service.consumeContentTerminal(1, generation + 1, 100, "supplies.retreat.124").isEmpty(), "Stale generation consumed terminal ownership.");
				PhantomAssertions.assertTrue(fixture.service.consumeContentTerminal(1, generation, 100, "supplies.retreat.124").isPresent(), "Exact terminal retreat did not settle.");
				final var replacement = fixture.service.startContentRetreatSession(request, "questinstance.foreign");
				PhantomAssertions.assertTrue(replacement.accepted(), "Settled retreat prevented the next canonical owner.");
				PhantomAssertions.assertEquals(CancelStatus.NOT_FOUND, fixture.service.cancelContentSession(1, generation, 100, "supplies.retreat.124"), "Check/use replacement race cancelled foreign ownership.");
				fixture.service.cancel(1);
				PhantomAssertions.assertTrue(fixture.service.consumeContentTerminal(1, generation, 100, "supplies.retreat.124").isEmpty() && fixture.service.find(1).isPresent(), "Old supply operation consumed a foreign terminal session.");
				PhantomAssertions.assertTrue(fixture.service.consumeContentTerminal(1, replacement.session().generation(), 100, "questinstance.foreign").isPresent(), "Exact replacement could not settle.");
			}
			finally { fixture.stop(); }
		}); }
		if (!_normalTargetPreflightOnly) { registry.add("094-rejected-approach-cancels-exact-previous-owned-action", _ ->
		{
			for (var mode : List.of(PhantomCombatMode.MELEE_PHYSICAL, PhantomCombatMode.RANGED_MAGIC))
			{
				final Fixture fixture = fixture(1);
				try
				{
					if (mode == PhantomCombatMode.RANGED_MAGIC) { fixture.capabilities = capabilities(mode, List.of(new SelectedSkill(20, 1))); fixture.lease.supportedSkills.add(20); }
					fixture.start(1, mode); fixture.dispatcher.runNext();
					final long generation = fixture.service.find(1).orElseThrow().generation();
					PhantomAssertions.assertEquals(1, mode == PhantomCombatMode.MELEE_PHYSICAL ? fixture.lease.attackCount : fixture.lease.castCount, "Initial owned approach was not issued.");
					fixture.lease.attackOutcome = ActionOutcome.REJECTED; fixture.lease.castOutcome = ActionOutcome.REJECTED;
					fixture.dispatcher.runNext();
					assertTerminal(fixture, PhantomCombatResult.REJECTED);
					PhantomAssertions.assertEquals(1, fixture.lease.cancelCount, "Rejected approach did not cancel its exact previous action once.");
					PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Rejected approach retained its actor lease.");
					PhantomAssertions.assertTrue(fixture.lease.cancelledAction.sessionGeneration() == generation && fixture.lease.cancelledAction.combatTargetObjectId() == 100, "Rejection cancelled a foreign generation or target.");
					PhantomAssertions.assertEquals(mode == PhantomCombatMode.MELEE_PHYSICAL ? null : new SelectedSkill(20, 1), fixture.lease.cancelledAction.selectedSkill(), "Rejected cast changed the previously owned skill before cleanup.");
					PhantomAssertions.assertTrue(fixture.service.consumeTerminal(1).isPresent(), "Completed exact cleanup did not expose its terminal receipt.");
					PhantomAssertions.assertFalse(fixture.service.hasClaim(1), "Consumed terminal session retained an actor claim.");
				}
				finally { fixture.stop(); }
			}
		}); }
		registry.add("072-native-reward-gap-allows-higher-mobs-and-rejects-zero-reward", _ ->
		{
			for (int difference : new int[] {-2, -1, 0, 1, 2}) { PhantomAssertions.assertTrue(PhantomCombatPolicy.farmRewardAvailable(difference, 11, 633, 28), "Rewardable +/-2 target was rejected."); }
			for (int difference : new int[] {-12, -11, 11, 12}) { PhantomAssertions.assertFalse(PhantomCombatPolicy.farmRewardAvailable(difference, 11, 633, 28), "Native strict reward level boundary was bypassed."); }
			PhantomAssertions.assertTrue(PhantomCombatPolicy.farmRewardAvailable(-2, 11, 1, 0), "Positive EXP with rounded-zero SP remains productive.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.farmRewardAvailable(0, 11, 0, 0), "Zero EXP/SP cannot qualify as ordinary profitable farming.");
		});
		if (_normalTargetPreflightOnly)
		{
			registry.add("01-read-only-preflight-preserves-existing-action-owner", _ ->
			{
				final Fixture fixture = fixture(1);
				final var action = fixture.service.acquireExternalAction(new PhantomCombatService.ExternalActionRequest(1, PhantomCombatService.ExternalActionKind.PARTY_ROUTE, "party.preflight058.existing", 1_000_000_000L, () -> false)).lease();
				PhantomAssertions.assertTrue(action != null, "Preflight input lacks its existing external owner.");
				PhantomAssertions.assertTrue(fixture.service.observeNormalTarget(1, 100).isPresent(), "Read-only preflight rejected a valid normal target.");
				PhantomAssertions.assertTrue(fixture.service.find(1).isEmpty(), "Read-only preflight started a combat session.");
				PhantomAssertions.assertEquals(1, fixture.service.snapshot().externalActions(), "Read-only preflight released the existing external owner.");
				PhantomAssertions.assertEquals(1, fixture.service.snapshot().actorLeases(), "Read-only preflight leaked or released an actor lease.");
				PhantomAssertions.assertEquals(0, fixture.lease.attackCount + fixture.lease.castCount, "Read-only preflight issued a native action.");
				action.complete();
				fixture.stop();
				PhantomAssertions.assertEquals(0, fixture.service.snapshot().actorLeases(), "Normal stop retained preflight ownership.");
			});
			registry.add("02-illegal-dead-missing-targets-and-stopped-owner-are-inert", _ ->
			{
				final Fixture fixture = fixture(1);
				fixture.lease.target = target(false, false);
				PhantomAssertions.assertTrue(fixture.service.observeNormalTarget(1, 100).isEmpty(), "Invalid normal target passed preflight.");
				fixture.lease.target = target(true, true);
				PhantomAssertions.assertTrue(fixture.service.observeNormalTarget(1, 100).isEmpty(), "Dead target passed preflight.");
				fixture.lease.target = target(false, true);
				fixture.lease.actor = actor(0, true);
				PhantomAssertions.assertTrue(fixture.service.observeNormalTarget(1, 100).isEmpty(), "Dead actor passed preflight.");
				PhantomAssertions.assertTrue(fixture.service.observeNormalTarget(2, 100).isEmpty(), "Missing actor passed preflight.");
				PhantomAssertions.assertEquals(3, fixture.lease.closeCount, "Rejected preflights leaked read-only leases.");
				fixture.stop();
				final int acquisitions = fixture.backend.acquireCount;
				PhantomAssertions.assertTrue(fixture.service.observeNormalTarget(1, 100).isEmpty(), "Stopped owner admitted a preflight.");
				PhantomAssertions.assertEquals(acquisitions, fixture.backend.acquireCount, "Stopped preflight crossed native admission.");
			});
			registry.add("03-native-cast-and-attack-finish-before-another-issued-action", _ ->
			{
				final Fixture fixture = fixture(1);
				fixture.capabilities = capabilities(PhantomCombatMode.RANGED_MAGIC, List.of(new SelectedSkill(301, 1)));
				fixture.lease.supportedSkills.add(301);
				PhantomAssertions.assertTrue(fixture.start(1, PhantomCombatMode.RANGED_MAGIC).accepted(), "Native-action input did not start.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 50, 100, false, false, true, false, false, 100, "CAST", 301, 1);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.castCount, "Combat reissued an action during a native cast.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 50, 100, false, false, false, true, false, 100, "ATTACK", 0, 0);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.castCount, "Combat replaced a native attack windup.");
				fixture.lease.actor = actor(100, false);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.castCount, "Combat did not resume after the native action completed.");
				fixture.stop();
			});
			registry.add("04-npc-aggression-rejects-wrong-effects-and-privileged-context", _ ->
			{
				final var ordinary = new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.Facts(true, false, false, true, true, true, false, false, false, false, false, false, false, false);
				PhantomAssertions.assertTrue(org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.supportsNpcAggro(ordinary, true), "Ordinary single-target aggression was rejected.");
				PhantomAssertions.assertFalse(org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.supportsNpcAggro(ordinary, false), "Hate removal or unrelated effect was accepted as aggression.");
				for (var unsafe : List.of(
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.Facts(true, false, false, false, true, true, false, false, false, false, false, false, false, false),
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.Facts(true, false, false, true, true, true, false, true, false, false, false, false, false, false),
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.Facts(true, false, false, true, true, true, false, false, false, true, false, false, false, false),
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.Facts(true, false, false, true, true, true, false, false, false, false, true, false, false, false),
					new org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.Facts(true, false, false, true, true, true, false, false, false, false, false, false, false, true)))
				{
					PhantomAssertions.assertFalse(org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSkillSafety.supportsNpcAggro(unsafe, true), "NPC aggression accepted an area/PvP/hero/GM/transformed action.");
				}
			});
			registry.add("05-native-npc-aggression-precedes-offense-in-the-same-owner", _ ->
			{
				final Fixture fixture = fixture(1);
				fixture.lease.aggression = new SelectedSkill(28, 49);
				PhantomAssertions.assertTrue(fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).accepted(), "Aggression input did not start.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.aggressionCount, "Combat did not issue its learned native aggression first.");
				PhantomAssertions.assertEquals(0, fixture.lease.attackCount + fixture.lease.castCount, "Combat issued offense alongside the aggression cast.");
				fixture.lease.aggression = null;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "Combat did not continue ordinary offense when aggression was no longer needed.");
				fixture.stop();
			});
			registry.add("06-current-learned-rank-refreshes-only-after-native-action", _ ->
			{
				final Fixture fixture = fixture(1);
				fixture.capabilities = capabilities(PhantomCombatMode.RANGED_MAGIC, List.of(new SelectedSkill(301, 1)));
				fixture.lease.supportedSkills.add(301);
				fixture.lease.learnedRanks.put(301, 101);
				PhantomAssertions.assertTrue(fixture.start(1, PhantomCombatMode.RANGED_MAGIC).accepted(), "Current enhanced skill was not resolved.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(new SelectedSkill(301, 101), fixture.lease.lastCast, "Catalog rank replaced the current learned rank.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 50, 100, false, false, false, true, false, 100, "CAST", 301, 101);
				fixture.lease.learnedRanks.put(301, 102);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.castCount, "Learned refresh interrupted the existing native cast.");
				fixture.lease.actor = actor(100, false);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(new SelectedSkill(301, 102), fixture.lease.lastCast, "Idle action retained the obsolete session rank.");
				fixture.lease.learnedRanks.put(301, 0);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(2, fixture.lease.castCount, "Unavailable skill was still issued.");
				fixture.stop();
			});
			registry.add("07-owned-spacing-defers-offense-without-interrupting-native-action", _ ->
			{
				final Fixture fixture = fixture(1);
				fixture.capabilities = capabilities(PhantomCombatMode.RANGED_MAGIC, List.of(new SelectedSkill(301, 1)));
				fixture.lease.supportedSkills.add(301);
				fixture.lease.spacingOutcome = ActionOutcome.ISSUED;
				PhantomAssertions.assertTrue(fixture.start(1, PhantomCombatMode.RANGED_MAGIC).accepted(), "Spacing input did not start.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.spacingCount, "Owner did not request its legal ranged spacing.");
				PhantomAssertions.assertEquals(0, fixture.lease.castCount, "A cast replaced the new owned spacing move.");
				fixture.lease.spacingOutcome = ActionOutcome.ALREADY_OWNED;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.castCount, "A cast replaced an unfinished owned spacing move.");
				fixture.lease.spacingOutcome = ActionOutcome.UNAVAILABLE;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.castCount, "Offense did not resume when spacing was complete.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 50, 100, false, false, false, true, false, 100, "CAST", 301, 1);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(3, fixture.lease.spacingCount, "Spacing interrupted a native cast.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 0, 100, 50, 100, false, false, false, false, false, 100, "IDLE", 0, 0);
				fixture.lease.spacingOutcome = ActionOutcome.ISSUED;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(4, fixture.lease.spacingCount, "Low MP blocked a legal defensive spacing move.");
				PhantomAssertions.assertEquals(1, fixture.lease.castCount, "Low MP spacing issued an unavailable offensive cast.");
				fixture.stop();
			});
			return;
		}
		registry.add("01-mode-code-mapping", _ -> testModeMapping());
		registry.add("02-mode-code-rejection", _ -> testModeRejection());
		registry.add("03-request-bounds", _ -> testRequestBounds());
		registry.add("04-policy-fixed-contract", _ -> testPolicy());
		registry.add("05-capability-key-mapping", _ -> testCapabilityMapping());
		registry.add("06-capability-selected-skill", _ -> testCapabilitySkill());
		registry.add("07-magic-unsupported-without-skill", _ -> testMagicUnsupported());
		registry.add("08-physical-normal-attack-fallback", _ -> testPhysicalFallback());
		registry.add("09-selected-skills-bounded-and-sorted", _ -> testSelectedSkillBound());
		registry.add("10-threat-addition", _ -> testThreatAddition());
		registry.add("11-threat-decay", _ -> testThreatDecay());
		registry.add("12-threat-explicit-tie", _ -> testThreatExplicitTie());
		registry.add("13-threat-object-id-tie", _ -> testThreatObjectIdTie());
		registry.add("14-threat-eviction", _ -> testThreatEviction());
		registry.add("15-threat-overflow-saturates", _ -> testThreatOverflow());
		registry.add("16-session-capacity", _ -> testSessionCapacity());
		registry.add("17-one-session-per-profile", _ -> testOneSession());
		registry.add("18-identical-start-idempotent", _ -> testIdempotentStart());
		registry.add("19-different-start-rejected", _ -> testDifferentStart());
		registry.add("20-actor-lease-rejection", _ -> testLeaseRejection());
		registry.add("21-target-rejection", _ -> testTargetRejection());
		registry.add("22-start-token-cancelled", _ -> testStartCancelled());
		registry.add("23-normal-attack-pulse", _ -> testAttackPulse());
		registry.add("24-skill-cast-pulse", _ -> testCastPulse());
		registry.add("023-self-cast-keeps-native-owner-and-checks-authority", _ -> testTacticalSelfCast());
		registry.add("023-potion-keeps-native-owner-and-checks-authority", _ -> testTacticalPotion());
		registry.add("023-walk-keeps-native-owner-and-checks-authority", _ -> testTacticalWalk());
		registry.add("25-action-coalescing", _ -> testActionCoalescing());
		registry.add("26-shot-activated", _ -> testShotActivated());
		registry.add("27-shot-unavailable", _ -> testShotUnavailable());
		registry.add("28-shot-failure", _ -> testShotFailure());
		registry.add("29-low-hp-terminal", _ -> testLowHp());
		registry.add("30-player-death-terminal", _ -> testPlayerDeath());
		registry.add("31-target-death-victory", _ -> testTargetDeath());
		registry.add("32-target-loss-terminal", _ -> testTargetLoss());
		registry.add("33-session-timeout", _ -> testTimeout());
		registry.add("34-plan-token-cancellation", _ -> testTokenCancellation());
		registry.add("35-loot-observed-victory", _ -> testLootVictory());
		registry.add("36-loot-blocked", _ -> testLootBlocked());
		registry.add("37-backend-exception-isolation", _ -> testBackendException());
		registry.add("38-dispatch-failure-terminal", _ -> testDispatchFailure());
		registry.add("39-one-shared-worker", _ -> testOneWorker());
		registry.add("40-stop-quiescence-and-release", _ -> testStop());
		registry.add("41-terminal-retention-and-consume", _ -> testTerminalConsume());
		registry.add("42-respawn-result", _ -> testRespawn());
		registry.add("43-backend-observation-bound", _ -> testObservationBound());
		registry.add("44-pickup-intention-waits-for-world-removal", _ -> testLootPickupInProgress());
		registry.add("45-cancel-waits-for-in-flight-pulse", _ -> testCancelWaitsForPulse());
		registry.add("46-dispatch-failure-reconciles-reserved-start", _ -> testDispatchFailureReservedStart());
		registry.add("47-cancel-waits-for-in-flight-start", _ -> testCancelWaitsForStart());
		registry.add("48-resolver-skips-unsupported-first-variant", _ -> testResolverVariants());
		registry.add("49-disabled-backend-remains-inert", _ -> PhantomAssertions.assertTrue(PhantomCombatBackend.inert().tryAcquireActor(1) == null, "Disabled combat backend created actor state."));
		registry.add("50-canonical-transient-cp-is-not-normalized", _ ->
		{
			final ActorSnapshot snapshot = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 150, 100, false, false, false, false, false, 0, "IDLE", 0, 0);
			PhantomAssertions.assertTrue(Double.compare(snapshot.currentCp(), 150) == 0, "Snapshot normalized exact canonical CP.");
		});
		registry.add("066-rewarded-farm-retains-existing-respawn-window", _ ->
		{
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveNoTargetExpired(true,35,30,90), "A productive field was abandoned before its existing useful-debt window.");
			PhantomAssertions.assertTrue(PhantomCombatPolicy.pveNoTargetExpired(false,35,30,90), "An unproven empty field lost its original short replan bound.");
			PhantomAssertions.assertTrue(PhantomCombatPolicy.pveNoTargetExpired(true,90,30,90), "A productive field gained unlimited idle time.");
		});
		registry.add("061-shared-native-pve-resource-recovery-hysteresis", _ ->
		{
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveResourcesReady(65, 100, 100, 20, false), "Preparation admitted below Combat crowd withdrawal.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveResourcesReady(70, 100, 0, 0, false), "Physical ordinary farm ignored low HP because no spell was selected.");
			PhantomAssertions.assertTrue(PhantomCombatPolicy.pveResourcesReady(75, 100, 20, 20, false), "Healthy ready actor was held unnecessarily.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveResourcesReady(75, 100, 20, 20, true), "Native recovery lost its hysteresis.");
			PhantomAssertions.assertTrue(PhantomCombatPolicy.pveResourcesReady(80, 100, 20, 20, true), "Recovered native actor cannot resume.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveResourcesReady(100, 100, 19, 20, false), "Magic readiness ignored its real MP cost.");
		});
		registry.add("092c-primary-mode-preserves-native-autouse-cursor", _ ->
		{
			final var settings = new org.l2jmobius.gameserver.model.actor.holders.player.AutoUseSettingsHolder();
			settings.getAutoActions().add(2); settings.getAutoActions().add(9);
			org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.alignAutoSkills(settings, List.of(101), 202, true);
			PhantomAssertions.assertFalse(settings.getAutoActions().contains(2), "MAGIC primary must not authorize the stock melee auto-attack path.");
			PhantomAssertions.assertTrue(settings.getAutoActions().contains(9), "Damage-mode alignment changed an unrelated native action.");
			PhantomAssertions.assertEquals(List.of(101, 202), settings.getAutoSkills(), "The native primary or profession utility was lost.");
			settings.incrementSkillOrder();
			org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.alignAutoSkills(settings, List.of(101), 202, true);
			PhantomAssertions.assertEquals(202, settings.getNextSkillId(), "Repeated AutoPlay ticks starved the AutoUse primary by resetting its cursor.");
			org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.alignAutoSkills(settings, List.of(101), 202, false);
			PhantomAssertions.assertTrue(settings.getAutoActions().contains(2), "A physical native primary lost ordinary auto-attack.");
			org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability.alignAutoSkills(settings, List.of(), 0, false);
			PhantomAssertions.assertTrue(settings.getAutoActions().contains(2) && settings.getAutoSkills().isEmpty(), "Skill-less melee fallback did not retain its actual native damage mode.");
			PhantomAssertions.assertFalse(org.l2jmobius.commons.database.DatabaseFactory.isInitialized(), "Mode contracts initialized a database.");
		});
		registry.add("092c-busy-pve-safety-settles-before-native-retreat", _ ->
		{
			final var wait = PhantomCombatPolicy.PveRecoveryAction.WAIT_NATIVE;
			PhantomAssertions.assertEquals(wait, PhantomCombatPolicy.pveRecoveryAction(false, true, true, true, false), "An attacking/casting actor bypassed the low-resource safety verdict.");
			PhantomAssertions.assertEquals(wait, PhantomCombatPolicy.pveRecoveryAction(true, false, true, true, false), "An unsafe target admitted a new root while a native action was settling.");
			PhantomAssertions.assertEquals(wait, PhantomCombatPolicy.pveRecoveryAction(false, false, true, true, true), "A deadline canceled already accepted native work instead of waiting for settlement.");
			PhantomAssertions.assertEquals(PhantomCombatPolicy.PveRecoveryAction.RETREAT, PhantomCombatPolicy.pveRecoveryAction(false, true, true, false, false), "A threatened actor stayed available for another offensive root.");
			PhantomAssertions.assertEquals(PhantomCombatPolicy.PveRecoveryAction.REST, PhantomCombatPolicy.pveRecoveryAction(false, true, false, false, false), "Unthreatened native recovery lost its rest path.");
			PhantomAssertions.assertEquals(PhantomCombatPolicy.PveRecoveryAction.EXPIRED, PhantomCombatPolicy.pveRecoveryAction(true, false, false, false, false), "An unsuitable unengaged target did not return to existing reconsideration.");
			PhantomAssertions.assertEquals(PhantomCombatPolicy.PveRecoveryAction.EXPIRED, PhantomCombatPolicy.pveRecoveryAction(false, true, true, false, true), "Native retreat renewed its finite recovery budget.");
			PhantomAssertions.assertEquals(PhantomCombatPolicy.PveRecoveryAction.ALLOW, PhantomCombatPolicy.pveRecoveryAction(true, true, true, false, false), "A viable resource-ready actor was blocked.");
			PhantomAssertions.assertFalse(org.l2jmobius.commons.database.DatabaseFactory.isInitialized(), "Safety contracts initialized a database.");
		});
		registry.add("092c-earned-continuation-remains-nonoffensive", _ ->
		{
			PhantomAssertions.assertTrue(PhantomCombatPolicy.pveEarnedContinuation(true, false, false), "A safety pause blocked earned pickup/Sweep continuation in an unthreatened quiet actor.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveEarnedContinuation(true, true, false), "Earned continuation bypassed actual native threat recovery.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveEarnedContinuation(true, false, true), "Another loot root interrupted already accepted native work.");
			PhantomAssertions.assertFalse(PhantomCombatPolicy.pveEarnedContinuation(false, false, false), "An offensive root was disguised as earned continuation.");
		});
		registry.add("092c-existing-recovery-reserves-two-casts", _ ->
		{
			PhantomAssertions.assertEquals(40d, PhantomCombatPolicy.pveRecoveryMpCost(20, 100, true), "Recovery weakened its existing two-cast MP reserve.");
			PhantomAssertions.assertEquals(30d, PhantomCombatPolicy.pveRecoveryMpCost(20, 30, true), "Recovery required more than actual maximum MP.");
			PhantomAssertions.assertEquals(20d, PhantomCombatPolicy.pveRecoveryMpCost(20, 100, false), "Initial admission inherited an unrelated recovery reserve.");
		});
		registry.add("061-content-critical-health-retains-owned-care-and-bounded-retreat", _ ->
		{
			final Fixture escaping = fixture(1);
			try
			{
				escaping.lease.actor = actor(15, false);
				escaping.lease.retreatOutcome = ActionOutcome.ISSUED;
				PhantomAssertions.assertTrue(escaping.service.startContentSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, false, 120_000, escaping.token), "questinstance.class.warrior-q401").accepted(), "Recovery input did not start.");
				escaping.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, escaping.lease.healingCalls, "Critical content health dropped ownership before trying its owned native healing item.");
				PhantomAssertions.assertEquals("RETREATING", escaping.service.find(1).orElseThrow().phase().name(), "Low-health content stopped passively under its pursuer.");
				PhantomAssertions.assertEquals(0, escaping.lease.attackCount + escaping.lease.castCount, "Retreat issued another offensive action.");
				PhantomAssertions.assertEquals(0, escaping.lease.closeCount, "Retreat lost its existing action lease before native settlement.");
				escaping.lease.retreatOutcome = ActionOutcome.ALREADY_OWNED; escaping.dispatcher.runNext();
				PhantomAssertions.assertEquals(PhantomCombatResult.LOW_HP_STOPPED, escaping.service.find(1).orElseThrow().result(), "A completed retreat became combat victory.");
			}
			finally { escaping.stop(); }
			final Fixture bounded = fixture(1);
			try
			{
				bounded.lease.actor = actor(15, false);
				bounded.lease.retreatOutcome = ActionOutcome.ISSUED;
				PhantomAssertions.assertTrue(bounded.service.startContentSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, false, 120_000, bounded.token), "questinstance.class.warrior-q401").accepted(), "Bounded recovery input did not start.");
				bounded.dispatcher.runNext(); bounded.clock.set(TimeUnit.SECONDS.toNanos(31) + 1); bounded.dispatcher.runNext();
				PhantomAssertions.assertEquals(PhantomCombatResult.LOW_HP_STOPPED, bounded.service.find(1).orElseThrow().result(), "Local retreat prolonged the whole combat deadline indefinitely.");
			}
			finally { bounded.stop(); }
		});
		registry.add("061-content-combat-stall-is-bounded-by-real-damage-progress", _ ->
		{
			final Fixture stalled = fixture(1);
			try
			{
				PhantomAssertions.assertTrue(stalled.service.startContentSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, false, 120_000, stalled.token), "questinstance.class.warrior-q401").accepted(), "Stall input did not start.");
				stalled.dispatcher.runNext(); stalled.clock.set(TimeUnit.SECONDS.toNanos(21) + 1); stalled.dispatcher.runNext();
				PhantomAssertions.assertEquals(PhantomCombatResult.TARGET_LOST, stalled.service.find(1).orElseThrow().result(), "Content repeated ineffective attacks for its full timeout instead of yielding the unreachable target.");
			}
			finally { stalled.stop(); }
			final Fixture productive = fixture(1);
			try
			{
				PhantomAssertions.assertTrue(productive.service.startContentSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, false, 120_000, productive.token), "questinstance.class.warrior-q401").accepted(), "Productive control did not start.");
				productive.dispatcher.runNext(); productive.clock.set(TimeUnit.SECONDS.toNanos(19) + 1);
				productive.lease.target = new TargetSnapshot(100, 20001, 0, 99, 100, false, false, true, true, false, true, true, 10, false, true);
				productive.dispatcher.runNext(); productive.clock.set(TimeUnit.SECONDS.toNanos(38) + 1); productive.dispatcher.runNext();
				PhantomAssertions.assertEquals(PhantomCombatResult.ACTIVE, productive.service.find(1).orElseThrow().result(), "Actual native HP progress did not renew the bounded encounter progress window.");
			}
			finally { productive.stop(); }
		});
	}

	private static void testModeMapping()
	{
		PhantomAssertions.assertEquals(PhantomCombatMode.MELEE_PHYSICAL, PhantomCombatMode.fromCode(1), "Melee mode mapping changed.");
		PhantomAssertions.assertEquals("combat.ranged_magic_damage", PhantomCombatMode.RANGED_MAGIC.capabilityKey(), "Magic capability mapping changed.");
	}

	private static void testModeRejection()
	{
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> PhantomCombatMode.fromCode(4), "Unknown combat mode was accepted.");
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> PhantomCombatMode.fromCode(4_294_967_297L), "Wrapped long combat mode was accepted.");
	}

	private static void testRequestBounds()
	{
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> new PhantomCombatRequest(0, 1, PhantomCombatMode.MELEE_PHYSICAL, false, false, 1000, () -> false), "Zero profile was accepted.");
		PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> new PhantomCombatRequest(1, 1, PhantomCombatMode.MELEE_PHYSICAL, false, false, 999, () -> false), "Sub-minimum timeout was accepted.");
	}

	private static void testPolicy()
	{
		final PhantomCombatPolicy policy = PhantomCombatPolicy.productionDefaults(7);
		PhantomAssertions.assertEquals(64, policy.maximumSessionsPerPulse(), "Pulse bound changed.");
		PhantomAssertions.assertEquals(32, policy.maximumThreatEntries(), "Threat bound changed.");
		PhantomAssertions.assertEquals(250L, policy.pulseIntervalMillis(), "Pulse interval changed.");
	}

	private static void testCapabilityMapping()
	{
		final Fixture fixture = fixture(1);
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "Mapped melee capability was rejected.");
		fixture.stop();
	}

	private static void testCapabilitySkill()
	{
		final Fixture fixture = fixture(1);
		fixture.capabilities = capabilities(PhantomCombatMode.RANGED_PHYSICAL, List.of(new SelectedSkill(10, 1)));
		fixture.lease.supportedSkills.add(10);
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.RANGED_PHYSICAL).status(), "Known physical evidence skill was rejected.");
		PhantomAssertions.assertEquals(1, fixture.service.find(1).orElseThrow().selectedSkills(), "Selected skill was not retained.");
		fixture.stop();
	}

	private static void testMagicUnsupported()
	{
		final Fixture fixture = fixture(1);
		fixture.capabilities = capabilities(PhantomCombatMode.RANGED_MAGIC, List.of(new SelectedSkill(20, 1)));
		PhantomAssertions.assertEquals(StartStatus.UNSUPPORTED_LOADOUT, fixture.start(1, PhantomCombatMode.RANGED_MAGIC).status(), "Magic without a supported known skill was accepted.");
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Rejected loadout leaked its actor lease.");
	}

	private static void testPhysicalFallback()
	{
		final Fixture fixture = fixture(1);
		fixture.capabilities = capabilities(PhantomCombatMode.RANGED_PHYSICAL, List.of(new SelectedSkill(20, 1)));
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.RANGED_PHYSICAL).status(), "Physical normal-attack fallback was rejected.");
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "Physical fallback did not issue a normal attack.");
		fixture.stop();
		final Fixture nativeOnly = fixture(1);
		nativeOnly.capabilities = List.of();
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, nativeOnly.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "Native ordinary attack was blocked by absent authored skill metadata.");
		nativeOnly.dispatcher.runNext();
		PhantomAssertions.assertEquals(1, nativeOnly.lease.attackCount, "Native-only ordinary attack did not reach the existing backend.");
		nativeOnly.stop();
		final Fixture magic = fixture(1);
		magic.capabilities = List.of();
		PhantomAssertions.assertEquals(StartStatus.UNSUPPORTED_LOADOUT, magic.start(1, PhantomCombatMode.RANGED_MAGIC).status(), "Missing magic capability fabricated a native offensive skill.");
		magic.stop();
	}

	private static void testSelectedSkillBound()
	{
		final Fixture fixture = fixture(1);
		final List<SelectedSkill> skills = List.of(new SelectedSkill(9, 1), new SelectedSkill(7, 1), new SelectedSkill(5, 1), new SelectedSkill(3, 1), new SelectedSkill(1, 1));
		fixture.capabilities = capabilities(PhantomCombatMode.RANGED_PHYSICAL, skills);
		fixture.lease.supportedSkills.addAll(List.of(1, 3, 5, 7, 9));
		fixture.start(1, PhantomCombatMode.RANGED_PHYSICAL);
		PhantomAssertions.assertEquals(4, fixture.service.find(1).orElseThrow().selectedSkills(), "Loadout exceeded four selected skills.");
		fixture.stop();
	}

	static void testReadySkillBeyondLoadoutBound()
	{
		final Fixture fixture = fixture(1);
		final PhantomCombatMode mode = PhantomCombatMode.RANGED_MAGIC;
		final var ready = new SelectedSkill(9, 2);
		fixture.capabilities = capabilities(mode, List.of(new SelectedSkill(1, 1), new SelectedSkill(3, 1),
			new SelectedSkill(5, 1), new SelectedSkill(7, 1), new SelectedSkill(9, 1), new SelectedSkill(11, 1)));
		fixture.lease.supportedSkills.addAll(List.of(1, 3, 5, 7, 9));
		fixture.lease.learnedRanks.put(9, 2);
		fixture.lease.unreadySkills.addAll(List.of(1, 3, 5, 7, 9));
		try
		{
			PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, mode).status(), "Known loadout was rejected.");
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(0, fixture.lease.castCount, "A blocked or unlearned skill was issued.");
			fixture.lease.unreadySkills.remove(9);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(ready, fixture.lease.lastCast, "A ready learned action beyond the first four skills was ignored.");
		}
		finally
		{
			fixture.stop();
		}
	}

	private static void testTacticalSelfCast()
	{
		final var fixture = fixture(1);
		final var self = new SelectedSkill(8, 2);
		final var current = new AtomicBoolean(true);
		final var submitted = new AtomicInteger();
		fixture.lease.tactical = new PhantomCombatActorLease.TacticalOffense(self, false, true, current::get, submitted::incrementAndGet);
		try
		{
			fixture.startShots();
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(self, fixture.lease.selfCast, "The selected learned rank did not reach the SELF native adapter.");
			PhantomAssertions.assertEquals(1, submitted.get(), "Only the issued SELF action should be reported.");
			PhantomAssertions.assertEquals(0, fixture.lease.shotCalls + fixture.lease.attackCount + fixture.lease.castCount, "SELF selected a hostile action or spent shots.");
			current.set(false);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.selfCastCount, "Expired tactical authority allowed another SELF cast.");
		}
		finally
		{
			fixture.stop();
		}
	}

	private static void testTacticalPotion()
	{
		final var fixture = fixture(1);
		final var potion = new PhantomCombatActorLease.TacticalPotion(42, 1539, null, 3, 150, 3);
		final var current = new AtomicBoolean(true);
		final var submitted = new AtomicInteger();
		fixture.lease.tactical = new PhantomCombatActorLease.TacticalOffense(null, false, false, current::get, submitted::incrementAndGet, potion);
		try
		{
			fixture.startShots();
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(potion, fixture.lease.tacticalPotion, "The exact owned stack must reach the native item adapter.");
			PhantomAssertions.assertEquals(1, submitted.get(), "Only the accepted potion must be reported.");
			PhantomAssertions.assertEquals(0, fixture.lease.shotCalls + fixture.lease.attackCount + fixture.lease.castCount, "A potion consumed shots or renewed a hostile action.");
			current.set(false);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.tacticalPotionCount, "Expired authority allowed another use of the item.");
		}
		finally
		{
			fixture.stop();
		}
	}

	private static void testTacticalWalk()
	{
		final var fixture = fixture(1);
		final var origin = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(0, 0, 0, 0);
		final var destination = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(300, 0, 0, 0);
		final var walk = new PhantomCombatActorLease.TacticalWalk(origin, origin, destination, 100, false, true, 2, 1, 300);
		final var current = new AtomicBoolean(true);
		final var submitted = new AtomicInteger();
		fixture.lease.tactical = new PhantomCombatActorLease.TacticalOffense(null, false, false, current::get, submitted::incrementAndGet, null, walk);
		try
		{
			fixture.startShots();
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(walk, fixture.lease.tacticalWalk, "Selected walk must reach the current native lease unchanged.");
			PhantomAssertions.assertEquals(1, submitted.get(), "One witnessed MOVE should be reported.");
			PhantomAssertions.assertEquals(0, fixture.lease.shotCalls + fixture.lease.attackCount + fixture.lease.castCount + fixture.lease.spacingCount,
				"Movement started an offensive action or a competing spacing command.");
			fixture.lease.tacticalWalkOwned = true;
			fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 50, 100,
				false, false, false, false, true, 100, "MOVE_TO", 0, 0);
			fixture.lease.tactical = new PhantomCombatActorLease.TacticalOffense(null, false, false, current::get, submitted::incrementAndGet);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(0, fixture.lease.shotCalls + fixture.lease.attackCount + fixture.lease.castCount + fixture.lease.spacingCount,
				"The next PvE pulse must leave the accepted movement in place.");
			fixture.lease.tacticalWalkOwned = false;
			fixture.lease.actor = actor(100, false);
			fixture.lease.tactical = new PhantomCombatActorLease.TacticalOffense(null, false, false, current::get, submitted::incrementAndGet, null, walk);
			current.set(false);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.tacticalWalkCount, "Expired combat authority let the old route run again.");
		}
		finally
		{
			fixture.stop();
		}
	}

	private static void testArchivedPveOffensivePicker()
	{
		final String original = System.getProperty("phantom.learning.train");
		try
		{
			System.setProperty("phantom.learning.train", "true");
			final var scopeCurrent = new AtomicBoolean(true);
			final var binds = new AtomicInteger();
			final Object episodeFence = new Object();
			final var tactical = new TacticalPolicyV3(TacticalPolicyV3.Mode.SHADOW, 0, null, 20, 16, 1000, _ -> { });
			tactical.actionControlAudit131(AuditControl.STOCK_PVE, (_, _) -> null, _ -> { }, (profile, actorId, targetId) ->
			{
				if (profile != 1 || targetId != 100) { return null; }
				binds.incrementAndGet();
				return new StockAuditAuthority(episodeFence, scopeCurrent::get);
			});
			final var learning = LearningPolicy.ownedEpisodes131(tactical, "3".repeat(64));
			final var fixture = new Fixture(1, learning);
			try
			{
				final var mode = PhantomCombatMode.RANGED_MAGIC;
				final List<SelectedSkill> authored = List.of(new SelectedSkill(1, 1), new SelectedSkill(3, 1), new SelectedSkill(5, 1),
					new SelectedSkill(7, 1), new SelectedSkill(9, 1));
				fixture.capabilities = capabilities(mode, authored);
				fixture.lease.supportedSkills.addAll(List.of(1, 3, 5, 7, 9));
				fixture.lease.readinessObserver = () -> PhantomAssertions.assertTrue(Thread.holdsLock(episodeFence),
					"An S decision must hold the same fence used for episode revocation");
				fixture.lease.unreadySkills.addAll(List.of(1, 3, 5, 7));
				final var request = new PhantomCombatRequest(1, 100, mode, false, false, 30_000, fixture.token,
					PhantomCombatRequest.LearningScope.SOLO, null, fixture.token);
				final var foreign = new PhantomCombatRequest(1, 101, mode, false, false, 30_000, fixture.token,
					PhantomCombatRequest.LearningScope.SOLO, null, fixture.token);
				PhantomAssertions.assertTrue(learning.bindStockPveAudit131(foreign, fixture.lease.actor.objectId()) == null, "The archived choice escaped its bound encounter");
				PhantomAssertions.assertTrue(fixture.service.startSession(request).accepted(), "Archive PvE request rejected");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.castCount, "The archived four-slot cap admitted the fifth ready skill");
				fixture.lease.unreadySkills.removeAll(List.of(1, 3));
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(authored.getFirst(), fixture.lease.lastCast, "Archived PvE round robin did not start with the first authored skill");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(authored.get(1), fixture.lease.lastCast, "Archived PvE round robin did not advance through ready skills");
				PhantomAssertions.assertEquals(1, binds.get(), "The selector must be bound once at admission");
				scopeCurrent.set(false);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(2, fixture.lease.castCount, "A released archived scope dispatched another cast");
				PhantomAssertions.assertEquals(PhantomCombatResult.CANCELLED, fixture.service.find(1).orElseThrow().result(),
					"An expired S lease must cancel instead of switching to the heuristic");
			}
			finally { fixture.stop(); }
		}
		finally
		{
			if (original == null) { System.clearProperty("phantom.learning.train"); }
			else { System.setProperty("phantom.learning.train", original); }
		}
	}

	static void testUnlistedAcquiredPveSkill()
	{
		final var fixture = fixture(1);
		final var mode = PhantomCombatMode.RANGED_MAGIC;
		final var learned = new SelectedSkill(303, 4);
		fixture.capabilities = List.of();
		fixture.lease.acquiredPveSkills = List.of(learned);
		fixture.lease.supportedSkills.add(learned.skillId());
		fixture.lease.learnedRanks.put(learned.skillId(), learned.skillLevel());
		try
		{
			PhantomAssertions.assertTrue(fixture.start(1, mode).accepted(), "An exact acquired native skill without authored metadata could not enter combat.");
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(learned, fixture.lease.lastCast, "The acquired skill was not issued through the ordinary owner.");
			fixture.lease.supportedSkills.remove(learned.skillId());
			fixture.lease.learnedRanks.remove(learned.skillId());
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.castCount, "A stale acquired index granted a skill the actor no longer knew.");
			PhantomAssertions.assertEquals(PhantomCombatResult.UNSUPPORTED_LOADOUT, fixture.service.find(1).orElseThrow().result(), "Magic without any remaining learned skill did not fail closed.");
		}
		finally
		{
			fixture.stop();
		}
	}

	static void testPartySupportYield()
	{
		final Fixture fixture = fixture(1);
		final String owner = "party.tactic.fixture.assist_target.1";
		final var request = fixture.request(1, PhantomCombatMode.MELEE_PHYSICAL);
		final var supportStale = new AtomicBoolean();
		final var support = new PhantomCombatService.ExternalActionRequest(1, PhantomCombatService.ExternalActionKind.PARTY_SUPPORT,
			"party.tactic.fixture.heal_member.1", 10_000_000_000L, supportStale::get);
		try
		{
			final var started = fixture.service.startContentSession(request, owner);
			PhantomAssertions.assertTrue(started.accepted(), "Party combat was not admitted.");
			final long generation = started.session().generation();
			fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 50, 100,
				false, false, true, false, false, 100, "ATTACK", 0, 0);
			PhantomAssertions.assertFalse(fixture.service.requestPartySupportYield(1, generation + 1, 100, owner, support), "A stale generation could stop a newer owner.");
			PhantomAssertions.assertFalse(fixture.service.requestPartySupportYield(1, generation, 100, owner + ".foreign", support), "A foreign operation could stop the native owner.");
			PhantomAssertions.assertTrue(fixture.service.requestPartySupportYield(1, generation, 100, owner, support), "Party could not request a safe support boundary.");
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(0, fixture.lease.cancelCount, "Yield interrupted the current native attack.");
			PhantomAssertions.assertTrue(fixture.service.acquireExternalAction(support).lease() == null, "Urgent support acquired a concurrent actor owner.");
			fixture.lease.actor = actor(100, false);
			supportStale.set(true);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "A stale roster stopped the current decision.");
			fixture.capabilities = capabilities(PhantomCombatMode.MELEE_PHYSICAL, List.of(new SelectedSkill(20, 1)));
			fixture.lease.supportedSkills.add(20);
			fixture.lease.readinessObserver = () ->
			{
				supportStale.set(false);
				PhantomAssertions.assertTrue(fixture.service.requestPartySupportYield(1, generation, 100, owner, support), "Fresh authority could not renew urgent support.");
			};
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "A new attack started before pending support could take ownership.");
			PhantomAssertions.assertEquals(0, fixture.lease.castCount, "A yield admitted during skill readiness failed to prevent the newly selected cast.");
			final var competing = new PhantomCombatService.ExternalActionRequest(1, PhantomCombatService.ExternalActionKind.PARTY_TACTIC,
				"party.tactic.fixture.assist_target.1.next", support.deadlineLogicalNanos(), fixture.token);
			final var foreign = fixture.service.acquireExternalAction(competing).lease();
			if (foreign != null) { foreign.close(); }
			PhantomAssertions.assertTrue(foreign == null, "An unrelated action took the actor after the urgent handoff drained.");
			PhantomAssertions.assertTrue(fixture.service.consumeTerminal(1).isEmpty(), "A generic terminal consumer removed a pending party handoff.");
			PhantomAssertions.assertTrue(fixture.service.consumeContentTerminal(1, generation, 100, owner).isEmpty(),
				"An exact terminal consumer removed a pending party handoff.");
			fixture.backend.reject = true;
			PhantomAssertions.assertEquals(PhantomCombatService.ExternalActionStatus.REJECTED_ACTOR,
				fixture.service.acquirePartySupportHandoff(generation, 100, support).status(), "Transient actor rejection was not reported.");
			fixture.backend.reject = false;
			PhantomAssertions.assertTrue(fixture.service.partySupportHandoffReady(generation, 100, support), "Transient acquisition failure discarded the exact handoff.");
			final var lease = fixture.service.acquirePartySupportHandoff(generation, 100, support).lease();
			PhantomAssertions.assertTrue(lease != null, "Party support was blocked after the old session drained.");
			PhantomAssertions.assertTrue(fixture.service.consumeContentTerminal(1, generation, 100, owner).isPresent(), "The old session did not drain.");
			lease.close();
			PhantomAssertions.assertTrue(fixture.service.acquirePartySupportHandoff(generation, 100, support).lease() == null,
				"The retired combat generation admitted the same handoff twice.");
		}
		finally
		{
			fixture.stop();
		}
	}

	static void testPartyAreaOwner()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.areaSkill = new SelectedSkill(104, 2);
		fixture.lease.learnedRanks.put(104, 2);
		fixture.lease.shotOutcome = ShotOutcome.ACTIVATED;
		final var request = new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, true, false, 30000,
			fixture.token, PhantomCombatRequest.LearningScope.NONE, new PhantomCombatRequest.PartyRoles(Set.of(10, 11, 12), 1, 1, 1), () -> true);
		try
		{
			PhantomAssertions.assertTrue(fixture.service.startContentSession(request, "party.tactic.area.contract").accepted(), "Party owner did not admit the primary.");
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.areaAttempts, "The lawful learned area alternative did not reach the current owner.");
			PhantomAssertions.assertEquals(0, fixture.lease.shotCalls, "Refused stock area list prepared paid shots.");
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.areaAttempts, "Refused area did not yield its next decision to ordinary attacks.");
			PhantomAssertions.assertEquals(1, fixture.lease.shotCalls, "Ordinary fallback did not retain its normal shot path.");
			fixture.clock.set(2_000_000_000L);
			fixture.lease.partyControl = true;
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.lease.areaAttempts, "Area attack was offered against preserved control.");
			PhantomAssertions.assertEquals(1, fixture.lease.shotCalls, "Protected control still consumed an attack shot.");
			fixture.lease.partyControl = false;
			fixture.lease.areaOutcome = ActionOutcome.ISSUED;
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(2, fixture.lease.areaAttempts, "An ordinary owner could not reconsider the area after control ended.");
			PhantomAssertions.assertTrue(fixture.lease.areaAuthority.getAsBoolean(), "An admitted cast lost its original owner at publication.");
			fixture.cancelled.set(true);
			PhantomAssertions.assertFalse(fixture.lease.areaAuthority.getAsBoolean(), "Revoking the party plan did not close the delayed area effect.");
		}
		finally
		{
			fixture.stop();
		}
	}

	static void testRetreatDrainsNativeCast()
	{
		final var fixture = fixture(1);
		try
		{
			PhantomAssertions.assertTrue(fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).accepted(), "Retreat fixture was not admitted.");
			fixture.lease.actor = new ActorSnapshot(10, 88, 0, 10, 100, 100, 100, 50, 100,
				false, false, false, true, false, 100, "CAST", 20, 1);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(PhantomCombatPhase.RETREATING, fixture.service.find(1).orElseThrow().phase(), "Retreat abandoned a native cast instead of draining it.");
			PhantomAssertions.assertEquals(0, fixture.lease.cancelCount, "Retreat cancelled a cast before it settled.");
			fixture.lease.actor = actor(10, false);
			fixture.lease.pendingCast = true;
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(PhantomCombatPhase.RETREATING, fixture.service.find(1).orElseThrow().phase(), "A queued native cast did not hold the retreat boundary.");
			fixture.lease.pendingCast = false;
			fixture.lease.retreatOutcome = ActionOutcome.ISSUED;
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(PhantomCombatPhase.RETREATING, fixture.service.find(1).orElseThrow().phase(), "Native cast completion did not resume retreat.");
			PhantomAssertions.assertTrue(fixture.lease.returnAuthority.getAsBoolean(), "The active ordinary retreat did not own the learned Return alternative.");
			fixture.cancelled.set(true);
			PhantomAssertions.assertFalse(fixture.lease.returnAuthority.getAsBoolean(), "A cancelled plan retained authority to publish a Return effect.");
		}
		finally
		{
			fixture.stop();
		}
	}

	private static void testResolverVariants()
	{
		final Fixture fixture = fixture(1);
		fixture.capabilities = List.of(
			new CapabilityEvidence(PhantomCombatMode.RANGED_MAGIC.capabilityKey(), "high-rank-unsupported", 1000, List.of(new SelectedSkill(20, 1))),
			new CapabilityEvidence(PhantomCombatMode.RANGED_MAGIC.capabilityKey(), "lower-rank-supported", 100, List.of(new SelectedSkill(21, 1))));
		fixture.lease.supportedSkills.add(21);
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.RANGED_MAGIC).status(), "Resolver stopped at the first unsupported variant or treated rank as final suitability.");
		PhantomAssertions.assertEquals(1, fixture.service.find(1).orElseThrow().selectedSkills(), "Resolver did not retain the supported sibling variant.");
		fixture.stop();
	}

	private static void testThreatAddition()
	{
		final PhantomCombatThreatTable table = new PhantomCombatThreatTable(32);
		table.observe(1, 10, 0, false);
		table.observe(1, 5, 0, false);
		PhantomAssertions.assertEquals(15L, table.snapshot(0).get(0).threatValue(), "Threat addition changed.");
	}

	private static void testThreatDecay()
	{
		final PhantomCombatThreatTable table = new PhantomCombatThreatTable(32);
		table.observe(1, 10, 0, false);
		PhantomAssertions.assertEquals(8L, table.snapshot(2_000_000_000L).get(0).threatValue(), "Threat decay changed.");
	}

	private static void testThreatExplicitTie()
	{
		final PhantomCombatThreatTable table = new PhantomCombatThreatTable(32);
		table.observe(2, 10, 0, false);
		table.observe(3, 10, 0, true);
		PhantomAssertions.assertEquals(3, table.highest(0).orElseThrow(), "Explicit target did not win a threat tie.");
	}

	private static void testThreatObjectIdTie()
	{
		final PhantomCombatThreatTable table = new PhantomCombatThreatTable(32);
		table.observe(2, 10, 0, false);
		table.observe(1, 10, 0, false);
		PhantomAssertions.assertEquals(1, table.highest(0).orElseThrow(), "Lower object ID did not win a threat tie.");
	}

	private static void testThreatEviction()
	{
		final PhantomCombatThreatTable table = new PhantomCombatThreatTable(2);
		table.observe(1, 1, 0, false);
		table.observe(2, 2, 0, false);
		table.observe(3, 3, 0, false);
		PhantomAssertions.assertEquals(2, table.size(), "Threat table exceeded capacity.");
		PhantomAssertions.assertEquals(1L, table.evictions(), "Threat eviction was not recorded.");
	}

	private static void testThreatOverflow()
	{
		final PhantomCombatThreatTable table = new PhantomCombatThreatTable(2);
		table.observe(1, Long.MAX_VALUE, 0, false);
		table.observe(1, Long.MAX_VALUE, 0, false);
		PhantomAssertions.assertTrue(table.snapshot(0).get(0).threatValue() > 0, "Threat overflow wrapped negative.");
	}

	private static void testSessionCapacity()
	{
		final Fixture fixture = fixture(1);
		fixture.backend.leases.put(2L, new FakeLease());
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "First session failed.");
		PhantomAssertions.assertEquals(StartStatus.REJECTED_CAPACITY, fixture.start(2, PhantomCombatMode.MELEE_PHYSICAL).status(), "Session capacity was exceeded.");
		fixture.stop();
	}

	private static void testOneSession()
	{
		final Fixture fixture = fixture(2);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		PhantomAssertions.assertEquals(StartStatus.REJECTED_EXISTING, fixture.start(1, PhantomCombatMode.RANGED_PHYSICAL).status(), "Different second session for one profile was accepted.");
		fixture.stop();
	}

	private static void testIdempotentStart()
	{
		final Fixture fixture = fixture(1);
		final PhantomCombatRequest request = fixture.request(1, PhantomCombatMode.MELEE_PHYSICAL);
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.service.startSession(request).status(), "Initial session failed.");
		PhantomAssertions.assertEquals(StartStatus.IDEMPOTENT, fixture.service.startSession(request).status(), "Identical session was not idempotent.");
		PhantomAssertions.assertEquals(1, fixture.backend.acquireCount, "Idempotent start acquired a second lease.");
		fixture.stop();
	}

	private static void testDifferentStart()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		PhantomAssertions.assertEquals(StartStatus.REJECTED_EXISTING, fixture.service.startSession(new PhantomCombatRequest(1, 101, PhantomCombatMode.MELEE_PHYSICAL, false, false, 30_000, fixture.token)).status(), "Different target replaced an active session.");
		fixture.stop();
	}

	private static void testLeaseRejection()
	{
		final Fixture fixture = fixture(1);
		fixture.backend.reject = true;
		PhantomAssertions.assertEquals(StartStatus.REJECTED_ACTOR, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "Missing actor lease was accepted.");
	}

	private static void testTargetRejection()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.target = target(false, false);
		PhantomAssertions.assertEquals(StartStatus.REJECTED_TARGET, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "Forbidden target was accepted.");
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Rejected target leaked its lease.");
	}

	private static void testStartCancelled()
	{
		final Fixture fixture = fixture(1);
		fixture.cancelled.set(true);
		PhantomAssertions.assertEquals(StartStatus.CANCELLED, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "Cancelled plan started combat.");
	}

	private static void testAttackPulse()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "Combat pulse did not issue attack.");
		PhantomAssertions.assertEquals(PhantomCombatPhase.FIGHTING, fixture.service.find(1).orElseThrow().phase(), "Combat did not enter FIGHTING.");
		fixture.stop();
	}

	private static void testCastPulse()
	{
		final Fixture fixture = fixture(1);
		fixture.capabilities = capabilities(PhantomCombatMode.RANGED_MAGIC, List.of(new SelectedSkill(20, 1)));
		fixture.lease.supportedSkills.add(20);
		fixture.start(1, PhantomCombatMode.RANGED_MAGIC);
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1, fixture.lease.castCount, "Magic pulse did not issue CAST.");
		fixture.stop();
	}

	private static void testActionCoalescing()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.attackOutcome = ActionOutcome.ALREADY_OWNED;
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "Coalesced attack did not observe ownership.");
		PhantomAssertions.assertEquals(0L, fixture.service.metrics().normalAttacks(), "Already-owned attack was recorded as newly issued.");
		fixture.stop();
	}

	private static void testShotActivated()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.shotOutcome = ShotOutcome.ACTIVATED;
		fixture.startShots();
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1L, fixture.service.metrics().shotsActivated(), "Activated shot metric changed.");
		fixture.stop();
	}

	private static void testShotUnavailable()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.shotOutcome = ShotOutcome.UNAVAILABLE;
		fixture.startShots();
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1L, fixture.service.metrics().shotsUnavailable(), "Unavailable shot metric changed.");
		PhantomAssertions.assertEquals(1, fixture.lease.attackCount, "Unavailable shot prevented normal attack.");
		fixture.stop();
	}

	private static void testShotFailure()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.shotOutcome = ShotOutcome.FAILED;
		fixture.startShots();
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(1L, fixture.service.metrics().shotsFailed(), "Shot failure metric changed.");
		fixture.stop();
	}

	private static void testLowHp()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.actor = actor(15, false);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.LOW_HP_STOPPED);
	}

	private static void testPlayerDeath()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.lease.actor = actor(0, true);
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.PLAYER_DEAD);
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Player death leaked the actor lease.");
	}

	private static void testTargetDeath()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.lease.target = target(true, true);
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.VICTORY);
	}

	private static void testTargetLoss()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.lease.target = null;
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.TARGET_LOST);
	}

	private static void testTimeout()
	{
		final Fixture fixture = fixture(1);
		fixture.service.startSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, false, 1000, fixture.token));
		fixture.clock.set(1_000_000_002L);
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.TIMEOUT);
	}

	private static void testTokenCancellation()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.cancelled.set(true);
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.CANCELLED);
	}

	private static void testLootVictory()
	{
		final Fixture fixture = fixture(1);
		fixture.service.startSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, true, 30_000, fixture.token));
		fixture.lease.target = target(true, true);
		fixture.lease.loot = List.of(new LootCandidate(500, 57, 1, 0));
		fixture.dispatcher.runNext();
		fixture.dispatcher.runNext();
		fixture.lease.lootObservation = LootObservation.ACQUIRED_BY_ACTOR;
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.VICTORY_LOOTED);
	}

	private static void testLootBlocked()
	{
		final Fixture fixture = fixture(1);
		fixture.service.startSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, true, 30_000, fixture.token));
		fixture.lease.target = target(true, true);
		fixture.lease.loot = List.of(new LootCandidate(500, 57, 1, 0));
		fixture.lease.pickupOutcome = ActionOutcome.REJECTED;
		fixture.dispatcher.runNext();
		fixture.dispatcher.runNext();
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.VICTORY_LOOT_BLOCKED);
	}

	private static void testLootPickupInProgress()
	{
		final Fixture fixture = fixture(1);
		fixture.service.startSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, false, true, 30_000, fixture.token));
		fixture.lease.target = target(true, true);
		fixture.lease.loot = List.of(new LootCandidate(500, 57, 1, 0));
		fixture.dispatcher.runNext();
		fixture.dispatcher.runNext();
		fixture.dispatcher.runNext();
		PhantomAssertions.assertEquals(PhantomCombatPhase.LOOTING, fixture.service.find(1).orElseThrow().phase(), "In-flight canonical pickup was completed before World removal.");
		fixture.lease.lootObservation = LootObservation.ACQUIRED_BY_ACTOR;
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.VICTORY_LOOTED);
	}

	private static void testBackendException()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.lease.throwOnSnapshot = true;
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.BACKEND_FAILURE);
	}

	private static void testDispatchFailure()
	{
		final Fixture fixture = fixture(1);
		fixture.dispatcher.reject = true;
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		assertTerminal(fixture, PhantomCombatResult.BACKEND_FAILURE);
		PhantomAssertions.assertEquals(0, fixture.service.snapshot().currentWorkers(), "Dispatch failure retained worker ownership.");
	}

	private static void testOneWorker()
	{
		final Fixture fixture = fixture(4);
		fixture.backend.leases.put(2L, new FakeLease());
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.start(2, PhantomCombatMode.MELEE_PHYSICAL);
		PhantomAssertions.assertEquals(1, fixture.service.snapshot().currentWorkers(), "More than one shared worker was claimed.");
		PhantomAssertions.assertEquals(1, fixture.dispatcher.dispatches, "A per-profile worker was scheduled.");
		fixture.stop();
	}

	private static void testStop()
	{
		final Fixture fixture = fixture(1);
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.service.beginStop();
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Stop did not release the combat lease.");
		PhantomAssertions.assertEquals(0, fixture.service.snapshot().currentWorkers(), "Stop did not cancel the scheduled shared worker.");
		PhantomAssertions.assertTrue(fixture.service.finishStop(), "Quiescent combat service did not stop.");
	}

	private static void testTerminalConsume()
	{
		final Fixture fixture = fixture(1);
		try
		{
			final var first = fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
			PhantomAssertions.assertEquals(StartStatus.ACCEPTED, first.status(), "Initial session did not start.");
			fixture.lease.target = target(true, true);
			fixture.dispatcher.runNext();
			PhantomAssertions.assertEquals(1, fixture.service.snapshot().terminalSessions(), "Terminal result was not retained.");
			PhantomAssertions.assertEquals(StartStatus.REJECTED_EXISTING, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "New session bypassed terminal consumption.");
			PhantomAssertions.assertTrue(PhantomLearning001ShadowNative.readyForSoloSession(fixture.service, 1), "SHADOW runner could not release a completed terminal slot.");
			PhantomAssertions.assertTrue(fixture.service.find(1).isEmpty(), "Consumed terminal slot remained.");
			fixture.lease.target = target(false, true);
			final var second = fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
			PhantomAssertions.assertEquals(StartStatus.ACCEPTED, second.status(), "Next session did not start after terminal consumption.");
			PhantomAssertions.assertTrue(second.session().generation() > first.session().generation(), "Next encounter reused the previous generation.");
			PhantomAssertions.assertFalse(PhantomLearning001ShadowNative.readyForSoloSession(fixture.service, 1), "SHADOW runner tried to replace an active session.");
		}
		finally { fixture.stop(); }
	}

	private static void testRespawn()
	{
		final Fixture fixture = fixture(1);
		fixture.lease.respawnOutcome = RespawnOutcome.COMPLETED;
		PhantomAssertions.assertEquals(RespawnOutcome.COMPLETED, fixture.service.respawnTown(new PhantomRespawnRequest(1, fixture.token)), "Respawn outcome was not propagated.");
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Respawn action lease leaked.");
		fixture.service.beginStop();
		PhantomAssertions.assertTrue(fixture.service.finishStop(), "Idle respawn fixture did not stop.");
	}

	private static void testObservationBound()
	{
		final Fixture fixture = fixture(1);
		final List<ThreatObservation> observations = new ArrayList<>();
		for (int index = 0; index < 17; index++)
		{
			observations.add(new ThreatObservation(index + 200, 1));
		}
		fixture.lease.attackers = observations;
		fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL);
		fixture.dispatcher.runNext();
		assertTerminal(fixture, PhantomCombatResult.BACKEND_FAILURE);
	}

	private static void testCancelWaitsForPulse() throws Exception
	{
		final Fixture fixture = fixture(1);
		PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "In-flight cancellation fixture did not start.");
		fixture.lease.snapshotEntered = new CountDownLatch(1);
		fixture.lease.snapshotRelease = new CountDownLatch(1);
		final AtomicReference<Throwable> pulseFailure = new AtomicReference<>();
		final Thread pulse = new Thread(() ->
		{
			try
			{
				fixture.dispatcher.runNext();
			}
			catch (Throwable throwable)
			{
				pulseFailure.set(throwable);
			}
		}, "Task012-combat-pulse");
		final AtomicBoolean cancelReturned = new AtomicBoolean();
		final AtomicReference<CancelStatus> cancelResult = new AtomicReference<>();
		final AtomicReference<Throwable> cancelFailure = new AtomicReference<>();
		final CountDownLatch cancelEntered = new CountDownLatch(1);
		final Thread cancel = new Thread(() ->
		{
			cancelEntered.countDown();
			try
			{
				cancelResult.set(fixture.service.cancel(1));
			}
			catch (Throwable throwable)
			{
				cancelFailure.set(throwable);
			}
			finally
			{
				cancelReturned.set(true);
			}
		}, "Task012-combat-cancel");
		try
		{
			pulse.start();
			await(fixture.lease.snapshotEntered, "Shared pulse did not enter the actor lease.");
			cancel.start();
			await(cancelEntered, "Cancellation thread did not start.");
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
			while ((fixture.service.find(1).orElseThrow().result() != PhantomCombatResult.CANCELLED) && (System.nanoTime() < deadline))
			{
				Thread.yield();
			}
			PhantomAssertions.assertEquals(PhantomCombatResult.CANCELLED, fixture.service.find(1).orElseThrow().result(), "Cancellation did not publish its terminal result.");
			PhantomAssertions.assertFalse(cancelReturned.get(), "Cancellation returned while the shared pulse still owned the actor.");
			PhantomAssertions.assertEquals(0, fixture.lease.closeCount, "Cancellation closed the actor lease during an in-flight pulse.");
		}
		finally
		{
			fixture.lease.snapshotRelease.countDown();
			pulse.join(TimeUnit.SECONDS.toMillis(5));
			cancel.join(TimeUnit.SECONDS.toMillis(5));
		}
		PhantomAssertions.assertFalse(pulse.isAlive() || cancel.isAlive(), "In-flight cancellation threads did not terminate.");
		if (pulseFailure.get() != null)
		{
			throw new AssertionError("Shared pulse failed.", pulseFailure.get());
		}
		if (cancelFailure.get() != null)
		{
			throw new AssertionError("Cancellation failed.", cancelFailure.get());
		}
		PhantomAssertions.assertEquals(CancelStatus.CANCELLED_CLEAN, cancelResult.get(), "Exact in-flight cancellation was not accepted.");
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "In-flight cancellation did not release the actor lease exactly once.");
		PhantomAssertions.assertEquals(0, fixture.service.snapshot().actorLeases(), "In-flight cancellation retained actor ownership.");
		PhantomAssertions.assertTrue(fixture.service.consumeTerminal(1).isPresent(), "Cancelled terminal session was not consumable.");
		fixture.service.beginStop();
		PhantomAssertions.assertTrue(fixture.service.finishStop(), "In-flight cancellation fixture did not stop.");
	}

	private static void testDispatchFailureReservedStart() throws Exception
	{
		final Fixture fixture = fixture(2);
		final FakeLease secondLease = new FakeLease();
		fixture.backend.leases.put(2L, secondLease);
		fixture.backend.blockingProfileId = 2;
		fixture.backend.acquireEntered = new CountDownLatch(1);
		fixture.backend.acquireRelease = new CountDownLatch(1);
		final AtomicReference<PhantomCombatService.StartResult> secondResult = new AtomicReference<>();
		final AtomicReference<Throwable> secondFailure = new AtomicReference<>();
		final Thread secondStart = new Thread(() ->
		{
			try
			{
				secondResult.set(fixture.start(2, PhantomCombatMode.MELEE_PHYSICAL));
			}
			catch (Throwable throwable)
			{
				secondFailure.set(throwable);
			}
		}, "Task012-combat-reserved-start");
		try
		{
			secondStart.start();
			await(fixture.backend.acquireEntered, "Second session did not reserve before dispatch failure.");
			fixture.dispatcher.reject = true;
			PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL).status(), "Primary dispatch-failure session was not initially accepted.");
		}
		finally
		{
			fixture.backend.acquireRelease.countDown();
			secondStart.join(TimeUnit.SECONDS.toMillis(5));
		}
		PhantomAssertions.assertFalse(secondStart.isAlive(), "Reserved start did not reconcile after dispatch failure.");
		if (secondFailure.get() != null)
		{
			throw new AssertionError("Reserved start failed unexpectedly.", secondFailure.get());
		}
		PhantomAssertions.assertEquals(StartStatus.CANCELLED, secondResult.get().status(), "Terminalized reserved session was published.");
		PhantomAssertions.assertEquals(1, secondLease.closeCount, "Rejected reserved session did not release its unowned lease.");
		PhantomAssertions.assertTrue(fixture.service.find(2).isEmpty(), "Rejected reserved session remained retained.");
		PhantomAssertions.assertEquals(0, fixture.service.snapshot().actorLeases(), "Dispatch failure retained actor ownership.");
		PhantomAssertions.assertTrue(fixture.service.consumeTerminal(1).isPresent(), "Primary dispatch-failure result was not consumable.");
		PhantomAssertions.assertEquals(0, fixture.service.metrics().currentSessions(), "Dispatch-failure reconciliation underflowed or retained current-session metrics.");
		fixture.service.beginStop();
		PhantomAssertions.assertTrue(fixture.service.finishStop(), "Dispatch-failure reconciliation fixture did not stop.");
	}

	private static void testCancelWaitsForStart() throws Exception
	{
		final Fixture fixture = fixture(1);
		fixture.backend.blockingProfileId = 1;
		fixture.backend.acquireEntered = new CountDownLatch(1);
		fixture.backend.acquireRelease = new CountDownLatch(1);
		final AtomicReference<PhantomCombatService.StartResult> startResult = new AtomicReference<>();
		final AtomicReference<Throwable> startFailure = new AtomicReference<>();
		final Thread start = new Thread(() ->
		{
			try
			{
				startResult.set(fixture.start(1, PhantomCombatMode.MELEE_PHYSICAL));
			}
			catch (Throwable throwable)
			{
				startFailure.set(throwable);
			}
		}, "Task012-combat-in-flight-start");
		final AtomicBoolean cancelReturned = new AtomicBoolean();
		final AtomicReference<CancelStatus> cancelResult = new AtomicReference<>();
		final Thread cancel = new Thread(() ->
		{
			cancelResult.set(fixture.service.cancel(1));
			cancelReturned.set(true);
		}, "Task012-combat-start-cancel");
		try
		{
			start.start();
			await(fixture.backend.acquireEntered, "Combat start did not reserve before cancellation.");
			cancel.start();
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
			while (fixture.service.find(1).map(snapshot -> snapshot.result() != PhantomCombatResult.CANCELLED).orElse(true) && (System.nanoTime() < deadline))
			{
				Thread.yield();
			}
			PhantomAssertions.assertEquals(PhantomCombatResult.CANCELLED, fixture.service.find(1).orElseThrow().result(), "Cancellation did not terminalize the reserved start.");
			PhantomAssertions.assertFalse(cancelReturned.get(), "Cancellation returned before in-flight start ownership reconciled.");
			PhantomAssertions.assertEquals(0, fixture.lease.closeCount, "Cancellation closed an actor lease before acquisition completed.");
		}
		finally
		{
			fixture.backend.acquireRelease.countDown();
			start.join(TimeUnit.SECONDS.toMillis(5));
			cancel.join(TimeUnit.SECONDS.toMillis(5));
		}
		PhantomAssertions.assertFalse(start.isAlive() || cancel.isAlive(), "In-flight start cancellation threads did not terminate.");
		if (startFailure.get() != null)
		{
			throw new AssertionError("In-flight start failed unexpectedly.", startFailure.get());
		}
		PhantomAssertions.assertEquals(StartStatus.CANCELLED, startResult.get().status(), "Cancelled reserved start was published.");
		PhantomAssertions.assertEquals(CancelStatus.CANCELLED_CLEAN, cancelResult.get(), "Reserved start cancellation was not accepted.");
		PhantomAssertions.assertEquals(1, fixture.lease.closeCount, "Cancelled reserved start did not release its acquired lease.");
		PhantomAssertions.assertTrue(fixture.service.find(1).isEmpty(), "Cancelled reserved start retained a terminal slot.");
		PhantomAssertions.assertEquals(0, fixture.service.snapshot().actorLeases(), "Cancelled reserved start retained actor ownership.");
		PhantomAssertions.assertEquals(0, fixture.service.metrics().currentSessions(), "Cancelled reserved start changed current-session metrics.");
		fixture.service.beginStop();
		PhantomAssertions.assertTrue(fixture.service.finishStop(), "In-flight start cancellation fixture did not stop.");
	}

	private static void await(CountDownLatch latch, String message) throws InterruptedException
	{
		PhantomAssertions.assertTrue(latch.await(5, TimeUnit.SECONDS), message);
	}

	private static void assertTerminal(Fixture fixture, PhantomCombatResult expected)
	{
		final var snapshot = fixture.service.find(1).orElseThrow();
		PhantomAssertions.assertEquals(PhantomCombatPhase.TERMINAL, snapshot.phase(), "Session did not become terminal.");
		PhantomAssertions.assertEquals(expected, snapshot.result(), "Terminal result changed.");
	}

	private static Fixture fixture(int capacity)
	{
		return new Fixture(capacity);
	}

	private static List<CapabilityEvidence> capabilities(PhantomCombatMode mode, List<SelectedSkill> skills)
	{
		return List.of(new CapabilityEvidence(mode.capabilityKey(), 900, skills));
	}

	private static ActorSnapshot actor(double hp, boolean dead)
	{
		return new ActorSnapshot(10, 88, 0, hp, 100, 100, 100, 50, 100, dead, dead, false, false, false, 0, "IDLE", 0, 0);
	}

	private static TargetSnapshot target(boolean dead, boolean valid)
	{
		return new TargetSnapshot(100, 20001, 0, dead ? 0 : 100, 100, dead, dead, valid, valid, false, valid, valid, 10, false, valid);
	}

	private static final class Fixture
	{
		private final AtomicLong clock = new AtomicLong(1);
		private final AtomicBoolean cancelled = new AtomicBoolean();
		private final org.l2jmobius.gameserver.phantoms.decision.PhantomCancellationToken token = cancelled::get;
		private final ManualDispatcher dispatcher = new ManualDispatcher();
		private final FakeBackend backend = new FakeBackend();
		private final FakeLease lease = new FakeLease();
		private List<CapabilityEvidence> capabilities = capabilities(PhantomCombatMode.MELEE_PHYSICAL, List.of());
		private final PhantomCombatService service;

		private Fixture(int capacity)
		{
			this(capacity, LearningPolicy.OFF);
		}

		private Fixture(int capacity, LearningPolicy learning)
		{
			backend.leases.put(1L, lease);
			final PhantomCombatCapabilityResolver resolver = new PhantomCombatCapabilityResolver(_ -> capabilities);
			service = new PhantomCombatService(backend, resolver, PhantomCombatPolicy.productionDefaults(capacity), new PhantomCombatMetrics(), clock::get, dispatcher);
			service.installLearning(learning);
			service.start();
		}

		private PhantomCombatRequest request(long profileId, PhantomCombatMode mode)
		{
			return new PhantomCombatRequest(profileId, 100, mode, false, false, 30_000, token);
		}

		private PhantomCombatService.StartResult start(long profileId, PhantomCombatMode mode)
		{
			return service.startSession(request(profileId, mode));
		}

		private void startShots()
		{
			service.startSession(new PhantomCombatRequest(1, 100, PhantomCombatMode.MELEE_PHYSICAL, true, false, 30_000, token));
		}

		private void stop()
		{
			service.beginStop();
			if (dispatcher.next != null)
			{
				dispatcher.runNext();
			}
			PhantomAssertions.assertTrue(service.finishStop(), "Combat fixture did not stop.");
			PhantomAssertions.assertEquals(ServiceState.STOPPED, service.snapshot().state(), "Combat fixture state changed.");
		}
	}

	private static final class ManualDispatcher implements PhantomCombatService.Dispatcher
	{
		private Runnable next;
		private ManualHandle handle;
		private int dispatches;
		private boolean reject;

		@Override
		public DispatchResult dispatch(Runnable runnable, long delayMillis)
		{
			if (reject)
			{
				throw new IllegalStateException("injected dispatch rejection");
			}
			PhantomAssertions.assertEquals(250L, delayMillis, "Combat worker delay changed.");
			PhantomAssertions.assertTrue(next == null, "More than one worker was scheduled.");
			next = runnable;
			handle = new ManualHandle(this);
			dispatches++;
			return DispatchResult.accepted(handle);
		}

		private void runNext()
		{
			final Runnable runnable = next;
			PhantomAssertions.assertTrue(runnable != null, "No combat worker was scheduled.");
			next = null;
			final ManualHandle exactHandle = handle;
			handle = null;
			exactHandle.run(runnable);
		}
	}

	private static final class ManualHandle implements DispatchHandle
	{
		private final ManualDispatcher _owner;
		private DispatchState _state = DispatchState.SCHEDULED;

		private ManualHandle(ManualDispatcher owner)
		{
			_owner = owner;
		}

		private void run(Runnable runnable)
		{
			_state = DispatchState.RUNNING;
			try
			{
				runnable.run();
			}
			finally
			{
				_state = DispatchState.FINISHED;
			}
		}

		@Override
		public boolean cancelIfNotStarted()
		{
			if ((_state != DispatchState.SCHEDULED) || (_owner.handle != this))
			{
				return false;
			}
			_owner.next = null;
			_owner.handle = null;
			_state = DispatchState.CANCELLED;
			return true;
		}

		@Override
		public DispatchState state()
		{
			return _state;
		}
	}

	private static final class FakeBackend implements PhantomCombatBackend
	{
		private final Map<Long, FakeLease> leases = new HashMap<>();
		private boolean reject;
		private long blockingProfileId;
		private CountDownLatch acquireEntered;
		private CountDownLatch acquireRelease;
		private int acquireCount;

		@Override
		public PhantomCombatActorLease tryAcquireActor(long profileId)
		{
			acquireCount++;
			if ((profileId == blockingProfileId) && (acquireEntered != null) && (acquireRelease != null))
			{
				acquireEntered.countDown();
				try
				{
					acquireRelease.await();
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Interrupted while acquiring the test actor lease.", e);
				}
			}
			return reject ? null : leases.get(profileId);
		}
	}

	private static final class FakeLease implements PhantomCombatActorLease
	{
		private ActorSnapshot actor = actor(100, false);
		private TargetSnapshot target = target(false, true);
		private final Set<Integer> supportedSkills = new HashSet<>();
		private final Set<Integer> unreadySkills = new HashSet<>();
		private List<SelectedSkill> acquiredPveSkills = List.of();
		private Runnable readinessObserver = () -> { };
		private boolean pendingCast;
		private SelectedSkill areaSkill;
		private int areaAttempts;
		private int shotCalls;
		private boolean partyControl;
		private ActionOutcome areaOutcome = ActionOutcome.UNAVAILABLE;
		private java.util.function.BooleanSupplier areaAuthority = () -> false;
		private final Map<Integer, Integer> learnedRanks = new HashMap<>();
		private SelectedSkill lastCast;
		private TacticalOffense tactical;
		private SelectedSkill selfCast;
		private int selfCastCount;
		private TacticalPotion tacticalPotion;
		private int tacticalPotionCount;
		private TacticalWalk tacticalWalk;
		private int tacticalWalkCount;
		private boolean tacticalWalkOwned;
		private ActionOutcome spacingOutcome = ActionOutcome.UNAVAILABLE;
		private int spacingCount;
		private int healingCalls;
		private ActionOutcome retreatOutcome = ActionOutcome.REJECTED;
		private java.util.function.BooleanSupplier returnAuthority = () -> false;

		@Override
		public List<PartyAreaChoice> partyAreaChoices(PhantomCombatRequest request, java.util.function.BooleanSupplier current)
		{
			return areaSkill == null ? List.of() : List.of(new PartyAreaChoice(areaSkill, 3, true, atPublication ->
			{
				areaAuthority = current;
				areaAttempts++;
				if (!current.getAsBoolean()) { return ActionOutcome.REJECTED; }
				if (areaOutcome == ActionOutcome.ISSUED && atPublication != null) { atPublication.run(); }
				return areaOutcome;
			}));
		}

		@Override public boolean preservePartyControl(int targetId) { return partyControl; }

		@Override
		public TacticalOffense tacticalOffense(int opponentId, int targetId, boolean pvp, PhantomCombatMode mode, boolean canSpendMp, boolean normalAttack)
		{
			return tactical;
		}

		@Override
		public ActionOutcome castTacticalSelf(int targetObjectId, SelectedSkill skill, java.util.function.BooleanSupplier current)
		{
			if (targetObjectId != target.objectId() || !current.getAsBoolean()) { return ActionOutcome.REJECTED; }
			selfCast = skill;
			selfCastCount++;
			return ActionOutcome.ISSUED;
		}

		@Override public ActionOutcome useTacticalPotion(TacticalPotion potion,
			java.util.function.BooleanSupplier current)
		{
			if (!current.getAsBoolean()) { return ActionOutcome.REJECTED; }
			tacticalPotion = potion;
			tacticalPotionCount++;
			return ActionOutcome.ISSUED;
		}

		@Override public ActionOutcome useTacticalWalk(TacticalWalk walk, java.util.function.BooleanSupplier current)
		{
			if (!current.getAsBoolean()) { return ActionOutcome.REJECTED; }
			tacticalWalk = walk;
			tacticalWalkCount++;
			return ActionOutcome.ISSUED;
		}

		@Override public boolean ownsTacticalWalk() { return tacticalWalkOwned; }

		@Override public boolean useHealingPotion() { healingCalls++; return false; }
		public ActionOutcome retreatFrom(int targetObjectId) { return retreatOutcome; }
		@Override public ActionOutcome retreatFrom(int targetObjectId, java.util.function.BooleanSupplier authority)
		{
			returnAuthority = authority;
			return retreatFrom(targetObjectId);
		}

		@Override
		public ActionOutcome maintainRangedSpacing(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
		{
			spacingCount++;
			return spacingOutcome;
		}
		private List<ThreatObservation> attackers = List.of();
		private List<LootCandidate> loot = List.of();
		private LootObservation lootObservation = LootObservation.PENDING;
		private ShotOutcome shotOutcome = ShotOutcome.UNAVAILABLE;
		private ActionOutcome attackOutcome = ActionOutcome.ISSUED;
		private ActionOutcome castOutcome = ActionOutcome.ISSUED;
		private ActionOutcome pickupOutcome = ActionOutcome.ISSUED;
		private RespawnOutcome respawnOutcome = RespawnOutcome.REJECTED;
		private boolean throwOnSnapshot;
		private CountDownLatch snapshotEntered;
		private CountDownLatch snapshotRelease;
		private int attackCount;
		private int castCount;
		private int closeCount;
		private int cancelCount;
		private PhantomOwnedAction cancelledAction;
		private SelectedSkill aggression;
		private int aggressionCount;

		@Override
		public java.util.Optional<SelectedSkill> npcAggroSkill(int targetObjectId)
		{
			return java.util.Optional.ofNullable(aggression);
		}

		@Override
		public ActionOutcome castNpcAggro(int targetObjectId, SelectedSkill selected)
		{
			if (!selected.equals(aggression))
			{
				return ActionOutcome.REJECTED;
			}
			aggressionCount++;
			return ActionOutcome.ISSUED;
		}

		@Override
		public ActorSnapshot actorSnapshot()
		{
			if (throwOnSnapshot)
			{
				throw new IllegalStateException("injected backend failure");
			}
			if ((snapshotEntered != null) && (snapshotRelease != null))
			{
				snapshotEntered.countDown();
				try
				{
					snapshotRelease.await();
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Interrupted during the test actor snapshot.", e);
				}
			}
			return actor;
		}

		@Override
		public TargetSnapshot targetSnapshot(int targetObjectId)
		{
			return target;
		}

		@Override
		public boolean supportsSkill(SelectedSkill skill, PhantomCombatMode mode)
		{
			return supportedSkills.contains(skill.skillId()) && (!learnedRanks.containsKey(skill.skillId()) || (learnedRanks.get(skill.skillId()) == skill.skillLevel()));
		}

		@Override
		public int knownSkillLevel(int skillId)
		{
			return learnedRanks.getOrDefault(skillId, 0);
		}

		@Override
		public List<SelectedSkill> learnedPveSkills(PhantomCombatMode mode)
		{
			return acquiredPveSkills;
		}

		@Override
		public boolean skillReady(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
		{
			readinessObserver.run();
			return supportsSkill(skill, mode) && !unreadySkills.contains(skill.skillId());
		}

		@Override
		public boolean nativeCastPending()
		{
			return pendingCast;
		}

		@Override
		public List<ThreatObservation> observedAttackers(int limit)
		{
			return attackers;
		}

		@Override
		public List<LootCandidate> lootCandidates(int limit, int maximumDistance)
		{
			return loot;
		}

		@Override
		public LootObservation observeLoot(LootCandidate candidate)
		{
			return lootObservation;
		}

		@Override
		public ShotOutcome activateShot(PhantomCombatMode mode)
		{
			shotCalls++;
			return shotOutcome;
		}

		@Override
		public ActionOutcome attack(int targetObjectId)
		{
			attackCount++;
			return attackOutcome;
		}

		@Override
		public ActionOutcome cast(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
		{
			castCount++;
			lastCast = skill;
			return castOutcome;
		}

		@Override
		public ActionOutcome pickUp(int objectId)
		{
			return pickupOutcome;
		}

		@Override
		public void cancelOwnedAction(PhantomOwnedAction action)
		{
			cancelCount++; cancelledAction = action;
		}

		@Override
		public RespawnOutcome respawnTown()
		{
			return respawnOutcome;
		}

		@Override
		public void close()
		{
			closeCount++;
		}
	}
}
