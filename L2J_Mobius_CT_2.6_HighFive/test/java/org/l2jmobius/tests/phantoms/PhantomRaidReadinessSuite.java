/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.tests.phantoms;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.InvitationIdentity;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.InviteResult;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.MembershipOutcome;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.RespondResult;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.Response;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomCuratedKnowledgeParser;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeAuthority;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeBackend;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeBuilder;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentRequirementFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.KnowledgePage;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnPointKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgePolicy;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeService;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomStaticManorParser;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceObservation;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceStatus;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.PartySnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAuthority;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.EncounterKnowledge;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.KnowledgeReason;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.NativeRaidFacts;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.BossObservation;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.ReadinessStatus;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.TargetAvailability;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidReadinessService;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidScriptRegistry;

public final class PhantomRaidReadinessSuite implements PhantomTestSuite
{
	public enum Mode
	{
		AUTHORITY,
		FORCE,
		READINESS,
		CURRENT_CAPABILITY_READINESS
	}

	private static final long CHECKPOINT_1_SEED = 26002601L;
	private static final long CURRENT_CAPABILITY_READINESS_SEED = 26002611L;
	private static final long NOW = 1_000_000L;
	private static final String HASH = "0".repeat(64);
	private final Mode _mode;
	private Path _temporaryRoot;
	private PhantomGameKnowledgeService _knowledgeService;
	private PhantomGameKnowledgeQuery _knowledge;
	private StubPartyBackend _party;
	private StubRaidAuthority _authority;
	private PhantomRaidReadinessService _service;

	public PhantomRaidReadinessSuite(Mode mode)
	{
		_mode = mode;
	}

	@Override
	public String id()
	{
		return "raid-readiness-" + _mode.name().toLowerCase(java.util.Locale.ROOT);
	}

	@Override
	public void beforeAll(PhantomTestContext context) throws Exception
	{
		final long expectedSeed = _mode == Mode.CURRENT_CAPABILITY_READINESS ? CURRENT_CAPABILITY_READINESS_SEED : CHECKPOINT_1_SEED;
		PhantomAssertions.assertEquals(expectedSeed, context.seed(), "Raid readiness used the wrong deterministic seed.");
		if ((_mode == Mode.READINESS) || (_mode == Mode.CURRENT_CAPABILITY_READINESS))
		{
			_temporaryRoot = context.reportsDirectory().resolve("raid-readiness-" + ProcessHandle.current().pid());
			Files.createDirectories(_temporaryRoot.resolve("curated"));
			Files.writeString(_temporaryRoot.resolve("Seeds.xml"), """
				<?xml version="1.0" encoding="UTF-8"?>
				<list>
					<castle id="1">
						<crop id="2" seedId="1" mature_Id="3" reward1="4" reward2="5" alternative="false" level="10" limit_seed="100" limit_crops="200" />
					</castle>
				</list>
				""", StandardCharsets.UTF_8);
			Files.writeString(_temporaryRoot.resolve("curated/knowledge.xml"), curatedXml(), StandardCharsets.UTF_8);
			final PhantomGameKnowledgePolicy policy = PhantomGameKnowledgePolicy.productionDefaults();
			final PhantomGameKnowledgeBackend backend = discoveryBackend();
			_knowledgeService = new PhantomGameKnowledgeService(new PhantomGameKnowledgeBuilder(backend, new PhantomStaticManorParser(_temporaryRoot.resolve("Seeds.xml"), policy), new PhantomCuratedKnowledgeParser(_temporaryRoot.resolve("curated"), backend, policy), PhantomGameKnowledgeCoreSuite.topology(), policy));
			PhantomAssertions.assertTrue(_knowledgeService.start(), "Raid readiness knowledge fixture did not start.");
			_knowledge = _knowledgeService.query();
			_party = new StubPartyBackend();
			_authority = new StubRaidAuthority();
			final PhantomRaidEncounterCatalog catalog = new PhantomRaidEncounterCatalog(Map.of(
				105, new NativeRaidFacts(20, 87000, 200, 140, 2, 18, false),
				106, new NativeRaidFacts(21, 90000, 210, 145, 0, 0, true),
				107, new NativeRaidFacts(22, 100000, 220, 150, 0, 0, false)));
			_service = new PhantomRaidReadinessService(_knowledge, _party, _authority, catalog, new PhantomRaidScriptRegistry());
		}
		context.record("raid.cp1.mode", _mode.name());
	}

