/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.raid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeAuthority;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.CapabilityRequirement;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentRequirementFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.KnowledgePage;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.NpcKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.SpawnPointKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeSnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterProfile.EntryKind;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.ContentSnapshot;

/**
 * Static encounter facts and recommendations. Availability belongs to exact encounter preflight.
 */
public final class PhantomRaidEncounterCatalog
{
	public static final String QUEEN_ANT = "epic.29001";
	public static final String ZAKEN_83 = "epic.zaken.83";
	public static final int QUEEN_ANT_NPC_ID = 29001;
	public static final int ZAKEN_83_NPC_ID = 29181;
	public static final int ZAKEN_ENTRY_NPC_ID = 32713;
	public static final int ZAKEN_83_TEMPLATE_ID = 135;
	private static final int CURSE_LEVEL_GAP = 8;
	private static final List<EventType> SPECIAL_MECHANIC_EVENTS = List.of(EventType.ON_ATTACKABLE_ATTACK, EventType.ON_ATTACKABLE_AGGRO_RANGE_ENTER, EventType.ON_NPC_HATE, EventType.ON_NPC_SKILL_FINISHED, EventType.ON_NPC_SPAWN, EventType.ON_NPC_CAN_BE_SEEN);
	private final Map<Integer, NativeRaidFacts> _nativeRaids;

	public PhantomRaidEncounterCatalog()
	{
		this(Map.of());
	}

	public PhantomRaidEncounterCatalog(Map<Integer, NativeRaidFacts> nativeRaids)
	{
		_nativeRaids = Map.copyOf(nativeRaids);
	}

	public static PhantomRaidEncounterCatalog fromLoadedData()
	{
		final NpcData npcs = NpcData.getInstance();
		final Map<Integer, NativeRaidFacts> facts = new HashMap<>();
		for (NpcTemplate template : npcs.getTemplates(value -> value.isType("RaidBoss")))
		{
			final var minions = template.getParameters().getMinionList("Privates");
			boolean specialMechanics = hasSpecialMechanics(template);
			int minimumMinionLevel = 0;
			for (var minion : minions)
			{
				final NpcTemplate subtype = npcs.getTemplate(minion.getId());
				if (subtype == null)
				{
					specialMechanics = true;
					continue;
				}
				final int level = Byte.toUnsignedInt(subtype.getLevel());
				specialMechanics |= (level == 0) || hasSpecialMechanics(subtype);
				minimumMinionLevel = minimumMinionLevel == 0 ? level : Math.min(minimumMinionLevel, level);
			}
			// MinionHolder#getCount rolls a random amount. Use configured types as deterministic evidence.
			facts.put(template.getId(), new NativeRaidFacts(Byte.toUnsignedInt(template.getLevel()), template.getBaseHpMax(), template.getBasePDef(), template.getBaseMDef(), minions.size(), minimumMinionLevel, specialMechanics));
		}
		return new PhantomRaidEncounterCatalog(facts);
	}

	private static boolean hasSpecialMechanics(NpcTemplate template)
	{
		return template.isUndying() || SPECIAL_MECHANIC_EVENTS.stream().anyMatch(template::hasListener);
	}

