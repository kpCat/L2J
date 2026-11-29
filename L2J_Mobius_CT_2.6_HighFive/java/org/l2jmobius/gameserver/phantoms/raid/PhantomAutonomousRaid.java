/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.raid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;
import java.util.function.LongToIntFunction;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService.InvitationIdentity;
import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService.RespondOutcome;
import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService.RespondResult;
import org.l2jmobius.gameserver.model.groups.CommandChannelInvitationService.TemporaryChannelReceipt;
import org.l2jmobius.gameserver.phantoms.activity.PhantomSchedulerControlPort;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatService.ExternalActionLease;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStateStore;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStatus;
import org.l2jmobius.gameserver.phantoms.decision.PhantomGoalStore.StoredGoal;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepResult.Type;
import org.l2jmobius.gameserver.phantoms.decision.PhantomStepContext;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.ContentKind;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeModel.PageRequest;
import org.l2jmobius.gameserver.phantoms.knowledge.PhantomGameKnowledgeAuthority;
import org.l2jmobius.gameserver.phantoms.party.PhantomAutonomousFarmParty;
import org.l2jmobius.gameserver.phantoms.party.PhantomLogicalParty;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.CurrentForceSnapshot;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.FarmPage;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyBackend.PartySnapshot;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyFarmEligibility;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRendezvousState;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyTactics;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberKind;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberRef;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.MemberSnapshot;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidAssemblyService.AssemblyIdentity;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidEncounterCatalog.EncounterKnowledge;
import org.l2jmobius.gameserver.phantoms.raid.PhantomRaidModel.RecruitmentStatus;

/** Scheduler intent only. Assembly, movement, entry and combat remain owned by the existing raid handlers. */
public final class PhantomAutonomousRaid implements PhantomSchedulerControlPort
{
	private static final System.Logger LOGGER = System.getLogger(PhantomAutonomousRaid.class.getName());
	private static final String PURPOSE = "raid.expedition";
	private static final String OFFER = "raid.expedition.id";
	private static final long OFFER_MILLIS = 45_000;
	private static final long EARLY_ASSEMBLY_MILLIS = 180_000;
	private static final long ATTEMPT_MILLIS = 15 * 60_000;
	private static final long COOLDOWN_MILLIS = 5 * 60_000;
	private static final int MAX_PARTICIPANTS = 18;

	private enum Phase { OFFERED, ASSEMBLING, HANDOFF, ACTIVE, RETURNING }
	private record Participant(MemberRef actor, long epoch, StoredGoal before, PhantomGoal raid) { }

	/** Work delegated to the existing content owner after the common exact handoff. */
	public interface GroupActivity
	{
		String contentId();
		int recommendedLevel();
		boolean ready(MemberSnapshot member);
		long supportGeneration(long profileId);
		PhantomStepResult advance(PhantomStepContext context, BooleanSupplier current);
		boolean release(boolean stopping);
	}

	private static final class Offer
	{
		private final MemberRef leader;
		private volatile List<PartySnapshot> parties;
		private PhantomLogicalParty earlyParty;
		private long assemblyUntil;
		private final Map<Long, Participant> participants;
		private final EncounterKnowledge encounter;
		private final GroupActivity groupActivity;
		private final long expires;
		private final Map<Long, Boolean> answers = new ConcurrentHashMap<>();
		private final Map<Long, ExternalActionLease> support = new ConcurrentHashMap<>();
		private volatile Phase phase = Phase.OFFERED;
		private volatile boolean victory;
		private volatile TemporaryChannelReceipt temporaryChannel;
		private volatile boolean returnReleased;
		private long handoffUntil;
		private long returnUntil;

		private Offer(MemberRef leader, List<PartySnapshot> parties, Map<Long, Participant> participants, EncounterKnowledge encounter, GroupActivity groupActivity, long expires)
		{
			this.leader = leader;
			this.parties = List.copyOf(parties);
			this.participants = Map.copyOf(participants);
			this.encounter = encounter;
			this.groupActivity = groupActivity;
			this.expires = expires;
		}

		private String contentId() { return groupActivity == null ? encounter.contentId() : groupActivity.contentId(); }
	}

	private final PhantomGoalStateStore _goals;
	private final PhantomPartyBackend _party;
	private final PhantomRaidReadinessService _readiness;
	private final PhantomRaidRecruitmentService _recruitment;
	private final LongPredicate _ordinary;
	private final LongPredicate _solo;
	private final LongToIntFunction _preference;
	private final BiPredicate<MemberRef, EncounterKnowledge> _observed;
	private final LongSupplier _clock;
	private final java.util.function.BooleanSupplier _curseDisabled;
	private final BiConsumer<Long, PhantomGoal> _abort;
	private final LongFunction<FarmPage> _observedMembers;
	private final Runnable _settle;
	private final LongPredicate _nativePending;
	private final LongPredicate _settlingLoot;
	private BiFunction<MemberRef, List<MemberSnapshot>, GroupActivity> _groupContent = (_, _) -> null;
	private PhantomPartyTactics _groupTactics;
	private BiFunction<List<PhantomPartyRendezvousState.Participant>, Long, Optional<PhantomLogicalParty>> _reserveEarlyParty;
	private Predicate<PhantomLogicalParty> _confirmedEarlyParty;
	private Predicate<AssemblyIdentity> _attemptSettled;
	private Predicate<PhantomLogicalParty> _releaseEarlyParty;
	private volatile Offer _offer;
	private volatile boolean _stopping;
	private long _nextPulse;
	private long _nextOffer;
	private long _memberCursor;
	private String _raidCursor;
	private String _epicCursor;

