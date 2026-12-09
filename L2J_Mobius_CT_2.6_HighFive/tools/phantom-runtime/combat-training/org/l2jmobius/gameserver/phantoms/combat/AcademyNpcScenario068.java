package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.util.LocationUtil;

/** A stock opponent issues one measured command within the already admitted private scene. */
final class AcademyNpcScenario068
{
	static final int OPENING_DISTANCE = 22;

	private AcademyNpcScenario068() { }

	static boolean supported(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isGMSkill() || skill.isToggle() || skill.isPvPOnly()
			|| skill.isTransformation() || skill.isSuicideAttack() || !AcademyMechanics.safeForPrivateDispatch(skill)) { return false; }
		return switch (skill.getTargetType())
		{
			case SELF -> true;
			case ONE, AREA -> skill.getCastRange() >= OPENING_DISTANCE;
			case AURA, FRONT_AURA, BEHIND_AURA -> offensive(skill) && skill.getAffectRange() >= OPENING_DISTANCE;
			default -> false;
		};
	}

	static boolean aura(Skill skill)
	{
		return switch (skill.getTargetType())
		{
			case AURA, FRONT_AURA, BEHIND_AURA -> true;
			default -> false;
		};
	}

	static boolean supportsBareSlot(Skill skill)
	{
		return AcademyMechanics.bareAbnormalSlot(skill) && !skill.isPvPOnly() && AcademyScenario066.admittedSlotTarget(skill);
	}

	static boolean supportsHitProc(Skill skill, int level)
	{
		if (skill == null || !skill.isPassive() || skill.isGMSkill() || !skill.hasEffects(EffectScope.PASSIVE)) { return false; }
		final var effects = skill.getEffects(EffectScope.PASSIVE);
		if (effects.size() != 1) { return false; }
		final var effect = effects.getFirst();
		final var trigger = effect.getNpcHitTrigger();
		if (trigger == null || trigger.rate() <= 0 || level < trigger.firstLevel() || level > trigger.lastLevel()) { return false; }
		final var reference = effect.getReferencedSkills().getFirst();
		final var child = org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getExactSkill(reference.getSkillId(), reference.getSkillLevel());
		return child != null && child.getTargetType() == TargetType.ONE && !child.isGMSkill() && !child.isPvPOnly()
			&& AcademyMechanics.safeForPrivateDispatch(child);
	}

	private static boolean offensive(Skill skill)
	{
		return skill.isDamage() || skill.isDebuff() || skill.hasNegativeEffect();
	}

	static boolean self(Skill skill)
	{
		return skill.getTargetType() == TargetType.SELF || !offensive(skill);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, BooleanSupplier cancelled)
		throws InterruptedException
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC cast cancelled"); }
		final var cast = recipe.setup().npcCast();
		final var source = scene.monsters().get(cast.source());
		final var spec = recipe.setup().npcs().get(cast.source());
		if (supportsHitProc(rank, source.getLevel()))
		{
			if (cast.recipient() < 0 || rank.getId() != cast.id() || rank.getLevel() != cast.rank() || source.getId() != spec.id()
				|| source.getLevel() != spec.level() || source.getTemplate().getSkills().get(cast.id()) != rank || source.getKnownSkill(cast.id()) != rank)
			{ throw new AcademyActors.Unsupported("EXACT_NPC_PROC_SOURCE"); }
			return measureHitProc(scene, recipe, source, scene.left().get(cast.recipient()), rank, cancelled);
		}
		final boolean bareSlot = supportsBareSlot(rank);
		if (rank == null || rank.getId() != cast.id() || rank.getLevel() != cast.rank() || !supported(rank) && !bareSlot
			|| source.getId() != spec.id() || source.getLevel() != spec.level() || source.getTemplate().getSkills().get(cast.id()) != rank
			|| source.getKnownSkill(cast.id()) != rank || self(rank) != (cast.recipient() < 0))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CAST_RANK_OR_TARGET"); }

		final Player observer = scene.left().get(cast.recipient() < 0 ? 0 : cast.recipient());
		final Creature target = cast.recipient() < 0 ? source : observer;
		final boolean aura = aura(rank);
		final int reach = aura ? rank.getAffectRange() : Math.max(0, rank.getCastRange()) + source.getTemplate().getCollisionRadius() + target.getTemplate().getCollisionRadius();
		if (!scene.contains(source) || !scene.contains(observer) || observer.isAlikeDead() || source.isAlikeDead()
			|| source.isCastingNow() || source.isCastingSimultaneouslyNow() || !source.checkDoCastConditions(rank)
			|| !source.isInsideRadius3D(target, reach)
			|| !rank.checkCondition(source, aura ? source : target, false, false) || !GeoEngine.getInstance().canSeeTarget(source, target))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CAST_CONDITION"); }

		if (rank.getTargetType() == TargetType.FRONT_AURA || rank.getTargetType() == TargetType.BEHIND_AURA)
		{
			final int heading = LocationUtil.calculateHeadingFrom(source, target);
			source.setHeading(rank.getTargetType() == TargetType.BEHIND_AURA ? (heading + 32768) & 0xffff : heading);
		}
		source.setTarget(target);
		final var recipients = rank.getTargetList(source, false, target);
		if (recipients.isEmpty() || (aura ? !recipients.contains(target) : recipients.getFirst() != target || rank.getFirstOfTargetList(source) != target)
			|| recipients.stream().anyMatch(entity -> !(entity instanceof Creature creature) || !scene.contains(creature)))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CAST_RECIPIENTS"); }
		final String key = AcademyTactics.opponentComponentKey(observer, source, target, rank);
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_CAST_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(scene.monsters());
		recipients.forEach(entity -> roster.add(entity.asCreature()));
		final var roles = new TreeMap<Integer, AcademyCampaign.Recipient>();
		for (var entity : recipients)
		{
			if (entity != source && entity != observer && entity != target)
			{ roles.put(entity.getObjectId(), entity.isPlayable() ? AcademyCampaign.Recipient.SECONDARY_ENEMY : AcademyCampaign.Recipient.SECONDARY_ALLY); }
		}
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, target, rank, Set.copyOf(roster), AcademyActions::arenaPath))
		{
			final var participants = new ArrayList<WorldObject>(recipients);
			if (!participants.contains(observer)) { participants.add(observer); }
			PlayerNativeWork.run(source, participants, "ACADEMY_NPC_CAST", () -> source.doCast(rank));
			while ((!trace.primaryCastFinished() || trace.impact().settlement() == null) && System.nanoTime() < deadline
				&& (source.isCastingNow() || source.isCastingSimultaneouslyNow()))
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC cast cancelled"); }
				Thread.sleep(20);
			}
			final var impact = trace.impact().settlement();
			if (impact == null || !trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_NPC_CAST_WITHOUT_SETTLEMENT"); }
			final var atoms = trace.atoms();
			if (atoms.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_CAST_WITHOUT_NATIVE_WRITE"); }
			if (bareSlot && atoms.stream().noneMatch(AcademyScenario066::slotObservation))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_SLOT_OUTCOME_NOT_OBSERVED"); }
			if (aura && atoms.stream().noneMatch(atom -> atom.targetId() == observer.getObjectId()))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_AURA_WITHOUT_RECIPIENT"); }
			final var metrics = new TreeMap<String, Double>();
			metrics.put("primitiveSourceId", (double) source.getObjectId());
			metrics.put("primitiveOwnerId", (double) observer.getObjectId());
			metrics.put("primitiveTargetId", (double) target.getObjectId());
			metrics.put("primitiveInstanceId", (double) source.getInstanceId());
			final long epoch = observer.getNativeWorkOwner().epoch();
			if (epoch < (1L << 53)) { metrics.put("primitiveOwnerEpoch", (double) epoch); }
			metrics.put("nativeNpcHpDamage", impact.hp());
			metrics.put("nativeNpcCpDamage", impact.cp());
			roles.keySet().retainAll(atoms.stream().map(AcademyEffectTrace.Atom::targetId).collect(java.util.stream.Collectors.toSet()));
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
				(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, roles);
		}
	}

	private static AcademyCampaign.Result measureHitProc(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source,
		Player observer, Skill rank, BooleanSupplier cancelled) throws InterruptedException
	{
		final String key = AcademyTactics.opponentComponentKey(observer, source, observer, rank);
		if (key.isEmpty() || !scene.contains(source) || !scene.contains(observer) || source.isAlikeDead())
		{ throw new AcademyActors.Unsupported("EXACT_NPC_PROC_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final Set<Creature> roster = new HashSet<>(scene.left());
		roster.addAll(scene.monsters());
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), source, observer, rank, roster, AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(source, List.of(observer), "ACADEMY_NPC_PROC_SETUP", () ->
			{
				trace.rebindOpponentPassive(source, rank);
				source.setTarget(observer);
			});
			while (System.nanoTime() < deadline && !observer.isAlikeDead() && !source.isAlikeDead()
				&& trace.atoms().stream().noneMatch(atom -> atom.operation().equals("PROC_ROLL")))
			{
				if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC proc cancelled"); }
				if (!source.isAttackDisabled())
				{ PlayerNativeWork.run(source, List.of(observer), "ACADEMY_NPC_PROC_HIT", () -> source.doAttack(observer)); }
				Thread.sleep(20);
			}
			final var atoms = trace.atoms();
			if (atoms.stream().noneMatch(atom -> atom.operation().equals("PROC_ROLL")))
			{ throw new AcademyActors.Unsupported("EXACT_NPC_PROC_WITHOUT_ROLL"); }
			final var metrics = new TreeMap<String, Double>();
			metrics.put("primitiveSourceId", (double) source.getObjectId());
			metrics.put("primitiveOwnerId", (double) observer.getObjectId());
			metrics.put("primitiveTargetId", (double) observer.getObjectId());
			metrics.put("primitiveInstanceId", (double) source.getInstanceId());
			final long epoch = observer.getNativeWorkOwner().epoch();
			if (epoch < (1L << 53)) { metrics.put("primitiveOwnerEpoch", (double) epoch); }
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
				(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, java.util.Map.of());
		}
	}
}