	public Optional<PhantomRaidEncounterProfile> resolve(ContentSnapshot content)
	{
		if (content == null)
		{
			return Optional.empty();
		}
		final var requirement = content.requirement();
		final var npc = content.npc();
		if (requirement.contentKind() == ContentKind.RAID)
		{
			if (requirement.authority() == PhantomGameKnowledgeAuthority.DERIVED_RECOMMENDATION)
			{
				final NativeRaidFacts facts = _nativeRaids.get(npc.npcId());
				if ((genericTemplateReason(npc, facts) != null) || !requirement.equals(genericRecommendation(npc, facts)))
				{
					return Optional.empty();
				}
				return Optional.of(PhantomRaidEncounterProfile.create(requirement.contentId(), ContentKind.RAID, npc.npcId(), NpcKind.RAID_BOSS, EntryKind.OPEN_WORLD, 0, 0, npc.level(), requirement.recommendedMinParty(), requirement.recommendedMaxParty(), 1, curseCeiling(npc, facts), 0, requirement.requirements()));
			}
			final boolean sheshark = "raid.25199".equals(requirement.contentId());
			if (sheshark && (npc.npcId() != 25199 || npc.level() != 72 || npc.kind() != NpcKind.RAID_BOSS)) { return Optional.empty(); }
			// Stock25200/25201 minions are level71; native nearby support also receives the unchanged +8 raid curse.
			return Optional.of(PhantomRaidEncounterProfile.create(requirement.contentId(), ContentKind.RAID, npc.npcId(), NpcKind.RAID_BOSS, EntryKind.OPEN_WORLD, 0, 0, Math.max(1, npc.level()), requirement.recommendedMinParty(), requirement.recommendedMaxParty(), 1, sheshark ? 79 : 0, 0, requirement.requirements()));
		}
		if (QUEEN_ANT.equals(requirement.contentId()) && (npc.npcId() == QUEEN_ANT_NPC_ID) && (npc.kind() == NpcKind.GRAND_BOSS) && (npc.level() == 40))
		{
			return Optional.of(PhantomRaidEncounterProfile.create(QUEEN_ANT, ContentKind.EPIC, QUEEN_ANT_NPC_ID, NpcKind.GRAND_BOSS, EntryKind.OPEN_WORLD, 0, 0, 40, requirement.recommendedMinParty(), requirement.recommendedMaxParty(), 1, 48, 2000, requirement.requirements()));
		}
		if (ZAKEN_83.equals(requirement.contentId()) && (npc.npcId() == ZAKEN_83_NPC_ID) && (npc.kind() == NpcKind.GRAND_BOSS) && (npc.level() == 83) && (requirement.recommendedMinParty() == 9) && (requirement.recommendedMaxParty() == 27))
		{
			return Optional.of(PhantomRaidEncounterProfile.create(ZAKEN_83, ContentKind.EPIC, ZAKEN_83_NPC_ID, NpcKind.GRAND_BOSS, EntryKind.SCRIPTED, ZAKEN_ENTRY_NPC_ID, ZAKEN_83_TEMPLATE_ID, 83, 9, 27, 78, 0, 0, requirement.requirements()));
		}
		return Optional.empty();
	}

	KnowledgeIndex index(PhantomGameKnowledgeSnapshot knowledge)
	{
		final Map<String, EncounterKnowledge> encounters = new HashMap<>();
		final var representedNpcs = new HashSet<Integer>();
		for (ContentRequirementFact requirement : knowledge.contentRequirements())
		{
			final NpcKind expected = switch (requirement.contentKind())
			{
				case RAID -> NpcKind.RAID_BOSS;
				case EPIC -> NpcKind.GRAND_BOSS;
				default -> null;
			};
			if ((expected == null) || (requirement.npcId() == null))
			{
				continue;
			}
			final NpcFact npc = knowledge.npcById().get(requirement.npcId());
			if ((npc == null) || (npc.kind() != expected))
			{
				continue;
			}
			final ContentSnapshot content = new ContentSnapshot(requirement, npc, knowledge.contentRequirementHash());
			final var profile = resolve(content).orElse(null);
			final EncounterKnowledge encounter = profile == null ? notReady(requirement.contentId(), requirement.contentKind(), npc, content, epicOrProfileReason(requirement.contentId(), npc), false) : supported(content, profile);
			encounters.put(requirement.contentId(), encounter);
			representedNpcs.add(npc.npcId());
		}
		for (NpcFact npc : knowledge.npcs())
		{
			if (representedNpcs.contains(npc.npcId()))
			{
				continue;
			}
			if (npc.kind() == NpcKind.RAID_BOSS)
			{
				final String id = raidId(npc);
				encounters.putIfAbsent(id, genericEncounter(knowledge, npc, id));
			}
			else if (npc.kind() == NpcKind.GRAND_BOSS)
			{
				final String id = "epic." + npc.npcId();
				encounters.putIfAbsent(id, notReady(id, ContentKind.EPIC, npc, null, epicOrProfileReason(id, npc), false));
			}
		}
		return new KnowledgeIndex(encounters, knowledge.policy().maximumQueryPageSize());
	}

	private EncounterKnowledge genericEncounter(PhantomGameKnowledgeSnapshot knowledge, NpcFact npc, String id)
	{
		final var spawns = knowledge.spawnFactsByNpc().getOrDefault(npc.npcId(), List.of());
		final boolean worldSpawn = (spawns.size() == 1) && isExactWorldSpawn(spawns.getFirst());
		if (!worldSpawn)
		{
			return notReady(id, ContentKind.RAID, npc, null, KnowledgeReason.WORLD_SPAWN_UNVERIFIED, false);
		}
		final NativeRaidFacts facts = _nativeRaids.get(npc.npcId());
		final KnowledgeReason templateReason = genericTemplateReason(npc, facts);
		if (templateReason != null)
		{
			return notReady(id, ContentKind.RAID, npc, null, templateReason, true);
		}
		final ContentRequirementFact requirement = genericRecommendation(npc, facts);
		final String evidence = PhantomPartyModel.sha256(knowledge.spawnHash() + '|' + knowledge.npcDropSpoilHash() + '|' + npc.npcId() + '|' + facts + '|' + requirement).toLowerCase(Locale.ROOT);
		final ContentSnapshot content = new ContentSnapshot(requirement, npc, evidence);
		return supported(content, resolve(content).orElseThrow());
	}