	public PhantomAutonomousRaid(PhantomGoalStateStore goals, PhantomPartyBackend party, PhantomRaidReadinessService readiness,
		PhantomRaidRecruitmentService recruitment, LongPredicate ordinary, LongPredicate solo, LongToIntFunction preference,
		BiPredicate<MemberRef, EncounterKnowledge> observed, LongSupplier clock, java.util.function.BooleanSupplier curseDisabled,
		BiConsumer<Long, PhantomGoal> abort, LongFunction<FarmPage> observedMembers, Runnable settle,
		LongPredicate nativePending, LongPredicate settlingLoot)
	{
		_goals = Objects.requireNonNull(goals);
		_party = Objects.requireNonNull(party);
		_readiness = Objects.requireNonNull(readiness);
		_recruitment = Objects.requireNonNull(recruitment);
		_ordinary = Objects.requireNonNull(ordinary);
		_solo = Objects.requireNonNull(solo);
		_preference = Objects.requireNonNull(preference);
		_observed = Objects.requireNonNull(observed);
		_clock = Objects.requireNonNull(clock);
		_curseDisabled = Objects.requireNonNull(curseDisabled);
		_abort = Objects.requireNonNull(abort);
		_observedMembers = Objects.requireNonNull(observedMembers);
		_settle = Objects.requireNonNull(settle);
		_nativePending = Objects.requireNonNull(nativePending);
		_settlingLoot = Objects.requireNonNull(settlingLoot);
	}

	public void beginStop() { _stopping = true; }

	/** Called only after Assembly has closed and Attempt has settled its accepted native work. */
	public boolean finishStop()
	{
		final var offer = _offer;
		if (offer == null) { return true; }
		if (!finishGroupStop()) { return false; }
		releaseTemporaryChannel(offer);
		return true;
	}

	public boolean finishGroupStop()
	{
		final var offer = _offer;
		return offer == null || offer.groupActivity == null || settleSupport(offer) && offer.groupActivity.release(true);
	}

	public void installGroupContent(BiFunction<MemberRef, List<MemberSnapshot>, GroupActivity> discover, PhantomPartyTactics tactics)
	{
		_groupContent = Objects.requireNonNull(discover);
		_groupTactics = Objects.requireNonNull(tactics);
	}

	public void installReturn(Predicate<AssemblyIdentity> attemptSettled, Predicate<PhantomLogicalParty> releaseEarlyParty)
	{
		_attemptSettled = Objects.requireNonNull(attemptSettled);
		_releaseEarlyParty = Objects.requireNonNull(releaseEarlyParty);
	}

	public boolean holds(long profileId)
	{
		final var offer = _offer;
		return offer != null && (offer.phase == Phase.HANDOFF || offer.phase == Phase.ACTIVE || offer.phase == Phase.RETURNING)
			&& offer.participants.containsKey(profileId);
	}

	public void installEarlyParty(BiFunction<List<PhantomPartyRendezvousState.Participant>, Long, Optional<PhantomLogicalParty>> reserve,
		Predicate<PhantomLogicalParty> confirmed)
	{
		if (_reserveEarlyParty != null) { throw new IllegalStateException("Expedition Party owner already installed."); }
		_reserveEarlyParty = Objects.requireNonNull(reserve);
		_confirmedEarlyParty = Objects.requireNonNull(confirmed);
	}

	public boolean usesExpeditionParty(PhantomLogicalParty group)
	{
		final var offer = _offer;
		return !_stopping && offer != null && (offer.phase == Phase.ASSEMBLING || offer.phase == Phase.HANDOFF) && sameEarlyParty(offer, group);
	}

	public boolean permitsPartyFormation(PhantomLogicalParty group)
	{
		final var offer = _offer;
		return !_stopping && offer != null && offer.phase == Phase.ASSEMBLING && sameEarlyParty(offer, group)
			&& _clock.getAsLong() < offer.assemblyUntil && offer.participants.values().stream().allMatch(this::current);
	}

	private static boolean sameEarlyParty(Offer offer, PhantomLogicalParty group)
	{
		return group != null && offer.earlyParty != null && group.generation() == offer.earlyParty.generation()
			&& group.groupId().equals(offer.earlyParty.groupId());
	}