	@Override
	public void afterAll(PhantomTestContext context) throws Exception
	{
		if (_knowledgeService != null)
		{
			_knowledgeService.beginStop();
			_knowledgeService.finishStop();
		}
		if ((_temporaryRoot != null) && Files.exists(_temporaryRoot))
		{
			try (var stream = Files.walk(_temporaryRoot))
			{
				for (Path path : stream.sorted(Collections.reverseOrder()).toList())
				{
					Files.deleteIfExists(path);
				}
			}
		}
	}

	@Override
	public void register(PhantomTestRegistry registry)
	{
		switch (_mode)
		{
			case AUTHORITY -> authority(registry);
			case FORCE -> force(registry);
			case READINESS -> readiness(registry);
			case CURRENT_CAPABILITY_READINESS -> currentCapabilityReadiness(registry);
		}
	}

	private static void authority(PhantomTestRegistry registry)
	{
		registry.add("01-standard-raid-exact-status-policy", _ ->
		{
			PhantomAssertions.assertEquals(TargetAvailability.AVAILABLE, observation(ContentKind.RAID, 100, true, "ALIVE", true, true, false, 0L).availability(), "Exact live ALIVE raid was not available.");
			PhantomAssertions.assertEquals(TargetAvailability.UNAVAILABLE, observation(ContentKind.RAID, 100, true, "DEAD", false, false, false, NOW + 1000).availability(), "Scheduled DEAD raid was not unavailable.");
			PhantomAssertions.assertEquals(TargetAvailability.UNKNOWN, observation(ContentKind.RAID, 100, false, "UNDEFINED", false, false, false, null).availability(), "Undefined raid did not fail closed.");
			PhantomAssertions.assertEquals(TargetAvailability.UNKNOWN, observation(ContentKind.RAID, 100, true, "ALIVE", true, false, false, 0L).availability(), "Mismatched live raid identity became available.");
		});
		registry.add("02-epic-live-respawn-and-raw-status-policy", _ ->
		{
			PhantomAssertions.assertEquals(TargetAvailability.AVAILABLE, observation(ContentKind.EPIC, 101, true, "37", true, true, false, 0L).availability(), "Exact live GrandBoss was not available.");
			PhantomAssertions.assertEquals(TargetAvailability.UNAVAILABLE, observation(ContentKind.EPIC, 101, true, "91", false, false, false, NOW + 1000).availability(), "Future respawn without a live GrandBoss was not unavailable.");
			PhantomAssertions.assertEquals(TargetAvailability.UNKNOWN, observation(ContentKind.EPIC, 101, true, "0", false, false, false, 0L).availability(), "Raw epic status 0 was interpreted globally.");
			PhantomAssertions.assertEquals(TargetAvailability.UNKNOWN, observation(ContentKind.EPIC, 101, true, "91", false, false, false, 0L).availability(), "Raw epic status 91 was interpreted globally.");
		});
		registry.add("03-production-adapter-is-read-only", context ->
		{
			final String source = Files.readString(context.moduleRoot().resolve("java/org/l2jmobius/gameserver/phantoms/raid/L2jPhantomRaidAuthority.java"), StandardCharsets.UTF_8);
			PhantomAssertions.assertTrue(source.contains("getRaidBossStatusId") && source.contains("getBosses().get") && source.contains("isDefined") && source.contains("getStoredInfo") && source.contains("getBoss(npcId)") && source.contains("getStatus(npcId)") && source.contains("getStatSet(npcId)"), "Production raid authority does not use exact manager read truth.");
			for (String forbidden : List.of(".updateStatus(", ".deleteSpawn(", ".addNewSpawn(", ".setStatus(", ".addBoss(", ".setStatSet(", "ThreadPool", "ScheduledFuture"))
			{
				PhantomAssertions.assertFalse(source.contains(forbidden), "Production raid authority contains a mutation/scheduling seam: " + forbidden);
			}
		});
		registry.add("04-exact-live-location-is-read-only-and-optional", context ->
		{
			final PhantomRaidAuthority unsupported = (kind, npcId) -> observation(kind, npcId, true, kind == ContentKind.RAID ? "ALIVE" : "1", true, true, false, 0L);
			PhantomAssertions.assertFalse(unsupported.observeLocation(ContentKind.RAID, 100).isPresent(), "Default raid location authority fabricated coordinates.");
			final String source = Files.readString(context.moduleRoot().resolve("java/org/l2jmobius/gameserver/phantoms/raid/L2jPhantomRaidAuthority.java"), StandardCharsets.UTF_8);
			PhantomAssertions.assertTrue(source.contains("observeLocation") && source.contains("live.getX()") && source.contains("live.getY()") && source.contains("live.getZ()") && source.contains("live.getInstanceId()"), "Production authority does not expose exact live x/y/z/instanceId.");
			PhantomAssertions.assertTrue(source.contains("RaidBossSpawnManager.getInstance().getBosses().get(npcId)") && source.contains("GrandBossManager.getInstance().getBoss(npcId)"), "Location observation does not use exact raid/epic live identity.");
			PhantomAssertions.assertFalse(source.contains("teleToLocation") || source.contains("setXYZ"), "Read-only location authority gained movement mutation.");
		});
	}