	private static boolean isExactWorldSpawn(SpawnFact spawn)
	{
		return (spawn.instanceId() == 0) && (spawn.pointKind() == SpawnPointKind.EXACT) && (spawn.amount() == 1) && (spawn.authority() == PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT);
	}

	private static KnowledgeReason genericTemplateReason(NpcFact npc, NativeRaidFacts facts)
	{
		if ((npc.kind() != NpcKind.RAID_BOSS) || (npc.authority() != PhantomGameKnowledgeAuthority.SERVER_LOADER_FACT) || !npc.attackable() || !npc.targetable())
		{
			return KnowledgeReason.NPC_KIND_OR_FLAGS_UNVERIFIED;
		}
		if ((facts == null) || (npc.level() < 1) || (facts.level() != npc.level()) || !Double.isFinite(facts.maximumHp()) || (facts.maximumHp() <= 0) || (facts.physicalDefense() <= 0) || (facts.magicDefense() <= 0))
		{
			return KnowledgeReason.NATIVE_TEMPLATE_UNVERIFIED;
		}
		return facts.specialMechanics() || ((facts.minionTypes() > 0) && (facts.minimumMinionLevel() < 1)) ? KnowledgeReason.SPECIAL_MECHANICS_UNVERIFIED : null;
	}

	private static ContentRequirementFact genericRecommendation(NpcFact npc, NativeRaidFacts facts)
	{
		final boolean highPower = (facts.maximumHp() > 5000d * npc.level()) || (Math.max(facts.physicalDefense(), facts.magicDefense()) > 15L * npc.level());
		final int minimum = Math.min(9, 5 + (highPower ? 2 : 0) + Math.min(2, facts.minionTypes()));
		// An expedition needs coverage. The native boss has no corresponding composition gate.
		final var coverage = List.of(new CapabilityRequirement("combat.tank", 1, 1, true), new CapabilityRequirement("combat.heal", 1, 1, true));
		return new ContentRequirementFact(raidId(npc), ContentKind.RAID, npc.npcId(), null, null, minimum, 9, coverage, List.of("server:NpcData", "server:SpawnTable"), PhantomGameKnowledgeAuthority.DERIVED_RECOMMENDATION);
	}

	private static int curseCeiling(NpcFact npc, NativeRaidFacts facts)
	{
		final int lowestTarget = facts.minionTypes() == 0 ? npc.level() : Math.min(npc.level(), facts.minimumMinionLevel());
		return Math.min(255, lowestTarget + CURSE_LEVEL_GAP);
	}

	private static String raidId(NpcFact npc)
	{
		return "raid." + npc.npcId();
	}

	private static EncounterKnowledge supported(ContentSnapshot content, PhantomRaidEncounterProfile profile)
	{
		final int suggestedLevel = Math.max(profile.minimumMemberLevel(), profile.targetLevel() - 4);
		return new EncounterKnowledge(profile.contentId(), profile.contentKind(), content.npc(), content, profile, true, true, KnowledgeStatus.AUTONOMOUS_READY, KnowledgeReason.CURRENT_PREFLIGHT_REQUIRED, suggestedLevel);
	}

	private static EncounterKnowledge notReady(String id, ContentKind kind, NpcFact npc, ContentSnapshot content, KnowledgeReason reason, boolean entrySupported)
	{
		return new EncounterKnowledge(id, kind, npc, content, null, entrySupported, false, KnowledgeStatus.NOT_READY, reason, 0);
	}

	private static KnowledgeReason epicOrProfileReason(String id, NpcFact npc)
	{
		if ((npc.kind() == NpcKind.RAID_BOSS) || QUEEN_ANT.equals(id) || ZAKEN_83.equals(id))
		{
			return KnowledgeReason.EXACT_PROFILE_UNVERIFIED;
		}
		return switch (npc.npcId())
		{
			case 29006, 29014 -> KnowledgeReason.EPIC_OPEN_WORLD_MECHANICS_UNVERIFIED;
			case 25512, 29019, 29020, 29028, 29066, 29067, 29068, 29118 -> KnowledgeReason.EPIC_SCRIPTED_ADMISSION_UNVERIFIED;
			case 29022, 29045, 29046, 29047, 29099, 29150, 29163, 29175, 29176, 29177, 29178, 29179, 29180, 29181, 29186 -> KnowledgeReason.EPIC_INSTANCE_OR_PHASE_UNVERIFIED;
			default -> KnowledgeReason.EPIC_CONTRACT_UNVERIFIED;
		};
	}