	RespondResult acceptTemporaryChannel(MemberRef actor, PhantomGoal goal, MemberRef candidate, InvitationIdentity identity)
	{
		final var offer = _offer;
		if (_stopping || offer == null || offer.phase != Phase.ACTIVE || offer.temporaryChannel != null
			|| !offer.leader.equals(actor) || !offer.participants.get(actor.profileId()).raid().equals(goal) || offer.parties.size() != 2
			|| offer.participants.values().stream().anyMatch(member -> !activeMember(member)))
		{
			return new RespondResult(RespondOutcome.REVALIDATION_FAILED, identity, false);
		}
		final var requester = offer.parties.stream().filter(party -> party.leader().equals(actor)).findFirst().orElse(null);
		final var invitee = offer.parties.stream().filter(party -> party.leader().equals(candidate)).findFirst().orElse(null);
		if (requester == null || invitee == null || requester == invitee)
		{
			return new RespondResult(RespondOutcome.REVALIDATION_FAILED, identity, false);
		}
		final var result = _party.acceptTemporaryCommandChannel(candidate, identity,
			requester.members().stream().map(MemberRef::characterObjectId).toList(),
			invitee.members().stream().map(MemberRef::characterObjectId).toList());
		if (result.temporaryReceipt() != null) { offer.temporaryChannel = result.temporaryReceipt(); }
		return result;
	}

	public boolean ordinaryReturnReady(long id, PhantomGoal root)
	{
		final var offer = _offer;
		final var member = offer == null ? null : offer.participants.get(id);
		// Terminal persistence increments the Goal revision while retaining the exact offer identity.
		return member == null || member.raid().goalId() != root.goalId()
			|| !Objects.equals(member.raid().constraints().get(OFFER), root.constraints().get(OFFER)) || offer.returnReleased;
	}

	public boolean permitsPublication(long id, PhantomGoal root)
	{
		final var offer = _offer;
		return !_stopping && offer != null && offer.phase == Phase.HANDOFF && _clock.getAsLong() < offer.handoffUntil
			&& offer.participants.containsKey(id) && offer.participants.get(id).raid().equals(root);
	}

	public static boolean isAutonomous(PhantomGoal goal)
	{
		return goal != null && PURPOSE.equals(goal.purposeKey()) && goal.constraints().containsKey(OFFER)
			&& (PhantomRaidAssemblyService.PREPARE_GOAL_TYPE.equals(goal.goalType()) || PhantomRaidAssemblyService.PARTICIPATE_GOAL_TYPE.equals(goal.goalType()));
	}

	/** Each existing Decision turn checks its own root, epoch, health and preference. */
	public void consider(long profileId)
	{
		final var offer = _offer;
		if (_stopping || offer == null || offer.phase != Phase.OFFERED || _clock.getAsLong() >= offer.expires || offer.answers.containsKey(profileId)) { return; }
		final var participant = offer.participants.get(profileId);
		if (participant == null) { return; }
		final var member = _party.memberSnapshot(participant.actor()).orElse(null);
		if (member == null || !current(participant) || !_ordinary.test(profileId))
		{
			offer.answers.putIfAbsent(profileId, false);
			return;
		}
		// Recoverable resource pressure leaves the offer open while ordinary work continues.
		if (offer.groupActivity == null ? !viable(member, offer.encounter) : !offer.groupActivity.ready(member)) { return; }
		final int recommended = offer.groupActivity == null ? offer.encounter.npc().level() : offer.groupActivity.recommendedLevel();
		final int level = _party.currentLevel(participant.actor()).orElse(0);
		final int risk = Math.max(0, recommended - level) * 4 + (100 - member.hpPercent()) / 4;
		offer.answers.putIfAbsent(profileId, 30 + _preference.applyAsInt(profileId) >= risk);
	}

	public PhantomStepResult beforeDecision(PhantomStepContext context)
	{
		final var offer = _offer;
		final var member = offer == null ? null : offer.participants.get(context.profileId());
		if (offer != null && offer.groupActivity != null && offer.phase == Phase.ACTIVE && member != null && member.raid().equals(context.goal()))
		{
			if (_stopping || !forceCurrent(offer)
				|| offer.participants.values().stream().anyMatch(participant -> !activeMember(participant) || !_solo.test(participant.actor().profileId())))
			{
				return PhantomStepResult.of(Type.REPLAN, "dungeon.expedition.waiting_for_owner");
			}
			final BooleanSupplier current = () -> !_stopping && _offer == offer && offer.phase == Phase.ACTIVE;
			if (groupSupport(offer, context.profileId(), context.logicalNowNanos(), current))
			{
				return PhantomStepResult.of(Type.REPLAN, "dungeon.expedition.party_support");
			}
			return offer.groupActivity.advance(context, current);
		}
		return beforeDecision(context.profileId(), context.goal());
	}

