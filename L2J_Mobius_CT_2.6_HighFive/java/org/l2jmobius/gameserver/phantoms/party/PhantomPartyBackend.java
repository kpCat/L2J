/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.party;

import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.InvitationIdentity;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.InviteResult;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.MembershipOutcome;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.RespondResult;
import org.l2jmobius.gameserver.model.groups.PartyInvitationService.Response;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.TacticalDirective;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.combat.PhantomSupportEffectAuthority.Status;
import org.l2jmobius.gameserver.phantoms.combat.PhantomLearnedEscape;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.TacticalWalk;

/**
 * Copies exact live Party/Player state without exposing either mutable object.
 */
public interface PhantomPartyBackend
{
	int MAX_FORCE_PARTIES = 16;
	int MAX_FORCE_MEMBERS = 144;

	OptionalLong managedProfileId(int characterObjectId);

	Optional<MemberRef> currentMember(long profileId);

	InviteResult invite(MemberRef requester, MemberRef target, PartyDistributionType distribution);

	RespondResult respond(MemberRef invitee, Response response, InvitationIdentity identity);

	default CommandChannelInvitationService.InviteResult inviteCommandChannel(MemberRef requester, MemberRef target)
	{
		return new CommandChannelInvitationService.InviteResult(CommandChannelInvitationService.InviteOutcome.UNSUPPORTED, null);
	}

	default CommandChannelInvitationService.RespondResult respondCommandChannel(MemberRef invitee, CommandChannelInvitationService.Response response, CommandChannelInvitationService.InvitationIdentity identity)
	{
		return new CommandChannelInvitationService.RespondResult(CommandChannelInvitationService.RespondOutcome.UNSUPPORTED, identity, false);
	}

	default CommandChannelInvitationService.RespondResult acceptTemporaryCommandChannel(MemberRef invitee, CommandChannelInvitationService.InvitationIdentity identity,
		List<Integer> requesterRoster, List<Integer> inviteeRoster)
	{
		return new CommandChannelInvitationService.RespondResult(CommandChannelInvitationService.RespondOutcome.UNSUPPORTED, identity, false);
	}

	default CommandChannelInvitationService.TemporaryReleaseOutcome releaseTemporaryCommandChannel(CommandChannelInvitationService.TemporaryChannelReceipt receipt)
	{
		return CommandChannelInvitationService.TemporaryReleaseOutcome.AUTHORITY_CHANGED;
	}

	default CommandChannelInvitationService.DismissOutcome dismissCommandChannel(MemberRef requester, MemberRef target)
	{
		return CommandChannelInvitationService.DismissOutcome.UNSUPPORTED;
	}

	default CommandChannelInvitationService.CancelResult cancelCommandChannel(CommandChannelInvitationService.InvitationIdentity identity)
	{
		return new CommandChannelInvitationService.CancelResult(CommandChannelInvitationService.CancelOutcome.UNSUPPORTED, identity);
	}

	default Optional<CommandChannelInvitationService.InvitationSnapshot> observeCommandChannelInvitation(MemberRef invitee)
	{
		return Optional.empty();
	}

	MembershipOutcome leave(MemberRef member);

	MembershipOutcome expel(MemberRef requester, MemberRef member);

	MembershipOutcome transferLeader(MemberRef requester, MemberRef member);

	Optional<PartySnapshot> observe(MemberRef member);

	Optional<MemberSnapshot> memberSnapshot(MemberRef member);

	record FarmPage(List<MemberSnapshot> members, long lastExaminedProfileId)
	{
		public FarmPage { members = List.copyOf(members); }
	}

	default FarmPage materializedFarmMembers(long afterProfileId, int limit)
	{
		return new FarmPage(List.of(), afterProfileId);
	}

	/** Current managed materialization lifetime; zero never authorizes a pre-party reservation. */
	default long materializationEpoch(MemberRef member) { return 0; }

	/** Positive only for the current canonical corpse in this materialization. */
	default long nativeCorpseGeneration(MemberRef member) { return 0; }

	default OptionalInt previewLearnedRecallMillis(PartySnapshot party, long deadline) { return OptionalInt.empty(); }

	default Optional<TacticalWalk> previewPartyRetreatWalk(MemberSnapshot member, long deadline) { return Optional.empty(); }

	record PartyControlChoice(MemberRef actor, org.l2jmobius.gameserver.phantoms.combat.PhantomCombatActorLease.PartyDefensiveControl action) { }

	default boolean partyDefenseRosterCurrent(PartySnapshot party)
	{
		return observe(party.leader()).filter(observed -> observed.leader().equals(party.leader())
			&& observed.members().size() == party.members().size() && observed.members().containsAll(party.members())).isPresent();
	}

