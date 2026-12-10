package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.TreykanRitual;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The legal NPC form provider and subsequent native recovery, mobility and combat. */
final class AcademyTreykan068
{
	static final int TURTLELIAN = 22754;
	static final int TORUMBA = 25697;
	static final int CURSED_BODY = 967;
	private static final int CLAW = 968;
	private static final int DASH = 969;
	static final int SECONDS = 18;

	private AcademyTreykan068() { }

	static boolean admits(AcademyScenarioSpec setup, Skill rank)
	{
		if (setup == null || setup.npcCast() != null || setup.npcs().isEmpty() || rank == null || rank != TreykanRitual.transformation())
		{ return false; }
		return setup.encounter().equals("ordinary") && setup.npcs().size() == 1 && setup.npcs().getFirst().id() == TURTLELIAN
			|| setup.encounter().equals("raid:stock") && setup.npcs().getFirst().id() == TORUMBA;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws Exception
	{
		final var actor = scene.left().getFirst();
		final var enemy = scene.monsters().getFirst();
		final var template = NpcData.getInstance().getTemplate(TreykanRitual.BOMONA);
		if (!AcademyEffectTrace.privateOwner(actor) || !admits(recipe.setup(), rank) || template == null || !template.isType("Folk"))
		{ throw new AcademyActors.Unsupported("EXACT_TREYKAN_SOURCE"); }
		final var source = new Folk(template);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		try
		{
			final var point = actor.getLocation();
			final var spawn = new Spawn(template);
			spawn.stopRespawn();
			spawn.setXYZ(point);
			spawn.setInstanceId(scene.instanceId());
			source.setSpawn(spawn);
			source.setInstanceId(scene.instanceId());
			source.setCurrentHpMp(source.getMaxHp(), source.getMaxMp());
			source.spawnMe(point.getX(), point.getY(), point.getZ());
			final var participants = new HashSet<Creature>(scene.left());
			participants.add(source);
			participants.addAll(scene.monsters());
			final var metrics = AcademyNpcScenario068.identity(source, actor, actor);
			final double mpBefore = source.getCurrentMp();
			final List<AcademyEffectTrace.Atom> atoms;
			try (var trace = AcademyEffectTrace.openOpponent(actor.getNativeWorkOwner(), source, actor, rank, participants, AcademyActions::arenaPath))
			{
				final var issued = TreykanRitual.request(source, actor);
				if (issued != TreykanRitual.Result.STARTED) { throw new AcademyActors.Unsupported("EXACT_TREYKAN_RITUAL:" + issued); }
				final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
				while ((!trace.primaryCastFinished() || actor.getTransformSkill(CLAW) == null || !actor.isAffectedBySkill(TreykanRitual.WEAKNESS))
					&& System.nanoTime() < until) { AcademyNpcScenario068.pause(cancelled); }
				atoms = trace.atoms();
			}
			if (actor.getTransformation() == null || actor.getTransformation().getId() != TreykanRitual.FORM
				|| actor.getTransformSkill(CURSED_BODY) == null || actor.getTransformSkill(CLAW) == null || actor.getTransformSkill(DASH) == null
				|| TreykanRitual.request(source, actor) != TreykanRitual.Result.EXHAUSTED)
			{ throw new AcademyActors.Unsupported("EXACT_TREYKAN_STATE"); }
			metrics.put("nativeTreykanForm", (double) actor.getTransformation().getId());
			metrics.put("nativeTreykanSourceMp", mpBefore - source.getCurrentMp());
			metrics.put("nativeTreykanExhausted", 1d);
			metrics.put("nativeTreykanHpRegen", Formulas.calcHpRegen(actor));
			final double speed = actor.getMoveSpeed();
			PlayerNativeWork.run(actor, "ACADEMY_TREYKAN_DASH", () ->
			{
				actor.setTarget(actor);
				actor.useMagic(actor.getTransformSkill(DASH), false, false);
			});
			final long dashUntil = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
			while (!actor.isAffectedBySkill(DASH) && System.nanoTime() < dashUntil) { AcademyNpcScenario068.pause(cancelled); }
			if (!actor.isAffectedBySkill(DASH) || actor.getMoveSpeed() <= speed) { throw new AcademyActors.Unsupported("EXACT_TREYKAN_DASH"); }
			metrics.put("nativeTreykanMoveSpeed", actor.getMoveSpeed() - speed);
			final var actions = new ArrayList<AcademyCampaign.Action>();
			if (scene.left().size() > 1)
			{
				final var healer = scene.left().get(1);
				final var heal = AcademyTactics.trainingSkill(healer, 1011);
				if (heal == null) { throw new AcademyActors.Unsupported("EXACT_TREYKAN_HEALER"); }
				PlayerNativeWork.run(actor, "ACADEMY_TREYKAN_WOUNDED", () -> actor.setCurrentHp(actor.getMaxHp() * .45));
				final var opening = AcademyActions.lessonOpening(healer, actor, heal.getId(), heal.getLevel(), heal.getId(), heal.getLevel(),
					true, heal.getId(), knowledge);
				final var receipt = settle(opening, deadline, cancelled);
				if (receipt == null || receipt.amount() <= 0) { throw new AcademyActors.Unsupported("EXACT_TREYKAN_RECOVERY"); }
				metrics.put("nativeTreykanHealHp", receipt.amount());
				actions.add(AcademyCampaign.Action.from(receipt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)));
			}
			final var strike = AcademyActions.lessonOpening(actor, enemy, CLAW, 1, CLAW, 1, false, CLAW, knowledge);
			final var contact = settle(strike, deadline, cancelled);
			if (contact == null || contact.hp() <= 0) { throw new AcademyActors.Unsupported("EXACT_TREYKAN_CLAW"); }
			metrics.put("nativeTreykanClawHp", contact.hp());
			actions.add(AcademyCampaign.Action.from(contact, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)));
			return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(member -> !member.isDead()).count(),
				(int) scene.monsters().stream().filter(member -> !member.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, new AcademyCampaign.Opening("", initial, rank.getId(), -1, false, false), atoms, Map.of());
		}
		finally
		{
			source.abortCast();
			source.setTarget(null);
			source.setSpawn(null);
			if (source.isSpawned()) { source.setInstanceId(0); source.deleteMe(); }
			IdManager.getInstance().releaseId(source.getObjectId());
			if (World.getInstance().findObject(source.getObjectId()) != null) { throw new IllegalStateException("PRIVATE_TREYKAN_SOURCE_REMAINS"); }
		}
	}

	private static AcademyActions.Receipt settle(AcademyActions.LessonOpening opening, long deadline, BooleanSupplier cancelled)
		throws InterruptedException
	{
		if (opening.pending() == null) { throw new AcademyActors.Unsupported("EXACT_TREYKAN_ACTION:" + opening.refusal()); }
		try (var pending = opening.pending())
		{
			while (System.nanoTime() < deadline)
			{
				final var receipt = pending.poll();
				if (receipt != null) { return receipt.verified() ? receipt : null; }
				AcademyNpcScenario068.pause(cancelled);
			}
		}
		return null;
	}
}