	private boolean groupSupport(Offer offer, long profileId, long now, BooleanSupplier current)
	{
		final var existing = offer.support.get(profileId);
		if (existing != null)
		{
			if (!PhantomPartyTactics.releaseFinishedAction(existing, now)) { return true; }
			offer.support.remove(profileId, existing);
		}
		if (_groupTactics == null || _nativePending.test(profileId)) { return false; }
		final long generation = offer.groupActivity.supportGeneration(profileId);
		if (generation == 0) { return false; }
		final var party = _party.currentForce(offer.leader).snapshot();
		if (party == null || !party.parties().equals(offer.parties)
			|| party.members().stream().anyMatch(member -> offer.groupActivity.supportGeneration(member.ref().profileId()) != generation))
		{
			return false;
		}
		final var roster = party.parties().getFirst().members();
		final var snapshots = new HashMap<MemberRef, MemberSnapshot>();
		party.members().forEach(member -> snapshots.put(member.ref(), member));
		final var healing = _groupTactics.plan(offer.leader, roster, snapshots, directive -> directive.actor().profileId() == profileId
			&& switch (directive.kind()) { case HEAL_MEMBER, CLEANSE_MEMBER, RECHARGE_MEMBER, PARTY_SUPPORT -> true; default -> false; }, true);
		for (var directive : healing)
		{
			final var lease = _groupTactics.dispatch(directive, "dungeon.support." + offer.contentId() + "." + profileId,
				now + 12_000_000_000L, () -> !current.getAsBoolean() || offer.groupActivity.supportGeneration(profileId) != generation, true).orElse(null);
			if (lease == null) { continue; }
			offer.support.put(profileId, lease);
			return true;
		}
		return false;
	}

	private static boolean settleSupport(Offer offer)
	{
		final long now = System.nanoTime();
		offer.support.entrySet().removeIf(entry -> PhantomPartyTactics.releaseFinishedAction(entry.getValue(), now));
		return offer.support.isEmpty();
	}

	public PhantomStepResult beforeDecision(long profileId, PhantomGoal goal)
	{
		final var offer = _offer;
		final var participant = offer == null ? null : offer.participants.get(profileId);
		if (participant == null || !participant.raid().equals(goal))
		{ return PhantomStepResult.of(Type.FAIL_GOAL, "raid.expedition.offer_missing"); }
		if (offer.phase == Phase.RETURNING)
		{
			return PhantomStepResult.of(offer.victory ? Type.COMPLETE_GOAL : Type.FAIL_GOAL,
				offer.victory ? "raid.expedition.victory" : "raid.expedition.closed");
		}
		if (!_stopping && offer.phase == Phase.ACTIVE && profileId == offer.leader.profileId()
			&& offer.participants.values().stream().allMatch(member -> activeMember(member) && _solo.test(member.actor().profileId()))) { return null; }
		return PhantomStepResult.of(Type.REPLAN, "raid.expedition.waiting_for_owner");
	}

	/** The exact native parties may merge through stock recruitment, without admitting another roster. */
	public boolean permitsForce(long profileId, PhantomGoal goal, CurrentForceSnapshot force)
	{
		final var offer = _offer;
		return !isAutonomous(goal) || offer != null && offer.phase == Phase.ACTIVE && offer.leader.profileId() == profileId
			&& offer.participants.get(profileId).raid().equals(goal) && force != null
			&& offer.leader.equals(force.actor()) && offer.leader.equals(force.commandChannelPresent() ? force.commandChannelLeader() : force.partyLeader())
			&& offer.parties.containsAll(force.parties()) && force.members().stream().allMatch(member ->
			{
				final var accepted = offer.participants.get(member.ref().profileId());
				return accepted != null && accepted.actor().equals(member.ref()) && accepted.epoch() == _party.materializationEpoch(member.ref());
			});
	}

	public boolean permitsCompleteForce(long profileId, PhantomGoal goal, CurrentForceSnapshot force)
	{
		final var offer = _offer;
		return !isAutonomous(goal) || offer != null && force != null && force.parties().size() == offer.parties.size()
			&& permitsForce(profileId, goal, force);
	}

	@Override
	public void onPulse()
	{
		final long now = _clock.getAsLong();
		if (_stopping || now < _nextPulse) { return; }
		_nextPulse = now + 1000;
		try
		{
			final var offer = _offer;
			if (offer != null) { advance(offer, now); }
			else if (now >= _nextOffer)
			{
				_nextOffer = now + 5000;
				_offer = discover(now);
				if (_offer != null) { trace(_offer, "observed_opportunity", now); }
			}
		}
		catch (ConcurrentModificationException superseded)
		{
			if (_offer != null && _offer.phase == Phase.HANDOFF) { beginReturn(_offer, now); }
		}
	}

