package org.l2jmobius.gameserver.phantoms.combat;

import java.lang.ref.WeakReference;

import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.skill.Skill;

/** One optional next decision on an existing actor lease. Only a write from the exact observed cast can unlock it. */
public final class AcademyFollowup
{
	private final WeakReference<AcademyKnowledge> generation;
	private final WeakReference<Party> party;
	private final boolean grouped, support, pvp, supportPvp, privateTraining;
	private final int sourceId, recipientId, targetId, instance, sourceClass, recipientClass, first, firstRank, next, nextRank;
	private final long sourceEpoch, recipientEpoch, spawn, until;
	private final int openingTargetId;
	private final long openingSpawn;
	private final java.util.List<RosterMember> roster;
	private final boolean coordinated, openingSupport, openingPvp;
	private final PlayerNativeEvidence.CastIdentity cast;
	private volatile boolean nativeSettled;

	private AcademyFollowup(AcademyKnowledge knowledge, Player source, Player recipient, Creature target, Skill opening, boolean support,
		PlayerNativeEvidence.CastIdentity cast, int next, int nextRank, boolean privateTraining)
	{ this(knowledge, source, recipient, target, target, opening, support, support, false, cast, next, nextRank, privateTraining); }

	private record RosterMember(int objectId, long epoch) { }

	private static java.util.List<RosterMember> roster(Party party)
	{
		return party.getMembers().stream().map(player -> new RosterMember(player.getObjectId(),
			player.getNativeWorkOwner() == null ? -1 : player.getNativeWorkOwner().epoch())).toList();
	}

	private AcademyFollowup(AcademyKnowledge knowledge, Player source, Player recipient, Creature openingTarget, Creature target,
		Skill opening, boolean openingSupport, boolean support, boolean coordinated, PlayerNativeEvidence.CastIdentity cast, int next, int nextRank, boolean privateTraining)
	{
		this.privateTraining = privateTraining;
		this.cast = cast; this.next = next; this.nextRank = nextRank;
		this.support = support; pvp = !support && target instanceof Player;
		this.openingSupport = openingSupport;
		openingPvp = !openingSupport && openingTarget instanceof Player;
		supportPvp = support && AcademyTactics.supportPvp(recipient, target.asPlayer());
		generation = new WeakReference<>(knowledge);
		party = new WeakReference<>(source.getParty()); grouped = source.isInParty();
		sourceId = source.getObjectId(); recipientId = recipient.getObjectId(); targetId = target.getObjectId(); instance = target.getInstanceId();
		sourceClass = source.getClassIndex(); recipientClass = recipient.getClassIndex();
		sourceEpoch = source.getNativeWorkOwner().epoch(); recipientEpoch = recipient.getNativeWorkOwner().epoch();
		first = opening == null ? 0 : opening.getId(); firstRank = opening == null ? 0 : opening.getLevel();
		spawn = lifetime(target);
		openingTargetId = openingTarget.getObjectId();
		openingSpawn = lifetime(openingTarget);
		this.coordinated = coordinated;
		roster = coordinated ? roster(source.getParty()) : java.util.List.of();
		until = System.nanoTime() + 8_000_000_000L;
	}

	private static long lifetime(Creature target)
	{
		if (target instanceof Monster monster) { return monster.getNativeEvidenceTarget().spawnGeneration(); }
		if (target instanceof Player player && player.getNativeWorkOwner() != null
			&& player.getNativeWorkOwner().isCurrent() && !player.getNativeWorkOwner().sealed()) { return player.getNativeWorkOwner().epoch(); }
		return -1;
	}

	static boolean eligibleOpening(PhantomTacticalDecision.Choice choice, Creature target)
	{
		return (target instanceof Monster || target instanceof Player p && p.getNativeWorkOwner() != null && choice.skill() != null)
			&& choice.academyComparison() != null
			&& choice.academyComparison().product() != AcademyKnowledge.Product.CHOICE && choice.decision().projectedActions().size() == 2
			&& choice.academyComparison().preference() != 0 && choice.academyComparison().winner() == choice.decision().first().id()
			&& available(choice.academyPublication(), choice.owner().player(), choice.privateTraining());
	}

	private static boolean available(AcademyKnowledge model, Player actor, boolean privateTraining)
	{
		return model != null && (privateTraining ? model.products() && actor.getInstanceId() > 0
			&& org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.privateOwner(actor) : AcademyTactics.loaded(model));
	}

