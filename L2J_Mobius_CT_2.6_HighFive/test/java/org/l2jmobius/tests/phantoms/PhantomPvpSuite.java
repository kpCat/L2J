/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.tests.phantoms;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ActorSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.CpPotionUse;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootCandidate;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.LootObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.PvpTargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.RespawnOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ShotOutcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.TargetSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatBackend.ThreatObservation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCapabilityResolver;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatCapabilityResolver.CapabilityEvidence;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLoadout.SelectedSkill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMetrics;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatMode;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatPolicy;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.DispatchHandle;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.DispatchResult;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.DispatchState;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.StartStatus;
import org.l2jmobius.gameserver.phantoms.combat.PhantomOwnedAction;
import org.l2jmobius.gameserver.phantoms.combat.PhantomPvpCombatRequest;
import org.l2jmobius.gameserver.phantoms.learning.ActionExplorationV4.AuditControl;
import org.l2jmobius.gameserver.phantoms.learning.LearningPolicy;
import org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPvpSkill;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3;
import org.l2jmobius.gameserver.phantoms.learning.TacticalPolicyV3.StockAuditAuthority;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Candidate;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Counterpart;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.CounterpartKind;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Decision;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Encounter;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.RiskSnapshot;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Source;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpModel.Stage;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpPolicy;
import org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpStateCodec;

public final class PhantomPvpSuite implements PhantomTestSuite
{
	public enum Mode
	{
		POLICY,
		ADMISSION,
		COMBAT,
		CP,
		PARTY_HELP,
		WARNING_SOCIAL,
		RESTART,
		PERFORMANCE
	}

	private static final long SEED = 25002501L;
	private static final long SECOND = 1_000_000_000L;
	private static final String HASH = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
	private final Mode _mode;

	public PhantomPvpSuite(Mode mode)
	{
		_mode = mode;
	}

	@Override
	public String id()
	{
		return "pvp-" + _mode.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
	}

	@Override
	public void beforeAll(PhantomTestContext context)
	{
		PhantomAssertions.assertEquals(SEED, context.seed(), "Goal 025 mode used the wrong deterministic seed.");
	}

	@Override
	public void register(PhantomTestRegistry registry)
	{
		switch (_mode)
		{
			case POLICY -> policy(registry);
			case ADMISSION -> admission(registry);
			case COMBAT -> combat(registry);
			case CP -> cp(registry);
			case PARTY_HELP -> partyHelp(registry);
			case WARNING_SOCIAL -> warningSocial(registry);
			case RESTART -> restart(registry);
			case PERFORMANCE -> performance(registry);
		}
	}