	default Optional<PartyControlChoice> previewPartyDefensiveControl(PartySnapshot party, List<MemberSnapshot> endangered, long deadline)
	{
		return Optional.empty();
	}

	default OptionalInt previewPartyMemberReturnMillis(MemberRef member) { return OptionalInt.empty(); }

	default PhantomLearnedEscape.Attempt startPartyMemberReturn(MemberRef member, long epoch, int maximumSettlementMillis, BooleanSupplier current)
	{
		return null;
	}

	default OptionalInt previewGroupHealMillis(MemberRef actor, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability capability,
		List<MemberRef> endangered)
	{
		return OptionalInt.empty();
	}

	default PhantomLearnedEscape.Attempt startLearnedRecall(PartySnapshot party, Map<MemberRef, Long> epochs, int maximumSettlementMillis, BooleanSupplier current)
	{
		return null;
	}

	/** Read-only stock identity check. No position, role or action admission is implied. */
	default boolean farmJourneyRosterCurrent(MemberRef leader, List<MemberRef> roster)
	{
		return observe(leader).filter(party -> party.leader().equals(leader) && party.members().size() == roster.size()
			&& party.members().containsAll(roster)).isPresent();
	}

	default boolean autonomousFarmReady(PartySnapshot party) { return false; }
	/** Existing owner validates its accepted claim before closing only its own work. */
	default <T> T withExecutionCompletion(java.util.function.Supplier<T> action) { return action.get(); }
	default boolean autonomousFarmAvailable(MemberRef member) { return false; }
	/** Agreement may wait for an ongoing owned pull; actual native invitation still requires idle availability. */
	default boolean autonomousFarmReservationAvailable(MemberRef member) { return autonomousFarmAvailable(member); }
	default boolean autonomousFarmConsentAvailable(MemberRef requester, MemberRef invitee, InvitationIdentity identity) { return false; }

	/** Positive absence proof for an unmaterialized restart orphan; unavailable observation is insufficient. */
	default boolean withUnmaterializedNativeAbsence(MemberRef actor, java.util.function.BooleanSupplier reconcile) { return false; }
	/** Hot activity recovery may use a completed canonical STORE to prove physical absence. */
	default boolean withStoredNativeAbsence(MemberRef actor, java.util.function.BooleanSupplier reconcile)
	{ return withUnmaterializedNativeAbsence(actor, reconcile); }

	default OptionalInt autonomousFarmTarget(PartySnapshot party, Set<MemberRef> supportMembers)
	{
		return OptionalInt.empty();
	}
	default OptionalInt autonomousFarmTarget(PartySnapshot party, Set<MemberRef> supportMembers, PhantomDomainRef source)
	{ return autonomousFarmTarget(party, supportMembers); }
	default OptionalInt autonomousFarmTarget(PartySnapshot party, Set<MemberRef> supportMembers, PhantomDomainRef source, int page)
	{ return autonomousFarmTarget(party, supportMembers, source); }
	/** Called by the existing Combat cancellation token; never selects another target. */
	default boolean autonomousFarmEncounterReady(PartySnapshot party, Set<MemberRef> supportMembers, PhantomDomainRef source, int targetObjectId) { return true; }
	default boolean autonomousFarmEncounterReady(PartySnapshot party, Set<MemberRef> supportMembers, PhantomDomainRef source, int targetObjectId,
		java.util.function.Consumer<String> refusal)
	{ return autonomousFarmEncounterReady(party, supportMembers, source, targetObjectId); }
	default String autonomousFarmWaitReason(MemberRef leader) { return "WAIT_GROUP_TARGET"; }

	default OptionalInt currentLevel(MemberRef member)
	{
		return OptionalInt.empty();
	}

	default CurrentForceObservation currentForce(MemberRef actor)
	{
		return CurrentForceObservation.unavailable("party.current_force.unsupported");
	}

	List<org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability> capabilities(MemberRef actor, int exactTargetObjectId);

	default List<org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability> capabilities(MemberRef actor, int exactTargetObjectId, boolean exactFarmHeal)
	{ return capabilities(actor, exactTargetObjectId); }

	/** Native current cast duration only; UNKNOWN never supplies an urgent speed preference. */
	default OptionalInt supportCastMillis(MemberRef actor, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability capability)
	{ return OptionalInt.empty(); }

	default OptionalInt supportDangerMillis(MemberSnapshot recipient, long deadline)
	{ return OptionalInt.empty(); }

	default Status supportEffectStatus(MemberRef actor, int exactTargetObjectId, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability capability, int rebuffRemainingSeconds)
	{
		return Status.MISSING;
	}