	static AcademyFollowup arm(PhantomTacticalDecision.Choice choice, Player source, Creature target, PlayerNativeEvidence.CastIdentity cast)
	{
		if (!eligibleOpening(choice, target) || !choice.current(source, target)) { return null; }
		return arm(choice.academyPublication(), choice.academyComparison(), source, target, choice.skill(), cast, choice.privateTraining());
	}

	public static AcademyFollowup armTraining(PhantomTacticalDecision.Choice selected, Player actor, Creature target)
	{ return selected.privateTraining() ? arm(selected, actor, target, null) : null; }

	static AcademyFollowup armHeal(Player caster, Player patient, Skill opening)
	{
		final var model = AcademyTactics.live();
		if (model == null || !model.products() || caster.getNativeWorkOwner() == null || patient.getNativeWorkOwner() == null) { return null; }
		final var relation = PhantomSupportEffectAuthority.academyHealComparison(caster, patient, opening, model);
		if (relation == null || relation.product() == AcademyKnowledge.Product.CHOICE || relation.preference() == 0
			|| opening.getId() != relation.winner() || !relation.current(caster, patient)) { return null; }
		return arm(model, relation, caster, patient, opening, null, false);
	}

	public static AcademyFollowup armTrainingHeal(AcademyKnowledge model, AcademyTactics.Comparison relation, Player caster, Player patient, Skill opening)
	{
		if (!available(model, caster, true) || relation == null || relation.product() == AcademyKnowledge.Product.CHOICE
			|| relation.preference() == 0 || opening.getId() != relation.winner() || !relation.current(caster, patient)) { return null; }
		return arm(model, relation, caster, patient, opening, null, true);
	}

	private static AcademyFollowup arm(AcademyKnowledge model, AcademyTactics.Comparison comparison, Player source, Creature target,
		Skill opening, PlayerNativeEvidence.CastIdentity cast, boolean privateTraining)
	{
		Player recipient = source;
		if (comparison.product() == AcademyKnowledge.Product.GROUP)
		{
			if (source.getParty() == null) { return null; }
			final String roster = comparison.key().substring(0, comparison.key().lastIndexOf('@'));
			if (roster.contains(":H") || roster.contains(":D"))
			{
				final var role = AcademyTactics.groupStep(source, target);
				if (role == null || !roster.endsWith(role.marker()) || lifetime(target) <= 0 || lifetime(role.target()) <= 0) { return null; }
				final var owner = role.performer().getNativeWorkOwner();
				if (owner.evidence() == null || !owner.nativeObservationHealthy()) { return null; }
				final var step = new AcademyFollowup(model, source, role.performer(), target, role.target(), opening,
					comparison.support(), role.healing(), true, cast, role.skillId(), role.rank(), privateTraining);
				owner.evidence().offerAcademyFollowup(step);
				return step;
			}
			recipient = source.getParty().getMembers().stream().filter(member -> member != source).findFirst().orElse(null);
		}
		if (recipient == null || recipient.getNativeWorkOwner() == null || recipient.getNativeWorkOwner().evidence() == null
			|| !recipient.getNativeWorkOwner().isCurrent() || recipient.getNativeWorkOwner().sealed()) { return null; }
		final int next = comparison.winner() == comparison.first() ? comparison.second() : comparison.first();
		final String[] relation = AcademyKnowledge.bare(comparison.key()).split("\\|");
		final int rank = Integer.parseInt(relation[next == comparison.first() ? 1 : 2].split(":")[1]);
		final var step = new AcademyFollowup(model, source, recipient, target, opening, comparison.support(), cast, next, rank, privateTraining);
		recipient.getNativeWorkOwner().evidence().offerAcademyFollowup(step);
		return step;
	}

	void settled() { nativeSettled = true; }

	public void trainingSettled(Player actor, Creature target, Skill skill)
	{
		if (privateTraining && available(generation.get(), actor, true) && actor.getObjectId() == sourceId
			&& actor.getNativeWorkOwner().epoch() == sourceEpoch && target.getObjectId() == openingTargetId && target.getInstanceId() == instance
			&& lifetime(target) == openingSpawn
			&& (skill == null ? first == 0 : skill.getId() == first && skill.getLevel() == firstRank)) { settled(); }
	}

