/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.raid;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeAuthority;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.CapabilityRequirement;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentRequirementFact;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.KnowledgePage;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeQuery;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceObservation;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceStatus;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.EncounterKnowledge;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.KnowledgeIndex;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.KnowledgeReason;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.BossObservation;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.CapabilityAssessment;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.ContentSnapshot;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.RaidReadiness;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.ReadinessStatus;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.TargetAvailability;

/**
 * Stateless feasibility join over Goal011, live boss managers and Goal017.
 */
public final class PhantomRaidReadinessService implements PhantomRaidAttemptService.ReadinessPort
{
	private static final Set<String> TARGETED_SUPPORT = Set.of("combat.heal", "combat.recharge", "combat.resurrection", "combat.buff", "combat.song", "combat.dance");
	private final PhantomGameKnowledgeQuery _knowledge;
	private final PhantomPartyBackend _party;
	private final PhantomRaidAuthority _authority;
	private final KnowledgeIndex _encounters;
	private final PhantomRaidScriptRegistry _scripts;

	public PhantomRaidReadinessService(PhantomGameKnowledgeQuery knowledge, PhantomPartyBackend party, PhantomRaidAuthority authority)
	{
		this(knowledge, party, authority, new PhantomRaidEncounterCatalog(), PhantomRaidScriptRegistry.getInstance());
	}

	public PhantomRaidReadinessService(PhantomGameKnowledgeQuery knowledge, PhantomPartyBackend party, PhantomRaidAuthority authority, PhantomRaidEncounterCatalog catalog, PhantomRaidScriptRegistry scripts)
	{
		_knowledge = Objects.requireNonNull(knowledge);
		_party = Objects.requireNonNull(party);
		_authority = Objects.requireNonNull(authority);
		_encounters = Objects.requireNonNull(catalog).index(knowledge.snapshot());
		_scripts = Objects.requireNonNull(scripts);
	}

	public KnowledgePage<ContentRequirementFact> contents(ContentKind contentKind, PageRequest page)
	{
		if ((contentKind != ContentKind.RAID) && (contentKind != ContentKind.EPIC))
		{
			throw new IllegalArgumentException("Raid readiness accepts only RAID or EPIC content.");
		}
		return _knowledge.contents(contentKind, page);
	}

	/**
	 * Bounded static discovery without reading boss availability or location.
	 */
	public KnowledgePage<EncounterKnowledge> opportunities(ContentKind contentKind, PageRequest page)
	{
		final var entries = _encounters.page(contentKind, page);
		if (contentKind == ContentKind.RAID)
		{
			return entries;
		}
		return new KnowledgePage<>(entries.values().stream().map(this::withCurrentAdapter).toList(), entries.nextCursor(), entries.hasMore());
	}

	public Optional<EncounterKnowledge> opportunity(String contentId)
	{
		return _encounters.get(Objects.requireNonNull(contentId)).map(this::withCurrentAdapter);
	}

	private EncounterKnowledge withCurrentAdapter(EncounterKnowledge encounter)
	{
		final var profile = encounter.profile();
		return (profile != null) && profile.entryGated() && !_scripts.registered(profile.contentId(), profile.entryNpcId(), profile.templateId()) ? encounter.withoutEntryAdapter() : encounter;
	}