	private void advance(Offer offer, long now)
	{
		switch (offer.phase)
		{
			case OFFERED ->
			{
				if (now >= offer.expires || offer.answers.containsValue(false))
				{
					trace(offer, now >= offer.expires ? "consent_expired" : "consent_refused", now);
					close(now);
				}
				else if (offer.answers.size() == offer.participants.size())
				{
					if (!forceCurrent(offer) || offer.participants.values().stream().anyMatch(member -> !current(member))) { close(now); return; }
					if (offer.parties.isEmpty())
					{
						final var roster = offer.participants.values().stream().sorted(Comparator.comparing((Participant member) -> !member.actor().equals(offer.leader))
							.thenComparingLong(member -> member.actor().profileId())).map(member -> new PhantomPartyRendezvousState.Participant(member.actor(),
								member.epoch(), member.before().goal().goalId(), member.before().goal().revision())).toList();
						if (offer.participants.values().stream().anyMatch(member -> !_solo.test(member.actor().profileId()) || !_party.autonomousFarmReservationAvailable(member.actor())))
						{ close(now); return; }
						offer.earlyParty = _reserveEarlyParty.apply(roster, now).orElse(null);
						if (offer.earlyParty == null) { close(now); return; }
						offer.assemblyUntil = now + EARLY_ASSEMBLY_MILLIS;
						offer.phase = Phase.ASSEMBLING;
						trace(offer, "all_consented_exact_party_reserved", now);
					}
					else { startHandoff(offer, now); }
				}
			}
			case ASSEMBLING ->
			{
				if (!permitsPartyFormation(offer.earlyParty) || !forceCurrent(offer)) { beginReturn(offer, now); return; }
				if (!_confirmedEarlyParty.test(offer.earlyParty)) { return; }
				final var readiness = offer.groupActivity == null ? _readiness.assess(offer.leader, offer.contentId()) : null;
				final var force = readiness == null ? _party.currentForce(offer.leader).snapshot() : readiness.force().snapshot();
				if (force == null || force.commandChannelPresent() || force.parties().size() != 1 || !force.partyLeader().equals(offer.leader)
					|| !java.util.Set.copyOf(force.parties().getFirst().members()).equals(offer.participants.values().stream().map(Participant::actor).collect(java.util.stream.Collectors.toSet())))
				{ beginReturn(offer, now); return; }
				final boolean ready = readiness == null ? force.members().stream().allMatch(offer.groupActivity::ready)
					: readiness.groupReady() && force.members().stream().allMatch(member -> viable(member, offer.encounter));
				if (!ready) { return; }
				offer.parties = force.parties();
				startHandoff(offer, now);
			}
			case HANDOFF ->
			{
				if (now >= offer.handoffUntil || !forceCurrent(offer)) { beginReturn(offer, now); return; }
				boolean complete = true;
				int requested = 0;
				for (var participant : offer.participants.values())
				{
					final long id = participant.actor().profileId();
					final var root = _goals.load(id).orElse(null);
					if (root != null && participant.raid().equals(root.goal())) { complete &= _solo.test(id); continue; }
					complete = false;
					if (!participant.before().equals(root)) { beginReturn(offer, now); return; }
					if (requested < 2 && !_goals.pendingPublicationFor(id, participant.raid()))
					{
						_goals.requestPublication(id, root.rowVersion(), participant.raid(), List.of());
						requested++;
					}
				}
				if (complete && forceCurrent(offer))
				{
					offer.phase = Phase.ACTIVE;
					trace(offer, "exact_roots_and_solo_grants_active", now);
				}
			}
			case ACTIVE ->
			{
				final var leader = offer.participants.get(offer.leader.profileId());
				final var root = _goals.load(offer.leader.profileId()).map(StoredGoal::goal).orElse(null);
				if (!leader.raid().equals(root) || now >= leader.raid().deadlineEpochMillis() + OFFER_MILLIS && !_settlingLoot.test(offer.leader.profileId())
					|| offer.groupActivity != null && !forceCurrent(offer) || offer.participants.values().stream().anyMatch(member -> !activeMember(member)))
				{
					offer.victory = root != null && root.equals(leader.raid().withStatus(PhantomGoalStatus.COMPLETED));
					beginReturn(offer, now);
					if (offer.groupActivity == null) { _abort.accept(offer.leader.profileId(), leader.raid()); }
				}
			}
			case RETURNING ->
			{
				_settle.run();
				boolean clear = true;
				for (var participant : offer.participants.values())
				{
					final long id = participant.actor().profileId();
					_goals.cancelRequestedPublication(id, participant.raid());
					final var root = _goals.load(id).map(StoredGoal::goal).orElse(null);
					clear &= root == null || !isAutonomous(root) || !Objects.equals(root.constraints().get(OFFER), participant.raid().constraints().get(OFFER));
				}
				final var goal = offer.participants.get(offer.leader.profileId()).raid();
				final var identity = new AssemblyIdentity(offer.leader.profileId(), goal.goalId(), goal.revision(), goal.target().key());
				if (!offer.returnReleased && (offer.groupActivity != null ? settleSupport(offer) && offer.groupActivity.release(false) : _attemptSettled != null && _attemptSettled.test(identity))
					&& offer.participants.keySet().stream().noneMatch(_nativePending::test))
				{
					releaseTemporaryChannel(offer);
					offer.returnReleased = offer.earlyParty == null || _releaseEarlyParty.test(offer.earlyParty);
				}
				// Unscheduled actors can restore an orphaned root later. They do not retain the singleton
				// once accepted native work has settled and their publication can no longer activate.
				if (offer.returnReleased && (clear || now >= offer.returnUntil))
				{
					trace(offer, "claims_settled_ordinary_readmission", now);
					close(now);
				}
			}
		}
	}