	public static AcademyFollowup healProposal(Player actor, Player patient, Skill skill, AcademyKnowledge knowledge)
	{
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.evidence() == null || knowledge == null || !knowledge.products()) { return null; }
		final var step = owner.evidence().academyFollowup();
		return step != null && step.support && step.next == skill.getId() && step.current(actor, patient, knowledge) ? step : null;
	}

	public static boolean continuesAgainst(Player actor, Creature opponent, AcademyKnowledge knowledge)
	{
		final var owner = actor.getNativeWorkOwner();
		if (owner == null || owner.evidence() == null || knowledge == null || !knowledge.products()) { return false; }
		final var step = owner.evidence().academyFollowup();
		return step != null && !step.support && step.targetId == opponent.getObjectId() && step.current(actor, opponent, knowledge);
	}

	int next() { return next; }

	boolean current(Player recipient, Creature target, AcademyKnowledge model)
	{
		final var owner = recipient.getNativeWorkOwner();
		if (model == null || model != generation.get() || !available(model, recipient, privateTraining) || System.nanoTime() - until >= 0
			|| owner == null || !owner.nativeObservationHealthy() || owner.epoch() != recipientEpoch || !owner.isCurrent() || owner.sealed()
			|| owner.evidence() == null || owner.evidence().academyFollowup() != this || recipient.getObjectId() != recipientId || recipient.getClassIndex() != recipientClass
			|| target.getObjectId() != targetId || target.getInstanceId() != instance || recipient.getInstanceId() != instance || recipient.isAlikeDead() || target.isAlikeDead()
			|| (support || pvp ? !(target instanceof Player player) || player.getNativeWorkOwner() == null || !player.getNativeWorkOwner().isCurrent()
				|| player.getNativeWorkOwner().epoch() != spawn || (support ? recipient.getParty() != player.getParty() : !target.isAutoAttackable(recipient))
				: !(target instanceof Monster npc) || npc.getNativeEvidenceTarget().spawnGeneration() != spawn || !target.isAutoAttackable(recipient))
			|| !(World.getInstance().findObject(sourceId) instanceof Player source) || source.getNativeWorkOwner() == null
			|| source.getNativeWorkOwner().epoch() != sourceEpoch || !source.getNativeWorkOwner().isCurrent() || source.getNativeWorkOwner().sealed()
			|| source.getNativeWorkOwner().evidence() == null || source.getClassIndex() != sourceClass || source.getInstanceId() != instance || source.isAlikeDead()
			|| !coordinated && !support && source.getTarget() != target
			|| source.getParty() != recipient.getParty() || source.getParty() != party.get() || source.isInParty() != grouped
			|| support && supportPvp != AcademyTactics.supportPvp(recipient, target.asPlayer()))
		{ return false; }
		if (coordinated)
		{
			if (source.getParty() == null || !roster.equals(roster(source.getParty()))
				|| !(World.getInstance().findObject(openingTargetId) instanceof Creature openingTarget) || openingTarget.isAlikeDead()
				|| openingTarget.getInstanceId() != instance || lifetime(openingTarget) != openingSpawn) { return false; }
			if (openingSupport)
			{
				if (!(openingTarget instanceof Player patient) || patient.getParty() != source.getParty() || patient.getTarget() != target
					|| recipient.getTarget() != target || !recipient.isInsideRadius2D(patient, 600)
					|| !org.l2jmobius.gameserver.geoengine.GeoEngine.getInstance().canSeeTarget(recipient, patient)) { return false; }
			}
			else if (source.getTarget() != openingTarget || !openingTarget.isAutoAttackable(source)
				|| support && target.getCurrentHp() >= .65 * target.getMaxRecoverableHp()
				|| !support && recipient.getTarget() != target) { return false; }
		}
		final var receipt = source.getNativeWorkOwner().evidence().lastDamage();
		final boolean control = cast != null && cast.bound() && (cast.tactical() == PlayerNativeEvidence.TacticalEffect.APPLIED
			|| cast.tactical() == PlayerNativeEvidence.TacticalEffect.INTERRUPTED);
		if (!control && (cast == null || openingPvp ? !nativeSettled : !cast.bound() || receipt == null || receipt.hp() <= 0 || receipt.epoch() != sourceEpoch || receipt.actorObjectId() != sourceId
			|| receipt.target().objectId() != openingTargetId || receipt.target().instanceId() != instance || receipt.target().spawnGeneration() != openingSpawn
			|| receipt.skill() == null || receipt.skill().cast() != cast || receipt.skill().skillId() != first || receipt.skill().skillLevel() != firstRank)) { return false; }
		final Skill skill = next == 0 ? null : AcademyTactics.trainingSkill(recipient, next);
		return (next == 0 || skill != null && skill.getLevel() == nextRank) && AcademyTactics.legalFollowup(recipient, target, skill, support);
	}

	public void consumed(Player recipient)
	{
		final var owner = recipient.getNativeWorkOwner();
		if (owner != null && owner.evidence() != null) { owner.evidence().retireAcademyFollowup(this); }
	}
}