	public RaidReadiness assess(MemberRef actor, String contentId)
	{
		Objects.requireNonNull(actor, "actor");
		if ((contentId == null) || contentId.isBlank())
		{
			throw new IllegalArgumentException("Raid readiness requires a content id.");
		}
		final CurrentForceObservation force = _party.currentForce(actor);
		final EncounterKnowledge encounter = opportunity(contentId).orElse(null);
		if (encounter == null)
		{
			final ContentRequirementFact supplied = _knowledge.content(contentId).orElse(null);
			final boolean raidContent = (supplied != null) && (supplied.npcId() != null) && ((supplied.contentKind() == ContentKind.RAID) || (supplied.contentKind() == ContentKind.EPIC));
			return result(contentId, null, null, TargetAvailability.UNKNOWN, force, List.of(), ReadinessStatus.TARGET_UNKNOWN, raidContent ? "raid.content.npc_kind_mismatch" : "raid.content.missing_or_unsupported");
		}
		final ContentSnapshot content = encounter.content();
		if (!encounter.autonomousReady())
		{
			final String reason = switch (encounter.reason())
			{
				case ENTRY_ADAPTER_UNAVAILABLE -> "raid.entry.adapter_unavailable";
				case WORLD_SPAWN_UNVERIFIED -> "raid.content.world_spawn_unverified";
				case NATIVE_TEMPLATE_UNVERIFIED, NPC_KIND_OR_FLAGS_UNVERIFIED -> "raid.content.native_template_unverified";
				case SPECIAL_MECHANICS_UNVERIFIED -> "raid.content.special_mechanics_unverified";
				default -> "raid.content.encounter_unsupported";
			};
			return result(contentId, content, null, TargetAvailability.UNKNOWN, force, List.of(), ReadinessStatus.TARGET_UNKNOWN, reason);
		}
		final var profile = encounter.profile();
		final var npc = content.npc();
		final var requirement = content.requirement();
		final BossObservation target;
		final TargetAvailability availability;
		if (profile.entryGated())
		{
			target = new BossObservation(requirement.contentKind(), npc.npcId(), true, "ENTRY_GATED", false, false, false, null, 0, "PhantomRaidScriptRegistry");
			availability = TargetAvailability.ENTRY_GATED;
		}
		else
		{
			target = _authority.observe(requirement.contentKind(), npc.npcId());
			if ((target == null) || (target.contentKind() != requirement.contentKind()) || (target.npcId() != npc.npcId()))
			{
				return result(contentId, content, null, TargetAvailability.UNKNOWN, force, List.of(), ReadinessStatus.TARGET_UNKNOWN, "raid.target.identity_mismatch");
			}
			availability = target.availability();
		}
		if ((availability != TargetAvailability.AVAILABLE) && (availability != TargetAvailability.ENTRY_GATED))
		{
			return result(contentId, content, target, availability, force, List.of(), availability == TargetAvailability.UNAVAILABLE ? ReadinessStatus.TARGET_UNAVAILABLE : ReadinessStatus.TARGET_UNKNOWN, availability == TargetAvailability.UNAVAILABLE ? "raid.target.unavailable" : "raid.target.unknown");
		}
		if (force.status() == CurrentForceStatus.PARTY_ABSENT)
		{
			return result(contentId, content, target, availability, force, List.of(), ReadinessStatus.GROUP_ABSENT, "raid.group.absent");
		}
		if ((force.status() != CurrentForceStatus.AVAILABLE) || (force.snapshot() == null))
		{
			return result(contentId, content, target, availability, force, List.of(), ReadinessStatus.GROUP_INCOMPLETE, "raid.group.unavailable_or_over_bound");
		}
		final int memberCount = force.snapshot().totalMemberCount();
		if ((memberCount < requirement.recommendedMinParty()) || (memberCount > requirement.recommendedMaxParty()))
		{
			return result(contentId, content, target, availability, force, List.of(), ReadinessStatus.GROUP_INCOMPLETE, "raid.group.outside_recommended_size");
		}
		final List<CapabilityAssessment> capabilities = new ArrayList<>(requirement.requirements().size());
		final boolean generic = requirement.authority() == PhantomGameKnowledgeAuthority.DERIVED_RECOMMENDATION;
		final Set<MemberRef> genericProviders = generic ? new HashSet<>() : Set.of();
		for (CapabilityRequirement capability : requirement.requirements())
		{
			int satisfying = 0;
			for (MemberSnapshot member : force.snapshot().members())
			{
				if (satisfiesCurrent(member, capability, force.snapshot()))
				{
					satisfying++;
					if (generic && capability.required())
					{
						genericProviders.add(member.ref());
					}
				}
			}
			capabilities.add(new CapabilityAssessment(capability, satisfying));
		}
		final boolean requiredMissing = capabilities.stream().anyMatch(capability -> capability.requirement().required() && !capability.satisfied());
		if (!requiredMissing && generic && (genericProviders.size() < 2))
		{
			return result(contentId, content, target, availability, force, capabilities, ReadinessStatus.GROUP_INCAPABLE, "raid.group.distinct_providers_required");
		}
		return result(contentId, content, target, availability, force, capabilities, requiredMissing ? ReadinessStatus.GROUP_INCAPABLE : ReadinessStatus.GROUP_READY, requiredMissing ? "raid.group.required_capability_missing" : "raid.group.ready");
	}

	static boolean satisfies(MemberSnapshot member, CapabilityRequirement requirement)
	{
		return !member.dead() && member.capabilities().stream().anyMatch(capability -> capability.capabilityKey().equals(requirement.capabilityKey()) && (capability.rank() >= requirement.minimumRank()) && capability.intrinsic() && capability.learned() && capability.readyNow());
	}

	private boolean satisfiesCurrent(MemberSnapshot member, CapabilityRequirement requirement, CurrentForceSnapshot force)
	{
		if (satisfies(member, requirement)) { return true; }
		if (member.dead() || !TARGETED_SUPPORT.contains(requirement.capabilityKey()) || member.capabilities().stream().noneMatch(capability -> capability.capabilityKey().equals(requirement.capabilityKey()) && capability.rank() >= requirement.minimumRank() && capability.intrinsic() && capability.learned() && capability.readinessReason().equals("target_required"))) { return false; }
		// A structural snapshot has no spell target. Reprobe only exact native Party partners;
		// the existing port still checks learned rank, target, resources, reuse and conditions.
		for (var party : force.parties())
		{
			if (!party.members().contains(member.ref())) { continue; }
			for (MemberSnapshot target : force.members())
			{
				if (!party.members().contains(target.ref()) || target.instanceId() != member.instanceId() || target.dead() != requirement.capabilityKey().equals("combat.resurrection")) { continue; }
				if (_party.capabilities(member.ref(), target.ref().characterObjectId()).stream().anyMatch(capability -> capability.capabilityKey().equals(requirement.capabilityKey()) && capability.rank() >= requirement.minimumRank() && capability.intrinsic() && capability.learned() && capability.readyNow())) { return true; }
			}
		}
		return false;
	}

	private static RaidReadiness result(String contentId, ContentSnapshot content, BossObservation target, TargetAvailability availability, CurrentForceObservation force, List<CapabilityAssessment> capabilities, ReadinessStatus status, String reason)
	{
		return new RaidReadiness(contentId, content, target, availability, force, capabilities, status, reason);
	}
}