	private void releaseTemporaryChannel(Offer offer)
	{
		final var receipt = offer.temporaryChannel;
		if (receipt == null) { return; }
		final var result = _party.releaseTemporaryCommandChannel(receipt);
		offer.temporaryChannel = null;
		LOGGER.log(System.Logger.Level.INFO,
			"raid.expedition.channel_release content=" + offer.encounter.contentId() + " outcome=" + result);
	}

	private static void beginReturn(Offer offer, long now)
	{
		offer.returnUntil = now + OFFER_MILLIS;
		offer.phase = Phase.RETURNING;
	}

	private static void startHandoff(Offer offer, long now)
	{
		offer.handoffUntil = now + OFFER_MILLIS;
		offer.phase = Phase.HANDOFF;
		trace(offer, "consent_and_native_party_confirmed", now);
	}

	private static void trace(Offer offer, String reason, long now)
	{
		LOGGER.log(System.Logger.Level.INFO, "raid.expedition.phase content=" + offer.contentId()
			+ " phase=" + offer.phase + " reason=" + reason + " roster=" + offer.participants.size()
			+ " responses=" + offer.answers.size() + " ageMillis=" + Math.max(0, now - (offer.expires - OFFER_MILLIS)));
	}

	private void close(long now)
	{
		_offer = null;
		_nextOffer = now + COOLDOWN_MILLIS;
	}

	private boolean forceCurrent(Offer offer)
	{
		return offer.parties.stream().allMatch(party ->
			{
				final var force = _party.currentForce(party.leader()).snapshot();
				return force != null && (force.commandChannelPresent() ? offer.leader.equals(force.commandChannelLeader()) : force.parties().equals(List.of(party)))
					&& offer.parties.containsAll(force.parties());
			})
			&& offer.participants.values().stream().allMatch(member -> member.epoch() == _party.materializationEpoch(member.actor())
				&& _ordinary.test(member.actor().profileId()));
	}

	private boolean current(Participant participant)
	{
		return participant.epoch() > 0 && participant.epoch() == _party.materializationEpoch(participant.actor())
			&& participant.before().equals(_goals.load(participant.actor().profileId()).orElse(null));
	}

	private boolean activeMember(Participant participant)
	{
		return participant.epoch() == _party.materializationEpoch(participant.actor())
			&& _goals.load(participant.actor().profileId()).map(StoredGoal::goal).filter(participant.raid()::equals).isPresent();
	}

	private Offer discover(long now)
	{
		final var page = _observedMembers.apply(_memberCursor);
		_memberCursor = page.lastExaminedProfileId() == _memberCursor ? 0 : page.lastExaminedProfileId();
		final List<CurrentForceSnapshot> forces = new ArrayList<>();
		final List<MemberSnapshot> soloCandidates = new ArrayList<>();
		for (var member : page.members())
		{
			if (!_ordinary.test(member.ref().profileId())) { continue; }
			final var party = _party.observe(member.ref()).orElse(null);
			if (party == null)
			{
				final int level = _party.currentLevel(member.ref()).orElse(0);
				if (_reserveEarlyParty != null && level > 0 && member.instanceId() == 0 && _solo.test(member.ref().profileId())
					&& PhantomAutonomousFarmParty.nativeParticipant(member) && _party.autonomousFarmReservationAvailable(member.ref())) { soloCandidates.add(member); }
				continue;
			}
			if (!party.leader().equals(member.ref()) || party.members().stream().anyMatch(actor -> actor.kind() != MemberKind.PHANTOM)) { continue; }
			final var force = _party.currentForce(member.ref()).snapshot();
			if (force != null && (!force.commandChannelPresent() || member.ref().equals(force.commandChannelLeader()))
				&& force.totalMemberCount() <= MAX_PARTICIPANTS
				&& force.members().stream().allMatch(actor -> actor.ref().kind() == MemberKind.PHANTOM && !actor.dead())) { forces.add(force); }
		}
		if (forces.isEmpty() && soloCandidates.size() < 2) { return null; }
		final var raids = _readiness.opportunities(ContentKind.RAID, new PageRequest(6, _raidCursor));
		final var epics = _readiness.opportunities(ContentKind.EPIC, new PageRequest(2, _epicCursor));
		_raidCursor = raids.nextCursor();
		_epicCursor = epics.nextCursor();
		final List<EncounterKnowledge> encounters = new ArrayList<>(raids.values());
		encounters.addAll(epics.values());
		for (var force : forces)
		{
			for (var encounter : encounters)
			{
				if (!encounter.autonomousReady() || !force.members().stream().allMatch(member -> viable(member, encounter))
					|| !_observed.test(force.actor(), encounter)) { continue; }
				final var offer = offer(force, forces, encounter, now);
				if (offer != null) { return offer; }
			}
		}
		for (var encounter : raids.values())
		{
			if (!encounter.autonomousReady() || encounter.profile().entryGated()) { continue; }
			final var candidates = soloCandidates.stream().filter(member -> _party.currentLevel(member.ref()).orElse(0) < 40 && viable(member, encounter)).toList();
			if (candidates.size() < encounter.profile().minimumMembers()) { continue; }
			for (var leader : candidates)
			{
				if (!_observed.test(leader.ref(), encounter)) { continue; }
				final var roster = earlyRoster(leader, candidates, encounter);
				if (roster.isEmpty()) { continue; }
				final var offer = offer(leader.ref(), List.of(), roster, encounter, List.of(), now);
				if (offer != null) { return offer; }
			}
		}
		return discoverGroupContent(forces, soloCandidates, now);
	}