	private static void policy(PhantomTestRegistry registry)
	{
		registry.add("01-strict-policy-load-and-bounds", context ->
		{
			final PhantomPvpPolicy policy = policy(context);
			PhantomAssertions.assertEquals(16, policy.limits().observedAttackerLimit(), "Attacker observation bound changed.");
			PhantomAssertions.assertEquals(16, policy.limits().profilesPerPulse(), "Shared pulse bound changed.");
			PhantomAssertions.assertEquals(1, policy.limits().maxProactiveEngagementsPerPair(), "Per-pair budget changed.");
			PhantomAssertions.assertEquals(30, policy.limits().cpPotionThresholdPercent(), "CP potion policy changed.");
			final Path malformed = context.reportsDirectory().resolve("pvp-policy-invalid.xml");
			Files.createDirectories(malformed.getParent());
			Files.writeString(malformed, "<pvpThreatPolicy id=\"bad\" version=\"1\"><limits/></pvpThreatPolicy>", StandardCharsets.UTF_8);
			try
			{
				PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> PhantomPvpPolicy.load(malformed), "Incomplete PvP policy was accepted.");
			}
			finally
			{
				Files.deleteIfExists(malformed);
			}
		});
		registry.add("02-warning-reactive-retreat-and-budget-decisions", context ->
		{
			final PhantomPvpPolicy policy = policy(context);
			final long now = 20 * SECOND;
			final Candidate proactive = candidate(Source.FARMING_ESCALATION, now);
			final Encounter observe = encounter(proactive, Stage.OBSERVE, "", 0, 0, 0);
			PhantomAssertions.assertEquals(Decision.WARN, policy.decide(proactive, risk(100, 100, false), observe, now).decision(), "Proactive source skipped warning.");
			final Encounter warned = encounter(proactive, Stage.WARN, "receipt", now - (6 * SECOND), 0, 0);
			final var engage = policy.decide(proactive, risk(100, 100, false), warned, now);
			PhantomAssertions.assertEquals(Decision.ENGAGE, engage.decision(), "Persisted warning and delay did not authorize engagement.");
			PhantomAssertions.assertTrue(engage.forceUse(), "Exact proactive neutral target did not retain force authority.");
			final Candidate reactive = candidate(Source.ACTUAL_ATTACK, now);
			final Encounter observedAttack = encounter(reactive, Stage.OBSERVE, "", 0, 0, 0);
			PhantomAssertions.assertEquals(Decision.WAIT, policy.decide(reactive, risk(100, 100, false), observedAttack, now).decision(), "Reactive combat gained forced authority against a neutral player.");
			PhantomAssertions.assertEquals(Decision.ENGAGE, policy.decide(reactive, risk(100, 100, true), observedAttack, now).decision(), "A native auto-attackable opponent still required a warning.");
			PhantomAssertions.assertEquals(Decision.RETREAT, policy.decide(reactive, risk(10, 20, true), encounter(reactive, Stage.OBSERVE, "", 0, 0, 0), now).decision(), "Low effective pool did not retreat.");
			PhantomAssertions.assertEquals(Decision.COOLDOWN, policy.decide(proactive, risk(100, 100, false), encounter(proactive, Stage.WARN, "receipt", now - (6 * SECOND), 1, 0), now).decision(), "Per-pair proactive budget was exceeded.");
		});
	}

	private static void admission(PhantomTestRegistry registry)
	{
		registry.add("128-captured-counterpart-keeps-one-social-identity", _ ->
		{
			for (var kind : CounterpartKind.values())
			{
				final var counterpart = new Counterpart(kind, kind == CounterpartKind.PHANTOM_PROFILE ? 2 : 100, 100);
				final var candidate = new Candidate(1, counterpart, Source.REVENGE, HASH, 0, SECOND, true, true, true);
				final var expected = kind == CounterpartKind.PHANTOM_PROFILE ? org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SubjectRef.phantom(2) : org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SubjectRef.character(100);
				final var changed = kind == CounterpartKind.PHANTOM_PROFILE ? org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SubjectRef.character(100) : org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.SubjectRef.phantom(2);
				final var conversation = new org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef(kind == CounterpartKind.PHANTOM_PROFILE ? "profile" : "character.object", Long.toString(counterpart.identity()));
				new org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpContext.Snapshot(candidate, risk(100, 100, false), PhantomCombatMode.MELEE_PHYSICAL, expected, conversation, null, HASH);
				PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> new org.l2jmobius.gameserver.phantoms.pvp.PhantomPvpContext.Snapshot(candidate, risk(100, 100, false), PhantomCombatMode.MELEE_PHYSICAL, changed, conversation, null, HASH), "Peer presence/absence handoff split pair authority from social identity.");
			}
		});
		registry.add("01-only-causal-source-vocabulary-and-current-authority", _ ->
		{
			PhantomAssertions.assertEquals(Set.of(Source.ACTUAL_ATTACK, Source.FARMING_ESCALATION, Source.PARTY_DEFENSE,
				Source.REVENGE, Source.CLAN_WAR, Source.CLAN_AID), Set.of(Source.values()), "Aggression sources must have a bounded native cause.");
			PhantomAssertions.assertFalse(Source.CLAN_AID.proactive(), "Clan aid must never grant force use.");
			PhantomAssertions.assertEquals(3, Source.REVENGE.ordinal(), "The persisted source vocabulary changed old ordinals.");
			final long now = 10 * SECOND;
			PhantomAssertions.assertTrue(candidate(Source.ACTUAL_ATTACK, now).currentAt(now), "Exact current attacker was rejected.");
			final Candidate stale = new Candidate(1, counterpart(), Source.REVENGE, HASH, now - SECOND, now + SECOND, false, true, true);
			PhantomAssertions.assertFalse(stale.currentAt(now), "Stale revenge authority remained current.");
			final Candidate hidden = new Candidate(1, counterpart(), Source.ACTUAL_ATTACK, HASH, now - SECOND, now + SECOND, true, true, false);
			PhantomAssertions.assertFalse(hidden.currentAt(now), "Invisible target remained current.");
		});
		registry.add("02-canonical-friendly-and-context-gates", _ ->
		{
			final ActorSnapshot actor = actor(100, 100);
			PhantomAssertions.assertTrue(target(false, false, false).validFor(actor, 2000), "Exact neutral Player target was not structurally valid.");
			PhantomAssertions.assertFalse(target(true, false, false).validFor(actor, 2000), "Same Party Player passed canonical context gate.");
			PhantomAssertions.assertFalse(target(false, true, false).validFor(actor, 2000), "Peace-restricted Player passed canonical context gate.");
			PhantomAssertions.assertFalse(target(false, false, true).validFor(actor, 2000), "Dead Player passed canonical context gate.");
		});
	}

	private static void combat(PhantomTestRegistry registry)
	{
		registry.add("128-causal-attackers-retain-observation-slots", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
			{
				fixture.lease.playerAttackers = java.util.stream.IntStream.rangeClosed(10001, 10016).mapToObj(id -> new ThreatObservation(id, 1)).toList();
				fixture.lease.warEnemies = java.util.stream.IntStream.rangeClosed(11, 20).boxed().toList();
				final var exact = java.util.stream.IntStream.rangeClosed(1, 10).boxed().toList();
				fixture.service.observePvp(1, exact, 16, 16).orElseThrow();
				PhantomAssertions.assertTrue(fixture.lease.playerAttackers.stream().allMatch(value -> fixture.lease.pvpReads.contains(value.targetObjectId())), "Low-object-id optional sources displaced a real attacker.");
				PhantomAssertions.assertTrue(fixture.lease.pvpReads.size() <= 32, "Causal observation exceeded its native lookup bound.");
				PhantomAssertions.assertEquals(0, fixture.lease.pvpAttacks + fixture.lease.pvpCasts, "Read-only discovery issued combat.");
			}
		});
		registry.add("01-explicit-physical-path-isolated-from-monster-path", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
			{
				final var start = fixture.start(Source.ACTUAL_ATTACK, false);
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, start.status(), "Explicit physical PvP request was rejected.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.pvpAttacks, "Physical PvP did not reach explicit backend path.");
				PhantomAssertions.assertEquals(0, fixture.lease.legacyAttacks, "Physical PvP weakened or reused legacy monster attack.");
				PhantomAssertions.assertEquals(0, fixture.lease.legacyTargetReads, "PvP pulse entered legacy monster target lookup.");
				PhantomAssertions.assertTrue(fixture.service.matchesPvpSession(1, 100, HASH), "Exact PvP session ownership was not observable.");
			}
		});
		registry.add("02-explicit-skill-path-and-force-authority", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100))
			{
				PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> fixture.request(Source.ACTUAL_ATTACK, true), "Reactive source gained forceUse authority.");
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.service.startPvpSession(fixture.request(Source.REVENGE, true)).status(), "Exact proactive skill PvP request was rejected.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.pvpCasts, "Skill PvP did not reach explicit backend path.");
				PhantomAssertions.assertTrue(fixture.lease.lastForceUse, "Exact proactive forceUse was lost.");
				PhantomAssertions.assertEquals(0, fixture.lease.legacyCasts, "Skill PvP weakened or reused legacy monster cast.");
			}
		});
		registry.add("131-real-killer-is-required-for-victory-and-exact-drain", _ ->
		{
			for (int killer : List.of(10, 11, -1))
			{
				try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
				{
					PhantomAssertions.assertTrue(fixture.start(Source.ACTUAL_ATTACK, false).accepted(), "Valid flagged target did not start.");
					fixture.lease.pvpTarget = target(false, false, true);
					fixture.lease.deathKiller = 0;
					fixture.dispatcher.runNext();
					PhantomAssertions.assertTrue(fixture.service.consumePvpTerminal(1, 100, HASH).isEmpty(), "Native death handling did not finish before the result.");
					fixture.lease.deathKiller = killer;
					fixture.dispatcher.runNext();
					PhantomAssertions.assertTrue(fixture.service.consumePvpTerminal(1, 101, HASH).isEmpty(), "A foreign PvP owner consumed the terminal.");
					final var terminal = fixture.service.consumePvpTerminal(1, 100, HASH).orElseThrow();
					PhantomAssertions.assertEquals(killer == 10 ? PhantomCombatResult.VICTORY : PhantomCombatResult.TARGET_LOST, terminal.result(), "Death was attributed to the wrong combat owner.");
					PhantomAssertions.assertFalse(fixture.service.hasClaim(1), "Terminal cleanup retained the old combat claim.");
				}
			}
		});
		registry.add("131-party-defense-urgent-support-reserves-and-drains", _ ->
		{
			for (Source source : List.of(Source.PARTY_DEFENSE, Source.ACTUAL_ATTACK, Source.REVENGE))
			{
				try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100))
				{
					PhantomAssertions.assertTrue(fixture.start(source, source.proactive()).accepted(), "The exact PvP session was not admitted.");
					final var stale = new AtomicBoolean();
					final var support = new PhantomCombatService.ExternalActionRequest(1, PhantomCombatService.ExternalActionKind.PARTY_SUPPORT,
						"party.tactic.fixture.cleanse_member.1", 10_000_000_000L, stale::get);
					stale.set(true);
					PhantomAssertions.assertTrue(fixture.service.requestPartyDefenseSupportYield(support).isEmpty(), "Revoked Party authority could reserve PvP actor.");
					stale.set(false);
					final var reserved = fixture.service.requestPartyDefenseSupportYield(support);
					if (source != Source.PARTY_DEFENSE)
					{
						PhantomAssertions.assertTrue(reserved.isEmpty(), "Solo or proactive PvP opened Party support handoff.");
						continue;
					}
					final var handoff = reserved.orElseThrow();
					fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 100, 100, false, false, false, true, false, 100, "CAST", 123, 1);
					fixture.dispatcher.runNext();
					PhantomAssertions.assertEquals(0, fixture.lease.cancelledActions, "An earned PvP cast was interrupted.");
					PhantomAssertions.assertTrue(fixture.service.acquirePartySupportHandoff(handoff.generation(), handoff.targetObjectId(), support).lease() == null,
						"Support gained a second native owner during the paid cast.");
					fixture.lease.actor = actor(100, 100);
					fixture.dispatcher.runNext();
					PhantomAssertions.assertEquals(0, fixture.lease.shotsActivated + fixture.lease.pvpCasts, "The old owner bought another shot or issued a new cast during yield.");
					PhantomAssertions.assertTrue(fixture.service.partyDefenseYieldedToSupport(1, 100, HASH), "A drained Party defense did not record its exact support transition.");
					PhantomAssertions.assertTrue(fixture.service.consumeTerminal(1).isEmpty(), "The PvP owner removed the reserved handoff.");
					PhantomAssertions.assertTrue(fixture.service.acquireExternalAction(support).lease() == null, "Generic external acquisition bypassed the reserved handoff.");
					try (var action = fixture.service.acquirePartySupportHandoff(handoff.generation(), handoff.targetObjectId(), support).lease())
					{
						PhantomAssertions.assertTrue(action != null, "Party could not acquire the drained native slot.");
						PhantomAssertions.assertEquals(PhantomCombatResult.YIELDED_TO_PARTY_SUPPORT, fixture.service.consumeTerminal(1).orElseThrow().result(),
							"PvP learned a false fight terminal instead of a support transition.");
						PhantomAssertions.assertFalse(fixture.start(source, false).accepted(), "PvP restarted during the support lease.");
					}
					PhantomAssertions.assertTrue(fixture.start(source, false).accepted(), "The exact lawful PvP request remained blocked after support released.");
				}
			}
		});
		registry.add("131-unready-magic-does-not-charge-pvp-shot", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100))
			{
				fixture.lease.skillResources = false;
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(Source.ACTUAL_ATTACK, false).status(), "Temporary resource shortage erased the learned loadout.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.pvpCasts, "An unavailable skill reached the native cast request.");
				PhantomAssertions.assertEquals(0, fixture.lease.shotsActivated, "An unavailable skill consumed a shot.");
				fixture.lease.skillResources = true;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.pvpCasts, "The existing authority did not resume a newly available skill.");
				PhantomAssertions.assertEquals(1, fixture.lease.shotsActivated, "The feasible cast did not prepare one shot.");
			}
		});
		registry.add("131-exact-pvp-readiness-applies-before-selection-bound", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100))
			{
				final var ready = new SelectedSkill(805, 2);
				fixture.lease.additionalSkills = List.of(new SelectedSkill(801, 2), new SelectedSkill(802, 2), new SelectedSkill(803, 2), new SelectedSkill(804, 2), ready);
				fixture.lease.onlyReadySkillId = ready.skillId();
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(Source.ACTUAL_ATTACK, false).status(), "Learned PvP alternatives were rejected.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(ready, fixture.lease.lastPvpSkill, "Target-ready skill beyond the first four must remain available to the existing owner.");
			}
		});
		registry.add("131-archived-pvp-selection-and-cut", _ ->
		{
			final String original = System.getProperty("phantom.learning.train");
			try
			{
				System.setProperty("phantom.learning.train", "true");
				final var current = new AtomicBoolean(true);
				final Object fence = new Object();
				final var tactical = new TacticalPolicyV3(TacticalPolicyV3.Mode.SHADOW, 0, null, 20, 16, 1000, ignored -> { });
				tactical.actionControlAudit131(AuditControl.STOCK_PVP, (observation, offered) -> null, ignored -> { },
					(profile, actorId, targetId) -> profile == 1 && actorId == 10 && targetId == 100 ? new StockAuditAuthority(fence, current::get) : null);
				final var learning = LearningPolicy.ownedEpisodes131(tactical, "3".repeat(64));
				try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 20, learning))
				{
					fixture.lease.learnedRank = 0;
					fixture.lease.additionalSkills = List.of(new SelectedSkill(801, 2));
					PhantomAssertions.assertEquals(StartStatus.UNSUPPORTED_LOADOUT, fixture.start(Source.ACTUAL_ATTACK, false).status(),
						"Modern-only equipment support must not admit S or enable its consumable work.");
				}
				try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100, learning))
				{
					final var skills = java.util.stream.IntStream.rangeClosed(801, 805).mapToObj(id -> new SelectedSkill(id, 2)).toList();
					fixture.lease.additionalSkills = skills;
					fixture.lease.archivedSkills = skills.stream().map(skill -> new StockPvpSkill(skill, true, 200, skill.skillId() == 802 ? 0 : 20, true)).toList();
					fixture.lease.archivedRead = () -> PhantomAssertions.assertTrue(Thread.holdsLock(fence), "Archive choice must run under the episode fence.");
					fixture.lease.onlyReadySkillId = 805;
					PhantomAssertions.assertTrue(fixture.start(Source.ACTUAL_ATTACK, false).accepted(), "Exact archived PvP session rejected.");
					fixture.dispatcher.runNext();
					PhantomAssertions.assertEquals(0, fixture.lease.pvpCasts + fixture.lease.shotsActivated, "A shared-ready fifth skill passed the archived four-slot cap.");
					fixture.lease.onlyReadySkillId = 0;
					fixture.dispatcher.runNext();
					PhantomAssertions.assertEquals(skills.get(1), fixture.lease.lastPvpSkill, "Archived order did not reach the shared PvP cast.");
					current.set(false);
					fixture.dispatcher.runNext();
					PhantomAssertions.assertEquals(1, fixture.lease.pvpCasts, "A closed archive switched to H or dispatched another cast.");
					PhantomAssertions.assertEquals(PhantomCombatResult.CANCELLED, fixture.service.find(1).orElseThrow().result(), "Archive revocation must cancel the owner.");
				}
			}
			finally
			{
				if (original == null) { System.clearProperty("phantom.learning.train"); }
				else { System.setProperty("phantom.learning.train", original); }
			}
		});
		registry.add("131-pvp-learner-and-opponent-hold-separate-policies", _ ->
		{
			final String priorTrain = System.getProperty("phantom.learning.train");
			final String priorNonce = System.getProperty("phantom.learning131.nonce");
			try
			{
				System.setProperty("phantom.learning.train", "true");
				System.setProperty("phantom.learning131.nonce", "1".repeat(32));
				final String manifest = "3".repeat(64);
				final var stock = new TacticalPolicyV3(TacticalPolicyV3.Mode.SHADOW, 0, null, 20, 16, 1000, ignored -> { });
				stock.actionControlAudit131(AuditControl.STOCK_PVP, (observation, offered) -> null, ignored -> { },
					(profile, object, target) -> profile == 1 && object == 10 && target == 100
						? new StockAuditAuthority(new Object(), () -> true) : null);
				final var heuristic = new TacticalPolicyV3(TacticalPolicyV3.Mode.SHADOW, 0, null, 20, 16, 1000, ignored -> { });
				heuristic.actionControlAudit131(AuditControl.HEURISTIC, (observation, offered) -> null, ignored -> { }, null);
				final var learner = LearningPolicy.ownedEpisodes131(stock, manifest);
				final var opponent = LearningPolicy.ownedEpisodes131(heuristic, manifest);
				final var roster = new java.util.HashMap<>(Map.of(1L, learner, 2L, opponent));
				final var dispatcher = new ManualDispatcher();
				final var mode = PhantomCombatMode.RANGED_MAGIC;
				final var skills = List.of(new SelectedSkill(801, 2), new SelectedSkill(802, 2));
				final var bodies = Map.of(1L, new FakeLease(100), 2L, new FakeLease(100), 3L, new FakeLease(100));
				bodies.values().forEach(lease -> lease.additionalSkills = skills);
				bodies.get(2L).actor = actor(11, 100, 100);
				bodies.get(3L).actor = actor(12, 100, 100);
				bodies.get(1L).archivedSkills = List.of(new StockPvpSkill(skills.get(1), true, 200, 0, true),
					new StockPvpSkill(skills.getFirst(), true, 200, 50, true));
				final var resolver = new PhantomCombatCapabilityResolver(id -> List.of(new CapabilityEvidence(mode.capabilityKey(), 900, List.of())));
				final var service = new PhantomCombatService(bodies::get, resolver, PhantomCombatPolicy.productionDefaults(4), new PhantomCombatMetrics(), () -> 1L, dispatcher);
				try
				{
					service.installLearning(opponent);
					PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> service.installPvpLearning131("4".repeat(64), roster),
						"An actor cannot borrow a policy from another campaign.");
					System.setProperty("phantom.learning131.nonce", "2".repeat(32));
					PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> service.installPvpLearning131(manifest, roster),
						"The same manifest cannot make a policy from a different boot eligible.");
					System.setProperty("phantom.learning131.nonce", "1".repeat(32));
					service.installPvpLearning131(manifest, roster);
					roster.clear();
					service.start();
					for (long profile : List.of(1L, 2L, 3L))
					{
						PhantomAssertions.assertTrue(service.startPvpSession(new PhantomPvpCombatRequest(profile, 100, Source.ACTUAL_ATTACK, HASH,
							mode, false, false, 30, 30_000, () -> false)).accepted(), "The ordinary reactive authority should still admit this policy fixture.");
					}
					for (int pulse = 0; pulse < 3; pulse++) { dispatcher.runNext(); }
					PhantomAssertions.assertTrue(bodies.get(1L).preparedWith == learner && bodies.get(2L).preparedWith == opponent
						&& bodies.get(3L).preparedWith == null, "The combat owner misrouted or leaked a pinned PvP policy.");
					PhantomAssertions.assertEquals(skills.getLast(), bodies.get(1L).lastPvpSkill, "The exact learner should use its archived order.");
					PhantomAssertions.assertEquals(skills.getFirst(), bodies.get(2L).lastPvpSkill, "The opponent must retain the ordinary ordered cast.");
					PhantomAssertions.assertThrows(IllegalStateException.class, () -> service.installPvpLearning131(manifest, Map.of(1L, opponent)),
						"A running combat owner must not swap a pinned opponent.");
					PhantomAssertions.assertThrows(IllegalStateException.class, () -> opponent.tactical(TacticalPolicyV3.OFF),
						"The installed policy object must not swap its tactical implementation.");
				}
				finally
				{
					service.beginStop();
					if (dispatcher.next != null) { dispatcher.cancelNext(); }
					PhantomAssertions.assertTrue(service.finishStop(), "PvP profile policy fixture did not drain.");
				}
			}
			finally
			{
				if (priorTrain == null) { System.clearProperty("phantom.learning.train"); }
				else { System.setProperty("phantom.learning.train", priorTrain); }
				if (priorNonce == null) { System.clearProperty("phantom.learning131.nonce"); }
				else { System.setProperty("phantom.learning131.nonce", priorNonce); }
			}
		});
		registry.add("03-target-safety-rejection-propagates", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
			{
				fixture.lease.pvpTarget = target(true, false, false);
				PhantomAssertions.assertEquals(StartStatus.REJECTED_TARGET, fixture.start(Source.ACTUAL_ATTACK, false).status(), "Same Party target was accepted.");
				PhantomAssertions.assertEquals(0, fixture.lease.pvpAttacks, "Rejected target produced an action.");
			}
		});
		registry.add("04-current-learned-rank-refreshes-between-pvp-actions", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100))
			{
				fixture.lease.learnedRank = 101;
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(Source.ACTUAL_ATTACK, false).status(), "Learned PvP skill was unavailable.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(new SelectedSkill(123, 101), fixture.lease.lastPvpSkill, "PvP initial selection ignored current learned rank.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 100, 100, false, false, false, true, false, 100, "CAST", 123, 101);
				fixture.lease.learnedRank = 102;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.pvpCasts, "Rank refresh interrupted an existing PvP cast.");
				fixture.lease.actor = actor(100, 100);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(new SelectedSkill(123, 102), fixture.lease.lastPvpSkill, "Idle PvP action retained the obsolete rank.");
				fixture.lease.learnedRank = 0;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(2, fixture.lease.pvpCasts, "PvP issued a skill removed by class change.");
			}
		});
		registry.add("05-ranged-spacing-precedes-pvp-cast-and-preserves-busy-actions", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.RANGED_MAGIC, 100))
			{
				fixture.lease.spacing = ActionOutcome.ISSUED;
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(Source.ACTUAL_ATTACK, false).status(), "Ranged PvP input rejected.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.spacingCalls, "Ranged PvP did not consult common bounded spacing.");
				PhantomAssertions.assertEquals(0, fixture.lease.pvpCasts, "PvP cast interrupted newly owned spacing.");
				PhantomAssertions.assertEquals(0, fixture.lease.shotsActivated, "A positioning move consumed an offensive shot.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 100, 100, false, false, false, true, false, 100, "CAST", 123, 1);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.spacingCalls, "Spacing interrupted an existing native cast.");
				fixture.lease.actor = new ActorSnapshot(10, 88, 0, 100, 100, 100, 100, 100, 100, false, false, false, false, true, 100, "MOVE_TO", 0, 0);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.spacingCalls, "PvP replaced an existing movement before it finished.");
				fixture.lease.actor = actor(100, 100); fixture.lease.spacing = ActionOutcome.ALREADY_OWNED;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.pvpCasts, "PvP cast interrupted continuing owned movement.");
				fixture.lease.spacing = ActionOutcome.UNAVAILABLE;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.pvpCasts, "Ranged PvP did not resume its native cast after spacing.");
				PhantomAssertions.assertEquals(1, fixture.lease.shotsActivated, "Only the admitted cast should activate an offensive shot.");
			}
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
			{
				fixture.lease.spacing = ActionOutcome.ISSUED;
				fixture.start(Source.ACTUAL_ATTACK, false); fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.spacingCalls, "Melee PvP acquired ranged movement.");
				PhantomAssertions.assertEquals(1, fixture.lease.pvpAttacks, "Melee PvP path changed.");
			}
		});
		registry.add("06-known-unmapped-retreat-and-instance-guards", _ -> testUnmappedRetreat(false));
		registry.add("07-retreat-resolves-authored-anchor-native-floor", _ -> testUnmappedRetreat(true));
		registry.add("10-nearer-city-is-not-hidden-by-distant-respawn", _ -> testUnmappedRetreat(false, true));
		registry.add("11-retreat-refuses-unverified-no-geodata", _ -> testUnmappedRetreat(false, false, true));
		registry.add("12-tactical-retreat-walks-away-and-does-not-hide-pursuit", _ -> { testUnmappedRetreat(false, false, false, 1); testUnmappedRetreat(false, false, false, 2); });
		registry.add("13-tactical-route-failures-are-finite-and-do-not-move", _ -> testUnmappedRetreat(false, false, false, 3));
		registry.add("024-walk-exhaustion-yields-to-exact-native-return", _ ->
		{
			testUnmappedRetreat(false, false, false, 4);
			testUnmappedRetreat(false, false, false, 5);
		});
		registry.add("08-shortage-refuses-admission-and-retires-owned-offense", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
			{
				fixture.lease.reserve = false;
				PhantomAssertions.assertEquals(StartStatus.SUPPLY_REQUIRED, fixture.start(Source.REVENGE, true).status(), "Proactive PvP was admitted without a paid shot reserve.");
				PhantomAssertions.assertEquals(0, fixture.lease.pvpAttacks, "Rejected supply produced native offense.");
			}
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
			{
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(Source.ACTUAL_ATTACK, false).status(), "Supplied reactive admission failed.");
				fixture.lease.reserve = false;
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(PhantomCombatResult.SUPPLY_REQUIRED, fixture.service.consumeTerminal(1).orElseThrow().result(), "Depletion did not release offense for the existing PvP retreat owner.");
				PhantomAssertions.assertEquals(0, fixture.lease.pvpAttacks, "An exhausted actor kept attacking.");
			}
		});
		registry.add("09-ready-skill-yields-only-owned-fallback-and-waits-for-hit", _ ->
		{
			try(CombatFixture fixture=new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL,100))
			{
				fixture.start(Source.ACTUAL_ATTACK,false);fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1,fixture.lease.pvpAttacks,"Missing skills did not use the ordinary fallback.");
				fixture.lease.readySkill=true;fixture.lease.actor=new ActorSnapshot(10,88,0,100,100,100,100,100,100,false,false,true,false,false,100,"ATTACK",0,0);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1,fixture.lease.cancelledActions,"A newly available native skill did not retire owned autoattack renewal.");
				PhantomAssertions.assertEquals(0,fixture.lease.pvpCasts,"Skill interrupted the still-earned native hit.");
				fixture.lease.actor=actor(100,100);fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1,fixture.lease.pvpCasts,"The available skill remained starved after the owned native hit finished.");
			}
		});
	}

	private static void testUnmappedRetreat(boolean resolveFloor)
	{
		testUnmappedRetreat(resolveFloor, false);
	}

	private static void testUnmappedRetreat(boolean resolveFloor, boolean nearerCity)
	{
		testUnmappedRetreat(resolveFloor, nearerCity, false);
	}

	private static void testUnmappedRetreat(boolean resolveFloor, boolean nearerCity, boolean noGeo)
	{
		testUnmappedRetreat(resolveFloor, nearerCity, noGeo, 0);
	}

	private static void testUnmappedRetreat(boolean resolveFloor, boolean nearerCity, boolean noGeo, int tacticalMode)
	{
		final var backend = new PhantomTopologyCoreSuite.TestBackend();
		final var safe = new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(100, 100, 0, 0);
		final var anchor = new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchor("retreat.safe", nearerCity ? org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchorRole.CITY_CENTER : org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchorRole.RESPAWN, "dungeon", safe, null, null, 256, List.of(), List.of());
		final var actualSafe = resolveFloor ? new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(100, 100, -120, 0) : safe;
		final var distantRespawn = new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchor("retreat.distant", org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyAnchorRole.RESPAWN, "dungeon", new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(0, 0, 0, 0), null, null, 256, List.of(), List.of());
		final var snapshot = PhantomTopologyCoreSuite.create(PhantomTopologyCoreSuite.baseNodes(), nearerCity ? List.of(anchor, distantRespawn) : List.of(anchor), List.of(), backend);
		final var signals = new org.l2jmobius.gameserver.phantoms.topology.PhantomRelevanceSignalPort()
		{
			@Override public SignalDelivery submit(long profileId, org.l2jmobius.gameserver.phantoms.activity.PhantomRelevanceSignal signal) { return SignalDelivery.ACCEPTED; }
			@Override public SignalDelivery withdraw(long profileId, String sourceKey, long sequence) { return SignalDelivery.ACCEPTED; }
		};
		final var topology = org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyService.fromSnapshotForTesting(snapshot, backend, org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPolicy.productionDefaults(), signals);
		try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 100))
		{
			final var requestedDestination = new java.util.concurrent.atomic.AtomicReference<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint>();
			final var requests = new java.util.concurrent.atomic.AtomicInteger();
			final var navigationBackend = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationBackend()
			{
				@Override public CapabilitySnapshot capability(org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint from, org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint to) { requests.incrementAndGet(); return new CapabilitySnapshot(noGeo || tacticalMode >= 3 ? org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationCapability.NO_GEODATA : org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationCapability.GEODATA_PATHFINDING, 1); }
				@Override public boolean canMoveDirect(org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint from, org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint to) { requestedDestination.set(to); return from.instanceId() == to.instanceId(); }
				@Override public List<org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint> findPath(org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationRequest request, org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationCancellationToken cancellation) { return List.of(request.destination()); }
			};
			final var navigation = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationService(org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPolicy.productionDefaults(), navigationBackend, worker -> { worker.run(); return true; }, fixture.clock::get, new org.l2jmobius.gameserver.phantoms.PhantomMetrics());
			final var surfaceMode = new java.util.concurrent.atomic.AtomicInteger();
			final var retreat = new org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator(navigation, topology, fixture.service, fixture.clock::get, (hint, tolerance) ->
			{
				PhantomAssertions.assertEquals(256, tolerance, "Retreat changed the selected anchor validation tolerance.");
				return switch (surfaceMode.get())
				{
					case 1 -> java.util.Optional.empty();
					case 2 -> java.util.Optional.of(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(hint.x() + 1, hint.y(), hint.z(), hint.instanceId()));
					case 3 -> java.util.Optional.of(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(hint.x(), hint.y(), hint.z(), 1));
					case 4 -> java.util.Optional.of(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(hint.x(), hint.y(), hint.z() - 257, hint.instanceId()));
					default -> java.util.Optional.of(tacticalMode > 0 && (hint.x() != safe.x() || hint.y() != safe.y()) ? hint : new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(actualSafe.x(), actualSafe.y(), actualSafe.z(), actualSafe.instanceId()));
				};
			});
			try
			{
				PhantomAssertions.assertTrue(topology.start() && navigation.start(), "Retreat fixtures did not start.");
				topology.registerProfile(1); topology.registerProfile(2);
				PhantomAssertions.assertEquals("pvp.retreat.position_stale", retreat.start(2, HASH, 30 * SECOND).reasonKey(), "Absent coordinates admitted a retreat.");
				final var outside = new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(2000, 2000, 0, 0);
				topology.updateProfile(1, outside, 1);
				PhantomAssertions.assertFalse(topology.findProfile(1).orElseThrow().resolved(), "Fixture must be outside every authored topology node.");
				fixture.lease.movementAllowed = true;
				if (tacticalMode > 0)
				{
					final var threat = new java.util.concurrent.atomic.AtomicReference<>(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(2080, 2000, 0, 0));
					final var returnCurrent = new java.util.concurrent.atomic.AtomicBoolean(true);
					fixture.lease.returnAllowed = tacticalMode >= 4;
					var result = retreat.start(1, HASH, 30 * SECOND, () -> Optional.ofNullable(threat.get()), _ -> true,
						tacticalMode >= 4 ? returnCurrent::get : null);
					if (tacticalMode >= 4)
					{
						for (int attempt = 0; attempt < 10 && fixture.lease.returnAttempts == 0 && !result.terminal(); attempt++)
						{
							fixture.clock.addAndGet(SECOND);
							result = retreat.advance(1, HASH);
						}
						PhantomAssertions.assertEquals(7, requests.get(), "Return ran before the bounded walk alternatives were exhausted.");
						PhantomAssertions.assertEquals(0, fixture.lease.movements, "Failed walking candidates issued movement.");
						PhantomAssertions.assertEquals(1, fixture.lease.returnAttempts, "Return did not use exactly one external attempt.");
						PhantomAssertions.assertEquals("pvp.retreat.return_casting", result.reasonKey(), "Issued native cast was reported as arrival.");
						PhantomAssertions.assertTrue(fixture.service.hasClaim(1), "Native Return lost the external owner while pending.");
						PhantomAssertions.assertEquals("pvp.retreat.return_casting", retreat.advance(1, HASH).reasonKey(), "Pending Return did not hold its lease.");
						if (tacticalMode == 5) { returnCurrent.set(false); }
						else { fixture.lease.returnStatus = org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape.Status.ARRIVED; }
						result = retreat.advance(1, HASH);
						PhantomAssertions.assertEquals(tacticalMode == 5 ? "pvp.retreat.return_interrupted" : "pvp.retreat.return_arrived",
							result.reasonKey(), "Return did not settle from the exact native status.");
						PhantomAssertions.assertFalse(fixture.service.hasClaim(1) || retreat.activeCount() != 0, "Terminal Return retained an owner.");
						PhantomAssertions.assertEquals(1, fixture.lease.returnAttempts, "Terminal Return repeated the cast.");
						return;
					}
					if (tacticalMode == 3)
					{
						for (int attempt = 0; attempt < 10 && !result.terminal(); attempt++) { fixture.clock.addAndGet(SECOND); result = retreat.advance(1, HASH); }
						PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.FAILED, result.status(), "Failed tactical and anchor candidates retried indefinitely.");
						PhantomAssertions.assertEquals(7, requests.get(), "Retreat did not bound its six tactical candidates plus one anchor.");
						PhantomAssertions.assertEquals(0, fixture.lease.movements, "Unproven tactical route issued movement.");
						PhantomAssertions.assertEquals(0, retreat.activeCount(), "Finite failure retained retreat ownership.");
						return;
					}
					final var escape = new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(1400, 2000, 0, 0);
					PhantomAssertions.assertEquals(escape, requestedDestination.get(), "Retreat did not try the short checkpoint away from the actual threat before a distant anchor.");
					PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.MOVING, retreat.advance(1, HASH).status(), "Tactical route did not acquire the ordinary external movement lease.");
					PhantomAssertions.assertEquals(1, fixture.lease.movements, "Tactical movement bypassed or duplicated its lease.");
					PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.MOVING, retreat.advance(1, HASH).status(), "Tactical planning was mistaken for physical arrival.");
					topology.updateProfile(1, new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(escape.x(), escape.y(), escape.z(), 0), 2);
					if (tacticalMode == 2) { threat.set(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(escape.x() + 80, escape.y(), escape.z(), 0)); }
					result = retreat.advance(1, HASH);
					PhantomAssertions.assertEquals(tacticalMode == 2 ? "pvp.retreat.tactical_pressure_persists" : "pvp.retreat.tactical_arrived", result.reasonKey(), "Tactical arrival hid continuing pursuit or confused the waypoint with a town.");
					PhantomAssertions.assertEquals(tacticalMode == 2 ? org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.FAILED : org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.ARRIVED, result.status(), "Tactical result did not follow actual position and threat distance.");
					PhantomAssertions.assertFalse(fixture.service.hasClaim(1), "Tactical completion leaked combat ownership.");
					return;
				}
				if (noGeo)
				{
					PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.FAILED, retreat.start(1, HASH, 30 * SECOND).status(), "Unverified no-geodata route was admitted as a safe retreat.");
					PhantomAssertions.assertEquals(0, fixture.lease.movements, "Unverified route issued native movement.");
					PhantomAssertions.assertEquals(0, retreat.activeCount(), "Rejected route retained a pending retreat.");
					return;
				}
				PhantomAssertions.assertFalse(retreat.start(1, HASH, 30 * SECOND).terminal(), "Known coordinates outside authored nodes were mistaken for stale position.");
				PhantomAssertions.assertEquals(new org.l2jmobius.gameserver.phantoms.navigation.PhantomNavigationPoint(actualSafe.x(), actualSafe.y(), actualSafe.z(), actualSafe.instanceId()), requestedDestination.get(), "Retreat requested raw anchor Z instead of its confirmed native floor.");
				PhantomAssertions.assertEquals("pvp.retreat.authority_stale", retreat.advance(1, "B".repeat(64)).reasonKey(), "Foreign authority advanced the retreat.");
				PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.MOVING, retreat.advance(1, HASH).status(), "Unmapped route origin could not acquire ordinary movement.");
				PhantomAssertions.assertEquals(1, fixture.lease.movements, "Movement did not cross the existing combat lease.");
				topology.updateProfile(1, new org.l2jmobius.gameserver.phantoms.topology.PhantomTopologyPoint(2000, 2000, 0, 1), 2);
				PhantomAssertions.assertEquals("pvp.retreat.position_stale", retreat.advance(1, HASH).reasonKey(), "Instance change retained the old retreat.");
				PhantomAssertions.assertFalse(fixture.service.hasClaim(1), "Instance cancellation leaked movement ownership.");
				topology.updateProfile(1, outside, 3);
				PhantomAssertions.assertFalse(retreat.start(1, HASH, 30 * SECOND).terminal(), "Fresh same-instance retreat did not start.");
				PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.MOVING, retreat.advance(1, HASH).status(), "Fresh movement was not issued.");
				topology.updateProfile(1, actualSafe, 4);
				PhantomAssertions.assertEquals(org.l2jmobius.gameserver.phantoms.navigation.PhantomPvpRetreatCoordinator.RetreatStatus.ARRIVED, retreat.advance(1, HASH).status(), "Protected anchor arrival did not settle the retreat.");
				PhantomAssertions.assertFalse(fixture.service.hasClaim(1), "Completed retreat leaked its combat lease.");
				if (resolveFloor)
				{
					for (int mode = 1; mode <= 4; mode++)
					{
						surfaceMode.set(mode);
						PhantomAssertions.assertEquals("pvp.retreat.safe_surface_unavailable", retreat.start(1, HASH, 30 * SECOND).reasonKey(), "Absent/changed XY/instance/out-of-tolerance surface admitted a retreat: " + mode);
						PhantomAssertions.assertFalse(fixture.service.hasClaim(1), "Invalid anchor surface acquired movement ownership.");
					}
				}
			}
			finally { retreat.finishStop(); navigation.beginStop(); navigation.finishStop(); topology.beginStop(); PhantomAssertions.assertTrue(topology.finishStop(), "Retreat topology did not stop."); }
		}
	}

	private static void cp(PhantomTestRegistry registry)
	{
		registry.add("01-real-stock-and-observed-success-contract", _ ->
		{
			final CpPotionSnapshot small = new CpPotionSnapshot(5001, 5591, 2, 2166, 1, 0, 0);
			final CpPotionSnapshot large = new CpPotionSnapshot(5002, 5592, 1, 2166, 2, 500, 0);
			PhantomAssertions.assertTrue(small.ready(), "Ready stock 5591 was not ready.");
			PhantomAssertions.assertFalse(large.ready(), "Canonical item reuse for 5592 was ignored.");
			new CpPotionUse(CpPotionOutcome.OBSERVED_SUCCESS, 5591, 2, 1, 10, 60, 500);
			PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> new CpPotionUse(CpPotionOutcome.OBSERVED_SUCCESS, 5591, 2, 2, 10, 10, 0), "Synthetic CP success without observed truth was accepted.");
			PhantomAssertions.assertThrows(IllegalArgumentException.class, () -> new CpPotionSnapshot(5003, 5592, 1, 2166, 1, 0, 0), "Wrong source-derived skill level for 5592 was accepted.");
		});
		registry.add("02-session-uses-handler-result-only-below-threshold", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 10))
			{
				fixture.lease.potions = List.of(new CpPotionSnapshot(5001, 5591, 2, 2166, 1, 0, 0));
				PhantomAssertions.assertEquals(StartStatus.ACCEPTED, fixture.start(Source.ACTUAL_ATTACK, false).status(), "CP fixture PvP request was rejected.");
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(1, fixture.lease.potionUses, "Ready real CP stock was not delegated once.");
			}
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 80))
			{
				fixture.lease.potions = List.of(new CpPotionSnapshot(5001, 5591, 2, 2166, 1, 0, 0));
				fixture.start(Source.ACTUAL_ATTACK, false);
				fixture.dispatcher.runNext();
				PhantomAssertions.assertEquals(0, fixture.lease.potionUses, "CP potion was used above policy threshold.");
			}
		});
		registry.add("03-same-session-has-no-one-or-two-potion-cap", _ ->
		{
			try (CombatFixture fixture = new CombatFixture(PhantomCombatMode.MELEE_PHYSICAL, 10))
			{
				fixture.lease.potions = List.of(new CpPotionSnapshot(5001, 5591, 30, 2166, 1, 0, 0));
				fixture.start(Source.ACTUAL_ATTACK, false);
				for (int count = 0; count < 20; count++) { fixture.clock.addAndGet(SECOND / 2); fixture.dispatcher.runNext(); }
				PhantomAssertions.assertEquals(20, fixture.lease.potionUses, "Low CP session imposed an artificial per-fight potion cap.");
				PhantomAssertions.assertEquals(10L, fixture.lease.potions.getFirst().count(), "Delegated handler stock was not decremented.");
			}
		});
	}

	private static void partyHelp(PhantomTestRegistry registry)
	{
		registry.add("01-party-defense-is-distinct-immediate-and-bounded", context ->
		{
			final PhantomPvpPolicy policy = policy(context);
			final long now = 20 * SECOND;
			final Candidate candidate = candidate(Source.PARTY_DEFENSE, now);
			final var outcome = policy.decide(candidate, risk(100, 100, true), encounter(candidate, Stage.OBSERVE, "", 0, 0, 0), now);
			PhantomAssertions.assertEquals(Decision.HELP, outcome.decision(), "Party defense did not use distinct immediate help decision.");
			PhantomAssertions.assertTrue(policy.limits().helpFanout() <= 8, "Party helper fanout is not bounded.");
		});
	}

	private static void warningSocial(PhantomTestRegistry registry)
	{
		registry.add("01-warning-receipt-persists-before-authority", _ ->
		{
			final long now = 20 * SECOND;
			final Candidate candidate = candidate(Source.REVENGE, now);
			final Encounter warned = encounter(candidate, Stage.WARN, "plan-warning-1", now, 0, 0);
			final Encounter restored = new PhantomPvpStateCodec().decode(new PhantomPvpStateCodec().encode(warned));
			PhantomAssertions.assertEquals(Stage.WARN, restored.stage(), "Warning stage did not persist.");
			PhantomAssertions.assertEquals("plan-warning-1", restored.warningReceiptId(), "Goal020 receipt did not persist.");
			PhantomAssertions.assertEquals(PhantomPvpModel.sha256("social", HASH), PhantomPvpModel.sha256("social", HASH), "Typed social idempotency hash is unstable.");
		});
	}

	private static void restart(PhantomTestRegistry registry)
	{
		registry.add("01-cooldown-and-counterpart-survive-reload", _ ->
		{
			final long now = 20 * SECOND;
			final Candidate candidate = candidate(Source.FARMING_ESCALATION, now);
			final Encounter cooling = encounter(candidate, Stage.COOLDOWN, "receipt", now - SECOND, 1, now + (300 * SECOND));
			final PhantomPvpStateCodec codec = new PhantomPvpStateCodec();
			final Encounter restored = codec.decode(codec.encode(cooling));
			PhantomAssertions.assertEquals(cooling, restored, "Bounded encounter state changed across reload.");
			PhantomAssertions.assertTrue(restored.cooldownUntilLogicalNanos() > now, "Pair cooldown did not survive reload.");
			final Candidate stale = new Candidate(1, restored.counterpart(), restored.source(), HASH, now, now + SECOND, false, true, true);
			PhantomAssertions.assertFalse(stale.currentAt(now), "Restart resumed stale authority.");
		});
	}

	private static void performance(PhantomTestRegistry registry)
	{
		registry.add("01-two-hundred-thousand-pure-policy-evaluations", context ->
		{
			final PhantomPvpPolicy policy = policy(context);
			final long now = 20 * SECOND;
			final Candidate candidate = candidate(Source.ACTUAL_ATTACK, now);
			final Encounter encounter = encounter(candidate, Stage.OBSERVE, "", 0, 0, 0);
			final RiskSnapshot risk = risk(100, 100, true);
			final long started = System.nanoTime();
			int engagements = 0;
			for (int i = 0; i < 200_000; i++)
			{
				if (policy.decide(candidate, risk, encounter, now).decision() == Decision.ENGAGE)
				{
					engagements++;
				}
			}
			final long elapsed = System.nanoTime() - started;
			PhantomAssertions.assertEquals(200_000, engagements, "Pure policy evaluation changed under load.");
			PhantomAssertions.assertTrue(elapsed < 5_000_000_000L, "Pure policy performance smoke exceeded five seconds.");
			context.record("pvpPolicyEvaluations", engagements);
			context.record("pvpPolicyElapsedNanos", elapsed);
		});
	}

	private static PhantomPvpPolicy policy(PhantomTestContext context)
	{
		return PhantomPvpPolicy.load(context.moduleRoot().resolve("dist/game/data/phantoms/pvp/pvp-policy-v1.xml"));
	}

	private static Candidate candidate(Source source, long now)
	{
		return new Candidate(1, counterpart(), source, HASH, now - SECOND, now + (120 * SECOND), true, true, true);
	}

	private static Counterpart counterpart()
	{
		return new Counterpart(CounterpartKind.HUMAN_OBJECT, 100, 100);
	}

	private static Encounter encounter(Candidate candidate, Stage stage, String warningReceipt, long warningAt, int engagements, long cooldown)
	{
		return new Encounter(candidate.profileId(), candidate.counterpart(), candidate.source(), candidate.authorityHash(), stage, warningReceipt, "", engagements, candidate.createdLogicalNanos(), Math.max(candidate.expiresLogicalNanos(), cooldown + 1), warningAt, cooldown, "test");
	}

	private static RiskSnapshot risk(int hp, int effective, boolean autoAttackable)
	{
		return new RiskSnapshot(hp, effective, 100, 4, 4, 10000, autoAttackable ? 0 : 1000, 0, 0, false, false, false, true, autoAttackable);
	}

	private static ActorSnapshot actor(double hp, double cp)
	{
		return actor(10, hp, cp);
	}

	private static ActorSnapshot actor(int objectId, double hp, double cp)
	{
		return new ActorSnapshot(objectId, 88, 0, hp, 100, 100, 100, cp, 100, false, false, false, false, false, 0, "IDLE", 0, 0);
	}

	private static PvpTargetSnapshot target(boolean sameParty, boolean peaceRestricted, boolean dead)
	{
		return target(sameParty, peaceRestricted, dead, false);
	}

	private static PvpTargetSnapshot target(boolean sameParty, boolean peaceRestricted, boolean dead, boolean autoAttackable)
	{
		return new PvpTargetSnapshot(100, 89, 0, 80, 4, 4, 10, true, true, true, false, dead, dead, true, peaceRestricted, sameParty, false, false, false, false, false, false, false, false, autoAttackable);
	}

	private static final class CombatFixture implements AutoCloseable
	{
		private final AtomicLong clock = new AtomicLong(1);
		private final AtomicBoolean cancelled = new AtomicBoolean();
		private final ManualDispatcher dispatcher = new ManualDispatcher();
		private final FakeLease lease;
		private final PhantomCombatService service;
		private final PhantomCombatMode mode;

		private CombatFixture(PhantomCombatMode mode, double cp)
		{
			this(mode, cp, LearningPolicy.OFF);
		}

		private CombatFixture(PhantomCombatMode mode, double cp, LearningPolicy learning)
		{
			this.mode = mode;
			lease = new FakeLease(cp);
			final List<SelectedSkill> skills = mode == PhantomCombatMode.RANGED_MAGIC ? List.of(new SelectedSkill(123, 1)) : List.of();
			final PhantomCombatCapabilityResolver resolver = new PhantomCombatCapabilityResolver(_ -> List.of(new CapabilityEvidence(mode.capabilityKey(), 900, skills)));
			service = new PhantomCombatService(profileId -> profileId == 1 ? lease : null, resolver, PhantomCombatPolicy.productionDefaults(4), new PhantomCombatMetrics(), clock::get, dispatcher);
			service.installLearning(learning);
			service.start();
			PhantomAssertions.assertEquals(PhantomCombatService.ServiceState.RUNNING, service.snapshot().state(), "PvP combat fixture did not start.");
		}

		private PhantomPvpCombatRequest request(Source source, boolean forceUse)
		{
			return new PhantomPvpCombatRequest(1, 100, source, HASH, mode, forceUse, false, 30, 30_000, cancelled::get);
		}

		private PhantomCombatService.StartResult start(Source source, boolean forceUse)
		{
			return service.startPvpSession(request(source, forceUse));
		}

		@Override
		public void close()
		{
			service.beginStop();
			if (dispatcher.next != null)
			{
				dispatcher.cancelNext();
			}
			PhantomAssertions.assertTrue(service.finishStop(), "PvP combat fixture did not stop.");
		}
	}

	private static final class FakeLease implements PhantomCombatActorLease
	{
		private ActorSnapshot actor;
		private LearningPolicy preparedWith;
		private List<StockPvpSkill> archivedSkills = List.of();
		private Runnable archivedRead = () -> { };
		private int learnedRank = 1;
		private SelectedSkill lastPvpSkill;
		private PvpTargetSnapshot pvpTarget = target(false, false, false, true);
		private int deathKiller = -1;
		private List<ThreatObservation> playerAttackers = List.of();
		private List<Integer> warEnemies = List.of();
		private final Set<Integer> pvpReads = new java.util.HashSet<>();
		private List<CpPotionSnapshot> potions = List.of();
		private int legacyTargetReads;
		private int legacyAttacks;
		private int legacyCasts;
		private int pvpAttacks;
		private int pvpCasts;
		private int shotsActivated;
		private int potionUses;
		private boolean lastForceUse;
		private ActionOutcome spacing = ActionOutcome.UNAVAILABLE;
		private int spacingCalls;
		private boolean movementAllowed;
		private int movements;
		private boolean returnAllowed;
		private int returnAttempts;
		private java.util.function.BooleanSupplier returnCurrent;
		private org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape.Status returnStatus =
			org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape.Status.PENDING;
		private boolean reserve = true;
		private boolean readySkill;
		private boolean skillResources = true;
		private List<SelectedSkill> additionalSkills = List.of();
		private int onlyReadySkillId;
		private int cancelledActions;

		private FakeLease(double cp)
		{
			actor = actor(100, cp);
		}

		@Override
		public ActorSnapshot actorSnapshot()
		{
			return actor;
		}

		@Override
		public ActionOutcome moveTo(int x, int y, int z, int instanceId)
		{
			if (!movementAllowed || instanceId != actor.instanceId()) { return ActionOutcome.UNAVAILABLE; }
			movements++;
			return ActionOutcome.ISSUED;
		}

		@Override
		public ActionOutcome startPvpReturn(long remainingNanos, java.util.function.BooleanSupplier current)
		{
			returnAttempts++;
			returnCurrent = current;
			return returnAllowed && remainingNanos > 0 && current.getAsBoolean() ? ActionOutcome.ISSUED : ActionOutcome.UNAVAILABLE;
		}

		@Override
		public org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape.Status pvpReturnStatus()
		{
			return returnCurrent != null && returnCurrent.getAsBoolean() ? returnStatus
				: org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape.Status.INTERRUPTED;
		}

		@Override
		public TargetSnapshot targetSnapshot(int targetObjectId)
		{
			legacyTargetReads++;
			return null;
		}

		@Override
		public PvpTargetSnapshot pvpTargetSnapshot(int targetObjectId)
		{
			pvpReads.add(targetObjectId);
			return targetObjectId == 100 ? pvpTarget : null;
		}
		@Override public int pvpDeathKillerObjectId(int targetObjectId) { return targetObjectId == 100 ? deathKiller : -1; }
		@Override public List<ThreatObservation> observedPlayerAttackers(int objectId, int limit) { return playerAttackers.stream().limit(limit).toList(); }
		@Override public List<Integer> declaredWarEnemies(int limit) { return warEnemies.stream().limit(limit).toList(); }

		@Override
		public boolean supportsSkill(SelectedSkill skill, PhantomCombatMode mode)
		{
			return false;
		}

		@Override
		public boolean supportsPvpSkill(SelectedSkill skill, PhantomCombatMode mode)
		{
			return ((skill.skillId() == 123) && (skill.skillLevel() == learnedRank) && (learnedRank > 0)) || additionalSkills.contains(skill);
		}
		@Override public List<SelectedSkill> learnedPvpSkills(PhantomCombatMode mode, int limit)
		{
			return additionalSkills.isEmpty() ? (readySkill ? List.of(new SelectedSkill(123, learnedRank)) : List.of()) : additionalSkills.stream().limit(limit).toList();
		}
		@Override
		public boolean pvpSkillReady(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
		{
			return skillResources && (readySkill || mode == PhantomCombatMode.RANGED_MAGIC) && supportsPvpSkill(skill, mode)
				&& (onlyReadySkillId == 0 || onlyReadySkillId == skill.skillId());
		}

		@Override
		public List<StockPvpSkill> stockPvpSkills(PhantomCombatMode mode, int ownerObjectId, int tacticalTargetObjectId)
		{
			archivedRead.run();
			return archivedSkills;
		}

		@Override
		public LearningPolicy.Attempt preparePvpLearning(LearningPolicy learning, PhantomPvpCombatRequest request, int tacticalTargetObjectId,
			List<SelectedSkill> ready, long generation,
			org.l2jmobius.gameserver.phantoms.learning.TacticalObservationV3.StockPvpSelection archived)
		{
			preparedWith = learning;
			return null;
		}

		@Override
		public int knownSkillLevel(int skillId)
		{
			return skillId == 123 ? learnedRank : additionalSkills.stream().filter(skill -> skill.skillId() == skillId).mapToInt(SelectedSkill::skillLevel).findFirst().orElse(0);
		}

		@Override
		public ActionOutcome maintainRangedSpacing(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
		{
			PhantomAssertions.assertEquals(100, targetObjectId, "Spacing lost exact PvP owner identity.");
			if(mode==PhantomCombatMode.MELEE_PHYSICAL){return ActionOutcome.UNAVAILABLE;}
			spacingCalls++;
			return spacing;
		}

		@Override
		public List<ThreatObservation> observedAttackers(int limit)
		{
			return List.of();
		}

		@Override
		public List<LootCandidate> lootCandidates(int limit, int maximumDistance)
		{
			return List.of();
		}

		@Override
		public LootObservation observeLoot(LootCandidate candidate)
		{
			return LootObservation.INELIGIBLE;
		}

		@Override
		public List<CpPotionSnapshot> cpPotions()
		{
			return potions;
		}

		@Override
		public CpPotionUse useCpPotion(int itemObjectId, int itemId)
		{
			potionUses++;
			final var stock = potions.getFirst(); final long after = stock.count() - 1;
			potions = after == 0 ? List.of() : List.of(new CpPotionSnapshot(stock.itemObjectId(), itemId, after, stock.skillId(), stock.skillLevel(), 0, 0));
			return new CpPotionUse(CpPotionOutcome.OBSERVED_SUCCESS, itemId, stock.count(), after, actor.currentCp(), actor.currentCp() + 50, 500);
		}

		@Override
		public ShotOutcome activateShot(PhantomCombatMode mode)
		{
			shotsActivated++;
			return ShotOutcome.ACTIVATED;
		}
		@Override public boolean hasPvpShotReserve(PhantomCombatMode mode, int hits) { return reserve; }

		@Override
		public ActionOutcome attack(int targetObjectId)
		{
			legacyAttacks++;
			return ActionOutcome.ISSUED;
		}

		@Override
		public ActionOutcome attackPvp(int targetObjectId, String authorityHash)
		{
			pvpAttacks++;
			return HASH.equals(authorityHash) ? ActionOutcome.ISSUED : ActionOutcome.REJECTED;
		}

		@Override
		public ActionOutcome cast(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode)
		{
			legacyCasts++;
			return ActionOutcome.ISSUED;
		}

		@Override
		public ActionOutcome castPvp(int targetObjectId, SelectedSkill skill, PhantomCombatMode mode, boolean forceUse, String authorityHash)
		{
			pvpCasts++;
			lastPvpSkill = skill;
			lastForceUse = forceUse;
			return HASH.equals(authorityHash) ? ActionOutcome.ISSUED : ActionOutcome.REJECTED;
		}

		@Override
		public ActionOutcome pickUp(int objectId)
		{
			return ActionOutcome.REJECTED;
		}

		@Override
		public void cancelOwnedAction(PhantomOwnedAction action)
		{
			cancelledActions++;
		}

		@Override
		public RespawnOutcome respawnTown()
		{
			return RespawnOutcome.REJECTED;
		}

		@Override
		public void close()
		{
		}
	}

	private static final class ManualDispatcher implements PhantomCombatService.Dispatcher
	{
		private Runnable next;
		private ManualHandle handle;

		@Override
		public DispatchResult dispatch(Runnable runnable, long delayMillis)
		{
			PhantomAssertions.assertTrue(next == null, "PvP fixture scheduled more than one shared worker.");
			next = runnable;
			handle = new ManualHandle(this);
			return DispatchResult.accepted(handle);
		}

		private void runNext()
		{
			final Runnable runnable = next;
			PhantomAssertions.assertTrue(runnable != null, "No PvP combat pulse was scheduled.");
			next = null;
			final ManualHandle exact = handle;
			handle = null;
			exact.run(runnable);
		}

		private void cancelNext()
		{
			PhantomAssertions.assertTrue(handle.cancelIfNotStarted(), "Scheduled PvP worker could not be cancelled.");
		}
	}

	private static final class ManualHandle implements DispatchHandle
	{
		private final ManualDispatcher owner;
		private DispatchState state = DispatchState.SCHEDULED;

		private ManualHandle(ManualDispatcher owner)
		{
			this.owner = owner;
		}

		private void run(Runnable runnable)
		{
			state = DispatchState.RUNNING;
			try
			{
				runnable.run();
			}
			finally
			{
				state = DispatchState.FINISHED;
			}
		}

		@Override
		public boolean cancelIfNotStarted()
		{
			if ((state != DispatchState.SCHEDULED) || (owner.handle != this))
			{
				return false;
			}
			owner.next = null;
			owner.handle = null;
			state = DispatchState.CANCELLED;
			return true;
		}

		@Override
		public DispatchState state()
		{
			return state;
		}
	}
}