	public enum KnowledgeStatus
	{
		AUTONOMOUS_READY,
		NOT_READY
	}

	public enum KnowledgeReason
	{
		CURRENT_PREFLIGHT_REQUIRED,
		WORLD_SPAWN_UNVERIFIED,
		NPC_KIND_OR_FLAGS_UNVERIFIED,
		NATIVE_TEMPLATE_UNVERIFIED,
		SPECIAL_MECHANICS_UNVERIFIED,
		EXACT_PROFILE_UNVERIFIED,
		ENTRY_ADAPTER_UNAVAILABLE,
		EPIC_OPEN_WORLD_MECHANICS_UNVERIFIED,
		EPIC_SCRIPTED_ADMISSION_UNVERIFIED,
		EPIC_INSTANCE_OR_PHASE_UNVERIFIED,
		EPIC_CONTRACT_UNVERIFIED
	}

	/**
	 * A discovered entry has separate entry and combat support. Autonomous support still requires current preflight.
	 */
	public record EncounterKnowledge(String contentId, ContentKind contentKind, NpcFact npc, ContentSnapshot content, PhantomRaidEncounterProfile profile, boolean entrySupported, boolean combatSupported, KnowledgeStatus status, KnowledgeReason reason, int suggestedMinimumMemberLevel)
	{
		public boolean autonomousReady()
		{
			return status == KnowledgeStatus.AUTONOMOUS_READY;
		}

		EncounterKnowledge withoutEntryAdapter()
		{
			return new EncounterKnowledge(contentId, contentKind, npc, content, profile, false, true, KnowledgeStatus.NOT_READY, KnowledgeReason.ENTRY_ADAPTER_UNAVAILABLE, suggestedMinimumMemberLevel);
		}

		String cursor()
		{
			return String.format(Locale.ROOT, "%03d:%010d:%s", npc.level(), npc.npcId(), contentId);
		}
	}

	public record NativeRaidFacts(int level, double maximumHp, int physicalDefense, int magicDefense, int minionTypes, int minimumMinionLevel, boolean specialMechanics)
	{
	}

	static final class KnowledgeIndex
	{
		private final Map<String, EncounterKnowledge> _encounters;
		private final List<IndexedEncounter> _raids;
		private final List<IndexedEncounter> _epics;
		private final int _maxPageSize;

		private KnowledgeIndex(Map<String, EncounterKnowledge> encounters, int maxPageSize)
		{
			_encounters = Map.copyOf(encounters);
			final List<IndexedEncounter> raids = new ArrayList<>();
			final List<IndexedEncounter> epics = new ArrayList<>();
			for (EncounterKnowledge encounter : encounters.values())
			{
				(encounter.contentKind() == ContentKind.RAID ? raids : epics).add(new IndexedEncounter(encounter.cursor(), encounter));
			}
			_raids = raids.stream().sorted(Comparator.comparing(IndexedEncounter::cursor)).toList();
			_epics = epics.stream().sorted(Comparator.comparing(IndexedEncounter::cursor)).toList();
			_maxPageSize = maxPageSize;
		}

		Optional<EncounterKnowledge> get(String contentId)
		{
			return Optional.ofNullable(_encounters.get(contentId));
		}

		KnowledgePage<EncounterKnowledge> page(ContentKind kind, PageRequest request)
		{
			if ((kind != ContentKind.RAID && kind != ContentKind.EPIC) || (request.limit() > _maxPageSize))
			{
				throw new IllegalArgumentException("Invalid encounter discovery page.");
			}
			final List<IndexedEncounter> encounters = kind == ContentKind.RAID ? _raids : _epics;
			int start = 0;
			if (request.afterKey() != null)
			{
				int high = encounters.size();
				while (start < high)
				{
					final int middle = (start + high) >>> 1;
					if (encounters.get(middle).cursor().compareTo(request.afterKey()) <= 0)
					{
						start = middle + 1;
					}
					else
					{
						high = middle;
					}
				}
			}
			final int end = Math.min(encounters.size(), start + request.limit());
			final boolean hasMore = end < encounters.size();
			return new KnowledgePage<>(encounters.subList(start, end).stream().map(IndexedEncounter::encounter).toList(), hasMore ? encounters.get(end - 1).cursor() : null, hasMore);
		}

		private record IndexedEncounter(String cursor, EncounterKnowledge encounter)
		{
		}
	}
}