	private Offer discoverGroupContent(List<CurrentForceSnapshot> forces, List<MemberSnapshot> solo, long now)
	{
		int budget = 8;
		for (var force : forces)
		{
			if (force.commandChannelPresent() || force.parties().size() != 1 || force.totalMemberCount() < 2) { continue; }
			if (budget-- == 0) { return null; }
			final var roster = force.members().stream().map(MemberSnapshot::ref).toList();
			final var activity = _groupContent.apply(force.actor(), force.members());
			if (activity == null) { continue; }
			final var offer = offer(force.actor(), force.parties(), roster, null, activity, List.of(), now);
			if (offer != null) { return offer; }
		}
		for (var leader : solo)
		{
			if (budget-- == 0) { return null; }
			final var roster = solo.stream().filter(member -> Math.abs((long) leader.z() - member.z()) <= 200
				&& Math.hypot((double) leader.x() - member.x(), (double) leader.y() - member.y()) <= 1200)
				.sorted(Comparator.comparing((MemberSnapshot member) -> !member.ref().equals(leader.ref())).thenComparingLong(member -> member.ref().profileId()))
				.limit(6).toList();
			if (roster.size() < 2) { continue; }
			final var activity = _groupContent.apply(leader.ref(), roster);
			if (activity == null) { continue; }
			final var offer = offer(leader.ref(), List.of(), roster.stream().map(MemberSnapshot::ref).toList(), null, activity, List.of(), now);
			if (offer != null) { return offer; }
		}
		return null;
	}

	private List<MemberRef> earlyRoster(MemberSnapshot leader, List<MemberSnapshot> candidates, EncounterKnowledge encounter)
	{
		final var profile = encounter.profile();
		final int level = _party.currentLevel(leader.ref()).orElse(0);
		final var peers = candidates.stream().filter(member -> !member.ref().equals(leader.ref())
			&& Math.abs(_party.currentLevel(member.ref()).orElse(0) - level) <= 8)
			.sorted(Comparator.comparingDouble((MemberSnapshot member) -> Math.hypot((double) member.x() - leader.x(), (double) member.y() - leader.y()))
				.thenComparingLong(member -> member.ref().profileId())).toList();
		final var roster = new ArrayList<MemberSnapshot>();
		roster.add(leader);
		for (var capability : profile.requiredCapabilities())
		{
			if (!capability.required()) { continue; }
			final long present = roster.stream().filter(member -> PhantomRaidReadinessService.satisfies(member, capability)).count();
			if (present >= capability.minimumCount()) { continue; }
			final var providers = peers.stream().filter(member -> !roster.contains(member) && PhantomRaidReadinessService.satisfies(member, capability))
				.limit(capability.minimumCount() - present).toList();
			if (present + providers.size() < capability.minimumCount()) { return List.of(); }
			roster.addAll(providers);
		}
		if (encounter.content().requirement().authority() == PhantomGameKnowledgeAuthority.DERIVED_RECOMMENDATION)
		{
			final Predicate<MemberSnapshot> coversRequired = member -> profile.requiredCapabilities().stream()
				.anyMatch(requirement -> requirement.required() && PhantomRaidReadinessService.satisfies(member, requirement));
			if (roster.stream().filter(coversRequired).count() < 2)
			{
				final var alternative = peers.stream().filter(member -> !roster.contains(member) && coversRequired.test(member)).findFirst().orElse(null);
				if (alternative == null) { return List.of(); }
				roster.add(alternative);
			}
		}
		peers.stream().filter(member -> !roster.contains(member)).limit(Math.max(0, profile.minimumMembers() - roster.size())).toList().forEach(roster::add);
		return roster.size() >= profile.minimumMembers() && roster.size() <= Math.min(9, profile.maximumMembers())
			&& PhantomPartyFarmEligibility.forRoster(roster.stream().map(member -> _party.currentLevel(member.ref()).orElse(0)).toList()).isPresent()
			? roster.stream().map(MemberSnapshot::ref).toList() : List.of();
	}