	private static void force(PhantomTestRegistry registry)
	{
		registry.add("01-bounded-party-and-command-channel-model", _ ->
		{
			final MemberSnapshot leader = member(MemberRef.phantom(1, 100), capability("combat.tank", 900));
			final MemberSnapshot healer = member(MemberRef.real(200), capability("combat.heal", 900));
			final MemberSnapshot support = member(MemberRef.real(300), capability("combat.buff", 900));
			final PartySnapshot second = new PartySnapshot(support.ref(), List.of(support.ref()), PartyDistributionType.FINDERS_KEEPERS);
			final PartySnapshot first = new PartySnapshot(leader.ref(), List.of(leader.ref(), healer.ref()), PartyDistributionType.FINDERS_KEEPERS);
			final CurrentForceSnapshot snapshot = new CurrentForceSnapshot(leader.ref(), leader.ref(), "command-channel:100", leader.ref(), 80, 3, List.of(second, first), List.of(support, healer, leader));
			PhantomAssertions.assertTrue(snapshot.commandChannelPresent(), "CommandChannel presence was lost.");
			PhantomAssertions.assertEquals(3, snapshot.totalMemberCount(), "Current force member count changed.");
			PhantomAssertions.assertEquals(List.of(leader.ref(), healer.ref(), support.ref()), snapshot.members().stream().map(MemberSnapshot::ref).toList(), "Current force members are not deterministic.");
		});
		registry.add("02-unsupported-and-over-bound-observations-fail-closed", _ ->
		{
			final PhantomPartyBackend backend = new StubPartyBackend();
			PhantomAssertions.assertEquals(CurrentForceStatus.UNAVAILABLE, backend.currentForce(MemberRef.phantom(1, 100)).status(), "Unsupported current-force backend fabricated a group.");
			PhantomAssertions.assertEquals(CurrentForceStatus.BOUNDS_EXCEEDED, CurrentForceObservation.boundsExceeded().status(), "Over-bound current force did not fail closed.");
		});
		registry.add("03-production-snapshot-starts-from-exact-actor", context ->
		{
			final String source = Files.readString(context.moduleRoot().resolve("java/org/l2jmobius/gameserver/phantoms/party/L2jPhantomPartyBackend.java"), StandardCharsets.UTF_8);
			PhantomAssertions.assertTrue(source.contains("actorPlayer.getParty()") && source.contains("actorParty.getCommandChannel()") && source.contains("channel.getParties()") && source.contains("channel.getLeader()") && source.contains("channel.getLevel()"), "Goal017 current-force snapshot is missing exact Party/CommandChannel reads.");
			PhantomAssertions.assertFalse(source.contains("getPlayers()"), "Goal017 current-force snapshot scans unrelated world players.");
		});
	}