	default boolean protectiveMaintenance(MemberRef actor, org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberCapability capability) { return false; }
	default List<TacticalDirective> rankedMaintenance(List<TacticalDirective> ordered) { return ordered; }

	default List<PvpProtection> pvpProtection(MemberRef helper, int limit)
	{
		return List.of();
	}

	boolean materialize(long profileId);

	record PvpProtection(MemberRef protectedMember, int attackerObjectId, int priority)
	{
		public PvpProtection
		{
			if ((protectedMember == null) || (attackerObjectId <= 0) || (priority < 0) || (priority > 200))
			{
				throw new IllegalArgumentException("Invalid exact Party PvP protection evidence.");
			}
		}
	}

	record PartySnapshot(MemberRef leader, List<MemberRef> members, PartyDistributionType distribution)
	{
		public PartySnapshot
		{
			if ((leader == null) || (members == null) || members.isEmpty() || (members.size() > 9) || !members.contains(leader) || (distribution == null))
			{
				throw new IllegalArgumentException("Invalid canonical party snapshot.");
			}
			members = List.copyOf(members);
		}
	}

	enum CurrentForceStatus
	{
		AVAILABLE,
		PARTY_ABSENT,
		UNAVAILABLE,
		BOUNDS_EXCEEDED
	}

	record CurrentForceObservation(CurrentForceStatus status, CurrentForceSnapshot snapshot, String reason)
	{
		public CurrentForceObservation
		{
			Objects.requireNonNull(status, "status");
			if ((reason == null) || reason.isBlank() || ((status == CurrentForceStatus.AVAILABLE) != (snapshot != null)))
			{
				throw new IllegalArgumentException("Invalid current force observation.");
			}
		}

		public static CurrentForceObservation available(CurrentForceSnapshot snapshot)
		{
			return new CurrentForceObservation(CurrentForceStatus.AVAILABLE, Objects.requireNonNull(snapshot), "party.current_force.available");
		}

		public static CurrentForceObservation partyAbsent()
		{
			return new CurrentForceObservation(CurrentForceStatus.PARTY_ABSENT, null, "party.current_force.party_absent");
		}

		public static CurrentForceObservation unavailable(String reason)
		{
			return new CurrentForceObservation(CurrentForceStatus.UNAVAILABLE, null, reason);
		}

		public static CurrentForceObservation boundsExceeded()
		{
			return new CurrentForceObservation(CurrentForceStatus.BOUNDS_EXCEEDED, null, "party.current_force.bounds_exceeded");
		}
	}

	record CurrentForceSnapshot(MemberRef actor, MemberRef partyLeader, String commandChannelIdentity, MemberRef commandChannelLeader, int commandChannelLevel, int totalMemberCount, List<PartySnapshot> parties, List<MemberSnapshot> members)
	{
		public CurrentForceSnapshot
		{
			Objects.requireNonNull(actor, "actor");
			Objects.requireNonNull(partyLeader, "partyLeader");
			commandChannelIdentity = Objects.requireNonNull(commandChannelIdentity, "commandChannelIdentity");
			if ((commandChannelLevel < 0) || (totalMemberCount < 1) || (parties == null) || parties.isEmpty() || (parties.size() > MAX_FORCE_PARTIES) || (members == null) || members.isEmpty() || (members.size() > MAX_FORCE_MEMBERS) || (totalMemberCount != members.size()) || ((commandChannelLeader == null) != commandChannelIdentity.isEmpty()) || ((commandChannelLeader == null) != (commandChannelLevel == 0)))
			{
				throw new IllegalArgumentException("Invalid current force snapshot.");
			}
			parties = parties.stream().sorted(Comparator.comparing(party -> party.leader().stableKey())).toList();
			members = members.stream().sorted(Comparator.comparing(member -> member.ref().stableKey())).toList();
			final Set<MemberRef> memberRefs = new HashSet<>();
			for (MemberSnapshot member : members)
			{
				if (!memberRefs.add(member.ref()))
				{
					throw new IllegalArgumentException("Duplicate member in current force snapshot.");
				}
			}
			final Set<MemberRef> partyMemberRefs = new HashSet<>();
			for (PartySnapshot party : parties)
			{
				partyMemberRefs.addAll(party.members());
			}
			if (!memberRefs.equals(partyMemberRefs) || !memberRefs.contains(actor) || !memberRefs.contains(partyLeader) || ((commandChannelLeader != null) && !memberRefs.contains(commandChannelLeader)))
			{
				throw new IllegalArgumentException("Current force identities are inconsistent.");
			}
		}

		public boolean commandChannelPresent()
		{
			return commandChannelLeader != null;
		}
	}
}