	private Offer offer(CurrentForceSnapshot force, List<CurrentForceSnapshot> candidates, EncounterKnowledge encounter, long now)
	{
		final var readiness = _readiness.assess(force.actor(), encounter.contentId());
		final var parties = new ArrayList<>(force.parties());
		final List<PhantomDomainRef> sources = new ArrayList<>();
		if (!readiness.groupReady())
		{
			if (force.commandChannelPresent()) { return null; }
			// One additional standalone Party per autonomous offer. Recruitment selects the useful Party.
			final var peers = candidates.stream().filter(candidate -> !candidate.actor().equals(force.actor()) && !candidate.commandChannelPresent()
				&& force.totalMemberCount() + candidate.totalMemberCount() <= MAX_PARTICIPANTS
				&& force.totalMemberCount() + candidate.totalMemberCount() >= encounter.profile().minimumMembers()
				&& candidate.members().stream().allMatch(member -> viable(member, encounter))).toList();
			final var plan = _recruitment.plan(force.actor(), encounter.contentId(), peers.stream().map(CurrentForceSnapshot::actor).toList());
			if (plan.status() != RecruitmentStatus.CANDIDATE_SELECTED) { return null; }
			final var selected = peers.stream().filter(peer -> peer.actor().equals(plan.selectedCandidate())).findFirst().orElseThrow();
			parties.addAll(selected.parties());
			sources.add(profile(selected.actor().profileId()));
		}
		return offer(force.actor(), parties, parties.stream().flatMap(party -> party.members().stream()).toList(), encounter, sources, now);
	}

	private Offer offer(MemberRef leader, List<PartySnapshot> parties, List<MemberRef> roster, EncounterKnowledge encounter, List<PhantomDomainRef> sources, long now)
	{
		return offer(leader, parties, roster, encounter, null, sources, now);
	}

	private Offer offer(MemberRef leader, List<PartySnapshot> parties, List<MemberRef> roster, EncounterKnowledge encounter, GroupActivity groupActivity,
		List<PhantomDomainRef> sources, long now)
	{
		final Map<Long, Participant> participants = new HashMap<>();
		for (var member : roster)
		{
			final long id = member.profileId();
			final var root = _goals.load(id).orElse(null);
			final long epoch = _party.materializationEpoch(member);
			if (member.kind() != MemberKind.PHANTOM || epoch <= 0 || !_ordinary.test(id) || root == null
				|| !PhantomAutonomousFarmParty.ordinaryIntent(id, root.goal())
				|| _goals.publication(id).filter(row -> row.state().status() == org.l2jmobius.gameserver.phantoms.decision.PhantomGoalPublication.Status.PENDING).isPresent()) { return null; }
			final var target = groupActivity == null ? new PhantomDomainRef("raid.content", encounter.contentId()) : new PhantomDomainRef("dungeon.content", groupActivity.contentId());
			final var proposed = goal(id, leader.profileId(), root.goal(), target, sources, now, now + ATTEMPT_MILLIS);
			if (participants.put(id, new Participant(member, epoch, root, proposed)) != null) { return null; }
		}
		return new Offer(leader, parties, participants, encounter, groupActivity, now + OFFER_MILLIS);
	}

	private boolean viable(MemberSnapshot member, EncounterKnowledge encounter)
	{
		final int level = _party.currentLevel(member.ref()).orElse(0);
		final int curse = encounter.profile().maximumMemberLevelWhenCurseEnabled();
		return !member.dead() && member.hpPercent() >= 70 && member.mpPercent() >= 30 && member.attackerObjectIds().isEmpty()
			&& level >= encounter.suggestedMinimumMemberLevel() && (_curseDisabled.getAsBoolean() || curse == 0 || level <= curse);
	}

	private static PhantomDomainRef profile(long id) { return new PhantomDomainRef("profile", Long.toString(id)); }

	private static PhantomGoal goal(long profile, long leader, PhantomGoal previous, PhantomDomainRef content, List<PhantomDomainRef> candidates, long offer, long deadline)
	{
		final boolean prepares = profile == leader;
		return new PhantomGoal(previous.goalId(), prepares ? PhantomRaidAssemblyService.PREPARE_GOAL_TYPE : PhantomRaidAssemblyService.PARTICIPATE_GOAL_TYPE,
			PhantomGoalStatus.ACTIVE, profile(profile), content, 1, 0, null, prepares ? candidates : List.of(),
			null, PURPOSE, 500, 0, 0, deadline, Map.of(OFFER, offer), "raid.expedition.committed", Math.addExact(previous.revision(), 1));
	}
}