	private void readiness(PhantomTestRegistry registry)
	{
		registry.add("01-content-kind-pagination-and-mismatch", _ ->
		{
			final KnowledgePage<ContentRequirementFact> first = _service.contents(ContentKind.RAID, PageRequest.first(1));
			PhantomAssertions.assertEquals(List.of("raid.mismatch"), first.values().stream().map(ContentRequirementFact::contentId).toList(), "RAID first page order changed.");
			PhantomAssertions.assertTrue(first.hasMore(), "RAID first page lost its continuation.");
			final KnowledgePage<ContentRequirementFact> second = _service.contents(ContentKind.RAID, new PageRequest(1, first.nextCursor()));
			PhantomAssertions.assertEquals(List.of("raid.synthetic"), second.values().stream().map(ContentRequirementFact::contentId).toList(), "RAID cursor page is unstable.");
			PhantomAssertions.assertEquals(_knowledge.content("raid.synthetic").orElseThrow(), second.values().getFirst(), "Exact content truth changed during pagination.");
			_party.observation = readyForce(true, true, false);
			final int calls = _authority.calls;
			PhantomAssertions.assertEquals(ReadinessStatus.TARGET_UNKNOWN, _service.assess(actor(), "raid.mismatch").status(), "RAID content/NPC kind mismatch did not fail closed.");
			PhantomAssertions.assertEquals(calls, _authority.calls, "Content mismatch reached live boss authority.");
		});
		registry.add("02-target-availability-precedes-group-readiness", _ ->
		{
			_party.observation = readyForce(true, true, false);
			_authority.raid = observation(ContentKind.RAID, 100, true, "UNDEFINED", false, false, false, null);
			PhantomAssertions.assertEquals(ReadinessStatus.TARGET_UNKNOWN, _service.assess(actor(), "raid.synthetic").status(), "Unknown target allowed readiness.");
			_authority.raid = observation(ContentKind.RAID, 100, true, "DEAD", false, false, false, NOW + 1000);
			PhantomAssertions.assertEquals(ReadinessStatus.TARGET_UNAVAILABLE, _service.assess(actor(), "raid.synthetic").status(), "Unavailable target allowed readiness.");
		});
		registry.add("03-absent-incomplete-and-over-bound-groups", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = CurrentForceObservation.partyAbsent();
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_ABSENT, _service.assess(actor(), "raid.synthetic").status(), "Actor without Party did not report GROUP_ABSENT.");
			_party.observation = force(member(actor(), capability("combat.tank", 900), capability("combat.heal", 900)));
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCOMPLETE, _service.assess(actor(), "raid.synthetic").status(), "Below-minimum Party became ready.");
			_party.observation = CurrentForceObservation.boundsExceeded();
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCOMPLETE, _service.assess(actor(), "raid.synthetic").status(), "Over-bound force fabricated readiness.");
		});
		registry.add("04-required-tank-and-healer-gate-readiness", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = readyForce(false, true, false);
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.synthetic").status(), "Missing required tank became ready.");
			_party.observation = readyForce(true, false, false);
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.synthetic").status(), "Missing required healer became ready.");
		});
		registry.add("05-unsupported-epic-fails-closed-before-capability-policy", _ ->
		{
			_authority.epic = observation(ContentKind.EPIC, 101, true, "arbitrary", true, true, false, 0L);
			_party.observation = readyForce(true, true, false);
			PhantomAssertions.assertEquals(ReadinessStatus.TARGET_UNKNOWN, _service.assess(actor(), "epic.synthetic").status(), "Unsupported EPIC entered capability policy without a CP5 encounter profile.");
			_party.observation = readyForce(true, true, true);
			PhantomAssertions.assertEquals(ReadinessStatus.TARGET_UNKNOWN, _service.assess(actor(), "epic.synthetic").status(), "Unsupported EPIC became ready after adding capabilities.");
		});
		registry.add("06-no-orchestration-or-victory-simulation", context ->
		{
			final Path root = context.moduleRoot().resolve("java/org/l2jmobius/gameserver/phantoms/raid");
			final StringBuilder source = new StringBuilder();
			for (String file : List.of("PhantomRaidReadinessService.java", "PhantomRaidAuthority.java", "L2jPhantomRaidAuthority.java", "PhantomRaidModel.java"))
			{
				source.append(Files.readString(root.resolve(file), StandardCharsets.UTF_8));
			}
			for (String forbidden : List.of("new CommandChannel", ".addParty(", ".removeParty(", ".disbandChannel(", ".invite(", "Navigation", "Combat", "ThreadPool", "ScheduledFuture", "DPS", "damage", "victory"))
			{
				PhantomAssertions.assertFalse(source.toString().contains(forbidden), "Raid CP1 crossed an orchestration boundary: " + forbidden);
			}
			final String system = Files.readString(context.moduleRoot().resolve("java/org/l2jmobius/gameserver/phantoms/PhantomSystem.java"), StandardCharsets.UTF_8);
			PhantomAssertions.assertTrue(system.contains("new PhantomRaidReadinessService") && system.contains("new L2jPhantomRaidAuthority"), "Passive production raid readiness seam is not constructed.");
		});
		registry.add("07-generic-discovery-paginates-without-live-boss-authority", _ ->
		{
			final int calls = _authority.calls;
			final KnowledgePage<EncounterKnowledge> first = _service.opportunities(ContentKind.RAID, PageRequest.first(1));
			final EncounterKnowledge early = first.values().getFirst();
			PhantomAssertions.assertEquals("raid.105", early.contentId(), "Discovery did not select the earliest native world boss first.");
			PhantomAssertions.assertTrue(early.autonomousReady(), "Exact generic world raid failed static readiness.");
			PhantomAssertions.assertEquals(1, early.profile().minimumMemberLevel(), "Selectivity was promoted to a native entry restriction.");
			PhantomAssertions.assertEquals(26, early.profile().maximumMemberLevelWhenCurseEnabled(), "Minion curse window was ignored.");
			PhantomAssertions.assertEquals(7, early.content().requirement().recommendedMinParty(), "Configured minions did not increase the recommended force.");
			PhantomAssertions.assertEquals(PhantomGameKnowledgeAuthority.DERIVED_RECOMMENDATION, early.content().requirement().authority(), "Derived projection was presented as curated data.");
			PhantomAssertions.assertTrue(first.hasMore(), "Bounded raid page omitted the continuation.");
			final var second = _service.opportunities(ContentKind.RAID, new PageRequest(1, first.nextCursor()));
			PhantomAssertions.assertEquals("raid.106", second.values().getFirst().contentId(), "Native level ordering did not survive pagination.");
			PhantomAssertions.assertEquals(calls, _authority.calls, "Static raid discovery queried live BossObservation.");
			_party.observation = CurrentForceObservation.partyAbsent();
			_authority.raid = observation(ContentKind.RAID, 105, true, "ALIVE", true, true, false, 0L);
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_ABSENT, _service.assess(actor(), early.contentId()).status(), "Exact dynamic content lookup did not reach native preflight.");
		});
		registry.add("08-discovery-inventory-keeps-unsupported-mechanics-and-epics-closed", _ ->
		{
			final int calls = _authority.calls;
			PhantomAssertions.assertEquals(KnowledgeReason.SPECIAL_MECHANICS_UNVERIFIED, _service.opportunity("raid.106").orElseThrow().reason(), "Scripted attack mechanics were treated as generic.");
			PhantomAssertions.assertEquals(KnowledgeReason.WORLD_SPAWN_UNVERIFIED, _service.opportunity("raid.107").orElseThrow().reason(), "An instance spawn was treated as world content.");
			PhantomAssertions.assertEquals(KnowledgeReason.EPIC_CONTRACT_UNVERIFIED, _service.opportunity("epic.synthetic").orElseThrow().reason(), "GrandBoss was admitted by the generic RAID profile.");
			PhantomAssertions.assertEquals(ReadinessStatus.TARGET_UNKNOWN, _service.assess(actor(), "raid.106").status(), "Unsupported mechanics reached preflight.");
			PhantomAssertions.assertEquals(calls, _authority.calls, "Unsupported content queried live boss authority.");
		});
		registry.add("09-early-force-needs-distinct-tank-and-healer", _ ->
		{
			_authority.raid = observation(ContentKind.RAID, 105, true, "ALIVE", true, true, false, 0L);
			final var roster = new MemberSnapshot[] {
				member(actor(), capability("combat.tank", 100), capability("combat.heal", 100)),
				member(MemberRef.real(200)),
				member(MemberRef.real(300)),
				member(MemberRef.real(400)),
				member(MemberRef.real(500)),
				member(MemberRef.real(600)),
				member(MemberRef.real(700))
			};
			_party.observation = force(roster);
			PhantomAssertions.assertEquals("raid.group.distinct_providers_required", _service.assess(actor(), "raid.105").reason(), "One hybrid was counted as a full tank and healer at the same time.");
			roster[1] = member(MemberRef.real(200), capability("combat.heal", 100));
			_party.observation = force(roster);
			PhantomAssertions.assertTrue(_service.assess(actor(), "raid.105").groupReady(), "A distinct, currently available healer did not make an early force ready.");
		});
	}

	private static PhantomGameKnowledgeBackend discoveryBackend()
	{
		final var base = new PhantomGameKnowledgeCoreSuite.SyntheticBackend(false, false, false, 25d, false, 0);
		return new PhantomGameKnowledgeBackend()
		{
			@Override
			public BackendData load(PhantomGameKnowledgePolicy policy)
			{
				final BackendData source = base.load(policy);
				final List<NpcFact> npcs = new ArrayList<>(source.npcs());
				final List<SpawnFact> spawns = new ArrayList<>(source.spawns());
				for (int npcId : List.of(105, 106, 107))
				{
					npcs.add(new NpcFact(npcId, npcId - 85, NpcKind.RAID_BOSS, true, true, false, 100, 10, PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT));
					spawns.add(new SpawnFact(npcId, 0, npcId == 107 ? 1 : 0, 2000, 2000, 0, 1, 0, SpawnPointKind.EXACT, null, 6, PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT));
				}
				return new BackendData(source.items(), npcs, source.drops(), spawns, source.recipes(), source.classes(), source.completeClassSkills());
			}

			@Override
			public boolean sourceExists(String relativeDatapackPath)
			{
				return base.sourceExists(relativeDatapackPath);
			}
		};
	}

	private void currentCapabilityReadiness(PhantomTestRegistry registry)
	{
		registry.add("01-required-healer-must-be-ready-now", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(MemberRef.real(200), true, capability("combat.heal", 1000, false)), member(MemberRef.real(300)));
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.synthetic").status(), "Dead healer with learned intrinsic capability became raid-ready.");
		});
		registry.add("02-required-resurrection-must-be-ready-now", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(MemberRef.real(200), capability("combat.heal", 1000)), member(MemberRef.real(300), capability("combat.resurrection", 1000, false)));
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.resurrection").status(), "Unavailable resurrection capability became raid-ready.");
		});
		registry.add("03-ready-now-capabilities-satisfy-normally", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = readyForce(true, true, true);
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_READY, _service.assess(actor(), "raid.resurrection").status(), "Currently ready required capabilities did not satisfy raid readiness.");
		});
		registry.add("04-rank-and-count-still-gate", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(MemberRef.real(200), capability("combat.heal", 849)), member(MemberRef.real(300)));
			final var rankFailure = _service.assess(actor(), "raid.synthetic");
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, rankFailure.status(), "Ready capability below minimum rank satisfied raid readiness.");
			PhantomAssertions.assertEquals(0, rankFailure.capabilities().stream().filter(value -> value.requirement().capabilityKey().equals("combat.heal")).findFirst().orElseThrow().satisfyingMembers(), "Below-rank healer contributed to satisfying member count.");
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(MemberRef.real(200)), member(MemberRef.real(300)));
			final var countFailure = _service.assess(actor(), "raid.synthetic");
			final var healerCount = countFailure.capabilities().stream().filter(value -> value.requirement().capabilityKey().equals("combat.heal")).findFirst().orElseThrow();
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, countFailure.status(), "Zero ready healers satisfied a required healer count.");
			PhantomAssertions.assertEquals(1, healerCount.requirement().minimumCount(), "Focused healer minimumCount fixture changed.");
			PhantomAssertions.assertEquals(0, healerCount.satisfyingMembers(), "Missing healer contributed to satisfying member count.");
			PhantomAssertions.assertFalse(healerCount.satisfied(), "Required healer count was satisfied without a contributing member.");
		});
		registry.add("05-unavailable-optional-capability-is-non-fatal", _ ->
		{
			_authority.raid = availableRaid();
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(MemberRef.real(200), capability("combat.heal", 1000)), member(MemberRef.real(300), capability("combat.buff", 1000, false)));
			final var readiness = _service.assess(actor(), "raid.synthetic");
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_READY, readiness.status(), "Unavailable optional capability blocked otherwise ready raid group.");
			PhantomAssertions.assertTrue(readiness.capabilities().stream().anyMatch(value -> !value.requirement().required() && !value.satisfied()), "Unavailable optional capability was not retained as unsatisfied evidence.");
		});
		registry.add("06-target-required-support-binds-only-current-party-target", _ ->
		{
			_authority.raid = availableRaid();
			final MemberRef healer = MemberRef.real(200);
			final MemberCapability unbound = new MemberCapability("combat.heal", "current", 1000, 500, 1, "SINGLE_TARGET", true, true, false, "target_required", 1000, "test.native_probe");
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(healer, unbound), member(MemberRef.real(300)));
			_party.boundCapabilities = List.of();
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.synthetic").status(), "Missing legal target was treated as ready support.");
			_party.boundCapabilities = List.of(new MemberCapability("combat.heal", "current", 1000, 500, 1, "SINGLE_TARGET", true, true, true, "ready", 1000, "test.native_probe"));
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_READY, _service.assess(actor(), "raid.synthetic").status(), "Ready native support bound to the exact current Party target was ignored.");
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(healer, true, unbound), member(MemberRef.real(300)));
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.synthetic").status(), "Target binding revived a dead provider.");
			final MemberCapability noMp = new MemberCapability("combat.heal", "current", 1000, 500, 1, "SINGLE_TARGET", true, true, false, "insufficient_mp_or_hp", 1000, "test.native_probe");
			_party.observation = force(member(actor(), capability("combat.tank", 1000)), member(healer, noMp), member(MemberRef.real(300)));
			PhantomAssertions.assertEquals(ReadinessStatus.GROUP_INCAPABLE, _service.assess(actor(), "raid.synthetic").status(), "Target binding bypassed a native resource refusal.");
			_party.boundCapabilities = List.of();
		});
	}

	private static BossObservation availableRaid()
	{
		return observation(ContentKind.RAID, 100, true, "ALIVE", true, true, false, 0L);
	}

	private static BossObservation observation(ContentKind kind, int npcId, boolean defined, String rawStatus, boolean live, boolean exact, boolean dead, Long respawn)
	{
		return new BossObservation(kind, npcId, defined, rawStatus, live, exact, dead, respawn, NOW, "test.authority");
	}

	private static MemberRef actor()
	{
		return MemberRef.phantom(1, 100);
	}

	private static CurrentForceObservation readyForce(boolean tank, boolean healer, boolean resurrection)
	{
		final List<MemberCapability> leaderCapabilities = tank ? List.of(capability("combat.tank", 1000)) : List.of();
		final List<MemberCapability> healerCapabilities = healer ? List.of(capability("combat.heal", 1000)) : List.of();
		final List<MemberCapability> supportCapabilities = resurrection ? List.of(capability("combat.resurrection", 1000)) : List.of();
		return force(member(actor(), leaderCapabilities.toArray(MemberCapability[]::new)), member(MemberRef.real(200), healerCapabilities.toArray(MemberCapability[]::new)), member(MemberRef.real(300), supportCapabilities.toArray(MemberCapability[]::new)));
	}

	private static CurrentForceObservation force(MemberSnapshot... members)
	{
		final List<MemberSnapshot> snapshots = List.of(members);
		final List<MemberRef> references = snapshots.stream().map(MemberSnapshot::ref).toList();
		final PartySnapshot party = new PartySnapshot(references.getFirst(), references, PartyDistributionType.FINDERS_KEEPERS);
		return CurrentForceObservation.available(new CurrentForceSnapshot(references.getFirst(), references.getFirst(), "", null, 0, references.size(), List.of(party), snapshots));
	}

	private static MemberSnapshot member(MemberRef reference, MemberCapability... capabilities)
	{
		return member(reference, false, capabilities);
	}

	private static MemberSnapshot member(MemberRef reference, boolean dead, MemberCapability... capabilities)
	{
		return new MemberSnapshot(reference, 1, 0, 0, 0, 0, 100, 100, 100, dead, false, false, false, 0, List.of(), List.of(capabilities), HASH);
	}

	private static MemberCapability capability(String key, int rank)
	{
		return capability(key, rank, true);
	}

	private static MemberCapability capability(String key, int rank, boolean readyNow)
	{
		return new MemberCapability(key, "test", rank, 500, 1, "SELF", true, true, readyNow, readyNow ? "ready" : "not.ready", rank, "test.fixture");
	}

	private String curatedXml()
	{
		final StringBuilder result = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<knowledge schemaVersion=\"1\" datasetId=\"raid-readiness\" datasetVersion=\"1\">\n");
		for (String capability : PhantomGameKnowledgeBuilder.REQUIRED_CAPABILITIES.stream().sorted().toList())
		{
			result.append("\t<classCapability classId=\"1\" capabilityKey=\"").append(capability).append("\" rank=\"1000\">\n\t\t<skill id=\"500\" level=\"1\" />\n\t\t<source path=\"data/source.xml\" />\n\t</classCapability>\n");
		}
		if (_mode == Mode.CURRENT_CAPABILITY_READINESS)
		{
			result.append("""
					<contentRequirement contentId="raid.resurrection" contentKind="RAID" npcId="100" recommendedMinParty="3" recommendedMaxParty="9">
						<requirement capabilityKey="combat.tank" minimumCount="1" minimumRank="850" required="true" />
						<requirement capabilityKey="combat.heal" minimumCount="1" minimumRank="900" required="true" />
						<requirement capabilityKey="combat.resurrection" minimumCount="1" minimumRank="900" required="true" />
						<source path="data/source.xml" />
					</contentRequirement>
					""");
		}
		result.append("""
				<contentRequirement contentId="rift.synthetic" contentKind="RIFT" recommendedMinParty="1" recommendedMaxParty="9">
					<requirement capabilityKey="combat.tank" minimumCount="1" minimumRank="800" required="true" />
					<source path="data/source.xml" />
				</contentRequirement>
				<contentRequirement contentId="raid.mismatch" contentKind="RAID" npcId="101" recommendedMinParty="1" recommendedMaxParty="9">
					<requirement capabilityKey="combat.tank" minimumCount="1" minimumRank="800" required="true" />
					<source path="data/source.xml" />
				</contentRequirement>
				<contentRequirement contentId="raid.synthetic" contentKind="RAID" npcId="100" recommendedMinParty="3" recommendedMaxParty="9">
					<requirement capabilityKey="combat.tank" minimumCount="1" minimumRank="800" required="true" />
					<requirement capabilityKey="combat.heal" minimumCount="1" minimumRank="850" required="true" />
					<requirement capabilityKey="combat.buff" minimumCount="1" minimumRank="800" required="false" />
					<source path="data/source.xml" />
				</contentRequirement>
				<contentRequirement contentId="epic.synthetic" contentKind="EPIC" npcId="101" recommendedMinParty="3" recommendedMaxParty="45">
					<requirement capabilityKey="combat.tank" minimumCount="1" minimumRank="850" required="true" />
					<requirement capabilityKey="combat.heal" minimumCount="1" minimumRank="900" required="true" />
					<requirement capabilityKey="combat.resurrection" minimumCount="1" minimumRank="900" required="true" />
					<requirement capabilityKey="combat.buff" minimumCount="1" minimumRank="850" required="false" />
					<source path="data/source.xml" />
				</contentRequirement>
			</knowledge>
			""");
		return result.toString();
	}

	private static final class StubRaidAuthority implements PhantomRaidAuthority
	{
		private BossObservation raid = availableRaid();
		private BossObservation epic = observation(ContentKind.EPIC, 101, true, "test", true, true, false, 0L);
		private int calls;

		@Override
		public BossObservation observe(ContentKind contentKind, int npcId)
		{
			calls++;
			return contentKind == ContentKind.RAID ? raid : epic;
		}
	}

	private static class StubPartyBackend implements PhantomPartyBackend
	{
		private CurrentForceObservation observation = CurrentForceObservation.unavailable("test.unavailable");
		private List<MemberCapability> boundCapabilities = List.of();

		@Override public OptionalLong managedProfileId(int characterObjectId) { return OptionalLong.empty(); }
		@Override public Optional<MemberRef> currentMember(long profileId) { return Optional.empty(); }
		@Override public InviteResult invite(MemberRef requester, MemberRef target, PartyDistributionType distribution) { throw new UnsupportedOperationException(); }
		@Override public RespondResult respond(MemberRef invitee, Response response, InvitationIdentity identity) { throw new UnsupportedOperationException(); }
		@Override public MembershipOutcome leave(MemberRef member) { throw new UnsupportedOperationException(); }
		@Override public MembershipOutcome expel(MemberRef requester, MemberRef member) { throw new UnsupportedOperationException(); }
		@Override public MembershipOutcome transferLeader(MemberRef requester, MemberRef member) { throw new UnsupportedOperationException(); }
		@Override public Optional<PartySnapshot> observe(MemberRef member) { return Optional.empty(); }
		@Override public Optional<MemberSnapshot> memberSnapshot(MemberRef member) { return Optional.empty(); }
		@Override public CurrentForceObservation currentForce(MemberRef actor) { return observation; }
		@Override public List<MemberCapability> capabilities(MemberRef actor, int exactTargetObjectId) { return actor.equals(MemberRef.real(200)) && (exactTargetObjectId == 100) ? boundCapabilities : List.of(); }
		@Override public boolean materialize(long profileId) { return false; }
	}
}
