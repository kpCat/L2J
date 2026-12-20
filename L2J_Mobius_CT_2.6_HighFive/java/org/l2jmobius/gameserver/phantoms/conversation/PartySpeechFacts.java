/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.conversation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.LongFunction;

import org.l2jmobius.gameserver.model.groups.matching.PartyMatchRoomList;
import org.l2jmobius.gameserver.phantoms.conversation.PartySpeechPack.Role;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRoleMatcher;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.ObjectiveMode;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.RoleRequirement;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.VacancyStatus;
import org.l2jmobius.gameserver.phantoms.player.PhantomMaterializationService;

/** Read the elected leader only. An explicit Party Matching listing supplies the destination and demand. */
public record PartySpeechFacts(String group, int free, Set<Role> wanted, String evidence)
{
	static final PartySpeechFacts UNKNOWN = new PartySpeechFacts("", -1, Set.of(), "unknown");

	public record Listing(String group, MemberRef leader, int capacity, String title, List<MemberSnapshot> members, long minute)
	{
		public Listing { members = List.copyOf(members); }
	}

	public static LongFunction<Listing> live(PhantomMaterializationService materialization, PhantomPartyBackend backend)
	{
		return profile ->
		{
			final var leader = backend.currentMember(profile).orElse(null);
			if (leader == null) { return null; }
			final long epoch = backend.materializationEpoch(leader);
			final var roster = backend.observe(leader).orElse(null);
			if ((epoch <= 0) || (roster == null) || !leader.equals(roster.leader())) { return null; }
			final var observation = materialization.tryAcquireObservation(profile);
			if (observation.isEmpty()) { return null; }
			try (var lease = observation.get())
			{
				final var player = lease.player();
				final var party = player.getParty();
				if ((party == null) || (party.getLeader() != player) || (player.getObjectId() != leader.characterObjectId())) { return null; }
				final int roomId = player.getPartyRoom();
				final var rooms = PartyMatchRoomList.getInstance();
				final var room = roomId <= 0 ? null : rooms.getRoom(roomId);
				final boolean listed = (room != null) && (room.getMembers() > 0) && (room.getMembers() < room.getMaxMembers()) && (room.getOwner() == player);
				final int capacity = PhantomPartyModel.MAX_ROSTER;
				final String title = listed ? room.getTitle() : "";
				if (!listed && (roster.members().size() < capacity)) { return null; }
				final List<MemberSnapshot> members = new ArrayList<>();
				for (MemberRef ref : roster.members())
				{
					final var member = backend.memberSnapshot(ref).orElse(null);
					if ((member == null) || !member.ref().equals(ref)) { return null; }
					members.add(member);
				}
				if ((player.getParty() != party) || (epoch != backend.materializationEpoch(leader)) || !backend.observe(leader).filter(roster::equals).isPresent()
					|| (listed && ((roomId != player.getPartyRoom()) || (room != rooms.getRoom(roomId)) || (room.getOwner() != player)
						|| !title.equals(room.getTitle()) || (room.getMembers() >= room.getMaxMembers())))) { return null; }
				return new Listing(epoch + "." + System.identityHashCode(party), leader, capacity, title, members, System.currentTimeMillis() / 60000L);
			}
		};
	}

	public static PartySpeechFacts evaluate(long owner, Listing listing, PhantomPartyRoleMatcher matcher, long minute)
	{
		if ((listing == null) || (listing.minute() != minute) || (listing.leader() == null) || (listing.leader().profileId() != owner)
			|| listing.group().isBlank() || listing.members().isEmpty() || (listing.capacity() > PhantomPartyModel.MAX_ROSTER)
			|| (listing.members().size() > listing.capacity()) || listing.members().stream().noneMatch(m -> m.ref().equals(listing.leader()))
			|| (listing.members().stream().map(MemberSnapshot::ref).distinct().count() != listing.members().size())) { return UNKNOWN; }
		final int free = listing.capacity() - listing.members().size();
		final String roster = PhantomConversationModel.sha256(listing.group() + "|" + listing.members().stream().map(MemberSnapshot::ref).toList());
		if (free == 0) { return new PartySpeechFacts(listing.group(), 0, Set.of(), roster); }
		if ((listing.title() == null) || (listing.title().length() > 80)) { return UNKNOWN; }
		final String title = listing.title().toLowerCase(Locale.ROOT).strip();
		// Closed vocabulary: a negative title, a different destination or an unclassified request cannot authorise a claim.
		if (!title.matches("(?:в )?(?:каты|катакомбы) (?:\\+|нужен|ищем|нужны) (?:хил|хила|дд|танк|танка|хил и дд|дд и хил)")) { return UNKNOWN; }
		final List<RoleRequirement> requirements = new ArrayList<>();
		if (title.contains("хил")) { requirements.add(new RoleRequirement("room.heal", "support.healer", true, 1)); }
		if (title.contains("дд")) { requirements.add(new RoleRequirement("room.damage", "damage.ranged", true, 1)); }
		if (title.contains("танк")) { requirements.add(new RoleRequirement("room.tank", "frontline.guardian", true, 1)); }
		final var matched = matcher.match(ObjectiveMode.GENERAL_PVE, requirements, listing.members());
		final Set<Role> wanted = EnumSet.noneOf(Role.class);
		for (var vacancy : matched.vacancies())
		{
			if (vacancy.status() != VacancyStatus.MISSING) { return UNKNOWN; }
			wanted.add(Role.valueOf(vacancy.vacancyKey().substring("room.".length()).toUpperCase(Locale.ROOT)));
		}
		if (wanted.isEmpty() || (wanted.size() > free)) { return UNKNOWN; }
		return new PartySpeechFacts(listing.group(), free, Set.copyOf(wanted), PhantomConversationModel.sha256(roster + matched.evidenceHash() + title));
	}
}
