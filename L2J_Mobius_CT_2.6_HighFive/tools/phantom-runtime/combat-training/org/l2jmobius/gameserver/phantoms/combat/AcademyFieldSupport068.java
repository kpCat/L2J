package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.LegendOrcFocus;
import org.l2jmobius.gameserver.model.actor.LizardmenFieldSupport;
import org.l2jmobius.gameserver.model.actor.LizardmenKillSupport;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.effects.EffectType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Observes the actual cast by the field object script's temporary support NPC. */
final class AcademyFieldSupport068
{
	private AcademyFieldSupport068() { }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster trigger, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws Exception
	{
		if (rank != null && rank == LegendOrcFocus.skill()) { return measureLegendFocus(scene, recipe, rank, cancelled); }
		final var route = LizardmenFieldSupport.route(trigger.getId(), rank);
		final var reward = recipe.setup().npcCast().killReward();
		final var observer = scene.left().getFirst();
		final var opponents = scene.monsters().subList(1, scene.monsters().size());
		final var template = NpcData.getInstance().getTemplate(LizardmenFieldSupport.CASTER);
		if (rank == null || template == null || !template.isType("Folk") || opponents.isEmpty() || trigger != scene.monsters().getFirst()
			|| !scene.contains(trigger) || !AcademyMechanics.safeForPrivateDispatch(rank))
		{ throw new AcademyActors.Unsupported("EXACT_FIELD_SUPPORT_SOURCE"); }
		if (reward == null ? route == null : !LizardmenKillSupport.eligible(trigger.getId()) || !LizardmenKillSupport.supplies(rank))
		{ throw new AcademyActors.Unsupported("EXACT_FIELD_SUPPORT_ROUTE"); }
		final var attempts = reward == null ? List.of(rank) : reward.attempts().stream()
			.map(org.l2jmobius.gameserver.model.skill.holders.SkillHolder::getSkill).toList();
		if (!attempts.isEmpty() && (!attempts.contains(rank) || attempts.stream().anyMatch(skill -> !AcademyMechanics.safeForPrivateDispatch(skill))))
		{ throw new AcademyActors.Unsupported("EXACT_FIELD_REWARD_SEQUENCE"); }
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var snapshot = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		if (rank.hasEffectType(EffectType.HEAL) && !attempts.isEmpty())
		{
			final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
			final var wound = strike(observer, opponents.getFirst(), true, until, cancelled);
			if (wound == null || observer.isAlikeDead() || observer.getCurrentHp() >= observer.getMaxRecoverableHp())
			{ throw new AcademyActors.Unsupported("EXACT_FIELD_SUPPORT_WITHOUT_WOUND"); }
		}
		final var point = trigger.getLocation();
		final var weapon = observer.getActiveWeaponItem();
		final int strikeSeconds = weapon != null && weapon.isRange() ? 12 : reward != null ? 8 : 4;
		final long strikeDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(strikeSeconds));
		final double contactHp;
		if (reward != null)
		{
			final var evidence = observer.getNativeWorkOwner().evidence().currentSnapshot();
			contactHp = AcademyNpcScenario068.defeat(observer, trigger, evidence.killSequence(), evidence.damageSequence(),
				strikeDeadline, cancelled);
		}
		else
		{
			final var contact = strike(observer, trigger, false, strikeDeadline, cancelled);
			if (contact == null || observer.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_FIELD_SUPPORT_TRIGGER"); }
			contactHp = contact.hp();
			if (!trigger.isAlikeDead())
			{ PlayerNativeWork.run(trigger, List.of(observer), "ACADEMY_FIELD_SUPPORT_TRIGGER", () -> trigger.doDie(observer)); }
		}
		final var caster = new Folk(template);
		try
		{
			final var spawn = new Spawn(template);
			spawn.stopRespawn();
			spawn.setXYZ(point);
			spawn.setInstanceId(scene.instanceId());
			caster.setSpawn(spawn);
			caster.setInstanceId(scene.instanceId());
			caster.setCurrentHpMp(caster.getMaxHp(), caster.getMaxMp());
			caster.spawnMe(point.getX(), point.getY(), point.getZ());
			final long castDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LizardmenFieldSupport.CASTER_MILLIS));
			final String context = AcademyTactics.fieldSupportComponentKey(observer, caster, rank);
			if (context.isEmpty() || !caster.checkDoCastConditions(rank) || !rank.checkCondition(caster, observer, false, false)
				|| !rank.getTargetList(caster, false, observer).equals(List.of(observer)))
			{ throw new AcademyActors.Unsupported("EXACT_FIELD_SUPPORT_CAST"); }
			final var opening = new AcademyCampaign.Opening(context, snapshot, rank.getId(), -1, false, false);
			final var roster = new HashSet<Creature>(scene.left());
			roster.add(caster);
			roster.addAll(opponents);
			final double attack = observer.getPAtk(null);
			final double regen = Formulas.calcHpRegen(observer);
			final var old = observer.getEffectList().getBuffInfoBySkillId(rank.getId());
			final List<AcademyEffectTrace.Atom> atoms;
			try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), caster, observer, rank, Set.copyOf(roster),
				AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(caster, List.of(observer), "ACADEMY_FIELD_SUPPORT_CAST", () ->
				{
					caster.setTarget(observer);
					for (var attempt : attempts) { caster.doCast(attempt); }
				});
				while (!attempts.isEmpty() && !trace.primaryCastFinished() && System.nanoTime() < castDeadline && !observer.isAlikeDead()
					&& (reward == null || caster.isCastingNow() || caster.isCastingSimultaneouslyNow()))
				{ AcademyNpcScenario068.pause(cancelled); }
				atoms = trace.primaryCastFinished() ? trace.atoms() : List.of();
				if (reward == null && atoms.isEmpty())
				{ throw new AcademyActors.Unsupported("EXACT_FIELD_SUPPORT_NATIVE_RESULT"); }
			}
			final var metrics = AcademyNpcScenario068.identity(caster, observer, observer);
			final var current = observer.getEffectList().getBuffInfoBySkillId(rank.getId());
			metrics.put("nativeFieldTriggerHp", contactHp);
			metrics.put("nativeFieldPowerBefore", attack);
			metrics.put("nativeFieldPowerAfter", observer.getPAtk(null));
			metrics.put("nativeFieldRegenBefore", regen);
			metrics.put("nativeFieldRegenAfter", Formulas.calcHpRegen(observer));
			if (reward != null)
			{
				metrics.put("nativeFieldKillReward", trigger.isDead() ? 1d : 0d);
				metrics.put("nativeFieldRewardAttempts", (double) attempts.size());
				metrics.put("nativeFieldRewardObserved", atoms.isEmpty() ? 0d : 1d);
			}
			metrics.put("nativeFieldStatus", old != current && AcademyScenario066.statusActive(current, caster, rank.getId(), rank.getLevel()) ? 1d : 0d);
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(scene.left(), opponents, actions, Set.of(), start, castDeadline, knowledge, cancelled);
			return new AcademyCampaign.Result(atoms.isEmpty() ? "NO_PROGRESS" : "MEASURED", actions,
				(int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
				(int) opponents.stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			caster.abortCast();
			caster.setTarget(null);
			caster.setSpawn(null);
			if (caster.isSpawned()) { caster.setInstanceId(0); caster.deleteMe(); }
			IdManager.getInstance().releaseId(caster.getObjectId());
			if (World.getInstance().findObject(caster.getObjectId()) != null) { throw new IllegalStateException("PRIVATE_FIELD_SUPPORT_REMAINS"); }
		}
	}

	private static AcademyCampaign.Result measureLegendFocus(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		BooleanSupplier cancelled) throws Exception
	{
		AcademyNpcScenario068.pause(cancelled);
		final var observer = scene.left().getFirst();
		final var template = NpcData.getInstance().getTemplate(LegendOrcFocus.SOURCE);
		if (template == null || !template.isType("Folk") || !scene.contains(observer)
			|| !AcademyMechanics.safeForPrivateDispatch(rank))
		{ throw new AcademyActors.Unsupported("EXACT_LEGEND_ORC_SOURCE"); }
		final var caster = new Folk(template);
		try
		{
			final var point = observer.getLocation();
			final var spawn = new Spawn(template);
			spawn.stopRespawn();
			spawn.setXYZ(point);
			spawn.setInstanceId(scene.instanceId());
			caster.setSpawn(spawn);
			caster.setInstanceId(scene.instanceId());
			caster.spawnMe(point.getX(), point.getY(), point.getZ());
			final var party = scene.left();
			final Player outside = party.size() == 1 ? null : party.getLast();
			final Player insideArea = party.size() < 3 ? null : party.get(1);
			if (outside != null)
			{
				PlayerNativeWork.run(outside, "ACADEMY_LEGEND_ORC_OUTSIDE", () ->
					outside.setXYZ(point.getX() + rank.getAffectRange() + 40, point.getY(), point.getZ()));
			}
			if (insideArea != null)
			{
				PlayerNativeWork.run(insideArea, "ACADEMY_LEGEND_ORC_AREA", () -> insideArea.setXYZ(
					point.getX() + (template.getAggroRange() + rank.getAffectRange()) / 2, point.getY(), point.getZ()));
			}
			final String context = AcademyTactics.fieldSupportComponentKey(observer, caster, rank);
			if (context.isEmpty() || !LegendOrcFocus.admits(caster, observer) || LegendOrcFocus.admits(caster, outside))
			{ throw new AcademyActors.Unsupported("EXACT_LEGEND_ORC_PROXIMITY"); }
			final var roster = new HashSet<Creature>(party);
			roster.add(caster);
			roster.addAll(scene.monsters());
			final var recipients = new java.util.HashMap<Integer, AcademyCampaign.Recipient>();
			final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(party, scene.monsters(), recipe.setup()),
				rank.getId(), -1, false, false);
			final long start = System.nanoTime();
			try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), caster, observer, rank, roster, AcademyActions::arenaPath))
			{
				if (insideArea != null)
				{
					LegendOrcFocus.onSee(caster, insideArea);
					if (!LegendOrcFocus.admits(caster, insideArea) || insideArea.getEffectList().getBuffInfoBySkillId(rank.getId()) != null)
					{ throw new AcademyActors.Unsupported("EXACT_LEGEND_ORC_SIGHT_TRIGGER"); }
				}
				LegendOrcFocus.onSee(caster, observer);
				for (var candidate : party)
				{
					if (candidate != observer && AcademyScenario066.statusActive(candidate.getEffectList().getBuffInfoBySkillId(rank.getId()),
						caster, rank.getId(), rank.getLevel()))
					{ recipients.put(candidate.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ALLY); }
				}
				if (!AcademyScenario066.statusActive(observer.getEffectList().getBuffInfoBySkillId(rank.getId()), caster, rank.getId(), rank.getLevel())
					|| insideArea != null && !recipients.containsKey(insideArea.getObjectId())
					|| outside != null && outside.getEffectList().getBuffInfoBySkillId(rank.getId()) != null)
				{ throw new AcademyActors.Unsupported("EXACT_LEGEND_ORC_STATUS"); }
				final var metrics = AcademyNpcScenario068.identity(caster, observer, observer);
				metrics.put("nativeLegendOrcOutside", outside == null ? 0d : 1d);
				metrics.put("nativeLegendOrcRecipients", 1d + recipients.size());
				final var atoms = trace.atoms();
				if (atoms.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_LEGEND_ORC_NATIVE_OBSERVATION"); }
				return new AcademyCampaign.Result("MEASURED", List.of(), party.size(), scene.monsters().size(),
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, recipients);
			}
		}
		finally
		{
			caster.setSpawn(null);
			if (caster.isSpawned()) { caster.setInstanceId(0); caster.deleteMe(); }
			IdManager.getInstance().releaseId(caster.getObjectId());
			if (World.getInstance().findObject(caster.getObjectId()) != null) { throw new IllegalStateException("PRIVATE_LEGEND_ORC_REMAINS"); }
		}
	}

	private static AcademyImpact.Settlement strike(Player observer, Monster target, boolean incoming, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final Creature caster = incoming ? target : observer;
		while (System.nanoTime() < deadline && !observer.isAlikeDead() && !target.isAlikeDead())
		{
			if (!caster.isAttackDisabled())
			{
				final var hit = AcademyNpcScenario068.basicAttack(observer, target, incoming, deadline, cancelled);
				if (hit != null && hit.hp() > 0) { return hit; }
			}
			AcademyNpcScenario068.pause(cancelled);
		}
		return null;
	}
}
