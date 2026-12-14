package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.LizardmenMushroom;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A native strike triggers the enclosing field object's group-control sequence. */
final class AcademyMushroom068
{
	private AcademyMushroom068() { }

	static boolean designated(AcademyCampaign.Recipe recipe, Skill rank, Monster source)
	{
		return stockSource(recipe, rank, source.getTemplate()) && source.getKnownSkill(rank.getId()) == rank;
	}

	static boolean stockSource(AcademyCampaign.Recipe recipe, Skill rank, NpcTemplate template)
	{
		final var cast = recipe.setup().npcCast();
		return template.getId() == LizardmenMushroom.NPC && cast.source() == 0 && cast.recipient() == 0
			&& recipe.setup().encounter().equals("ordinary") && !cast.raidRecovery() && !cast.reinforcementDefense()
			&& !cast.absorbProbe() && cast.reflectWeapon() == null && rank != null && rank.getId() == LizardmenMushroom.PRESENTATION_ID
			&& cast.id() == rank.getId() && cast.rank() == LizardmenMushroom.RANK && rank.getLevel() == cast.rank()
			&& template.getSkills().get(rank.getId()) == rank;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster mushroom, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var observer = scene.left().getFirst();
		final var targets = scene.monsters().subList(1, scene.monsters().size());
		final String context = AcademyTactics.opponentComponentKey(observer, mushroom, mushroom, rank);
		if (context.isEmpty() || !scene.contains(mushroom) || targets.size() < 2 || targets.stream().anyMatch(target ->
			target.getId() != LizardmenMushroom.SCOUT && target.getId() != LizardmenMushroom.MAGICIAN))
		{ throw new AcademyActors.Unsupported("EXACT_FIELD_MUSHROOM_ROSTER"); }
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(mushroom, observer, mushroom);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long triggerDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(4));
		AcademyImpact.Settlement hit = null;
		while (System.nanoTime() < triggerDeadline && !mushroom.isAlikeDead() && !observer.isAlikeDead())
		{
			if (!observer.isAttackDisabled())
			{
				hit = AcademyNpcScenario068.basicAttack(observer, mushroom, false, triggerDeadline, cancelled);
				if (hit != null && hit.hp() > 0) { break; }
			}
			AcademyNpcScenario068.pause(cancelled);
		}
		if (hit == null || hit.hp() <= 0)
		{ throw AcademyActors.Unsupported.beforeEvent("EXACT_FIELD_MUSHROOM_TRIGGER"); }
		if (!LizardmenMushroom.arm(mushroom))
		{ throw new AcademyActors.Unsupported("EXACT_FIELD_MUSHROOM_TRIGGER"); }
		final var startDistances = targets.stream().map(mushroom::calculateDistance3D).toList();
		for (var target : targets)
		{
			if (mushroom.calculateDistance3D(target) > LizardmenMushroom.LURE_RADIUS) { continue; }
			PlayerNativeWork.run(target, List.of(mushroom, observer), "ACADEMY_MUSHROOM_APPROACH",
				() -> LizardmenMushroom.attract(mushroom, target));
		}
		final long release = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LizardmenMushroom.DELAY_MILLIS);
		if (release >= deadline) { throw new AcademyActors.Unsupported("EXACT_FIELD_MUSHROOM_BUDGET"); }
		while (System.nanoTime() < release) { AcademyNpcScenario068.pause(cancelled); }
		int moved = 0;
		for (int i = 0; i < targets.size(); i++)
		{
			if (startDistances.get(i) - mushroom.calculateDistance3D(targets.get(i)) > 5) { moved++; }
		}
		final var recipients = World.getInstance().getVisibleObjectsInRange(mushroom, Monster.class, LizardmenMushroom.SHOCK_RADIUS)
			.stream().filter(targets::contains).filter(monster -> !monster.isAlikeDead()).toList();
		PlayerNativeWork.run(mushroom, List.of(observer), "ACADEMY_MUSHROOM_ANNOUNCE", () -> LizardmenMushroom.announce(mushroom));
		int stunned = 0, struck = 0;
		for (var target : recipients)
		{
			final double hp = target.getCurrentHp();
			final var old = target.getEffectList().getBuffInfoBySkillId(LizardmenMushroom.SHOCK_ID);
			PlayerNativeWork.run(mushroom, List.of(observer, target), "ACADEMY_MUSHROOM_SHOCK",
				() -> LizardmenMushroom.shock(mushroom, target, observer));
			final var active = target.getEffectList().getBuffInfoBySkillId(LizardmenMushroom.SHOCK_ID);
			if (target.getCurrentHp() < hp) { struck++; }
			if (old != active && AcademyScenario066.statusActive(active, mushroom, LizardmenMushroom.SHOCK_ID, LizardmenMushroom.RANK))
			{ stunned++; }
		}
		PlayerNativeWork.run(mushroom, List.of(observer), "ACADEMY_MUSHROOM_FINISH", () -> mushroom.doDie(observer));
		metrics.put("nativeMushroomTriggerHp", hit.hp());
		metrics.put("nativeMushroomMoved", (double) moved);
		metrics.put("nativeMushroomReached", (double) recipients.size());
		metrics.put("nativeMushroomStruck", (double) struck);
		metrics.put("nativeMushroomStunned", (double) stunned);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		AcademyRaidReinforcement068.respond(scene.left(), targets, actions, Set.of(), start, deadline, knowledge, cancelled);
		final var component = new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(),
			mushroom.getObjectId(), mushroom.getObjectId(), mushroom.getInstanceId(), rank.getId(), rank.getLevel(), -1,
			"INTRINSIC", "MushroomLure", "OBSERVE", "STUNNED_MOBS", 0, stunned);
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) targets.stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, List.of(component), Map.of());
	}
}
