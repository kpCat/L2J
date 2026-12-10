package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PailakaCastleSupport;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.QuestGuard;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** An isolated support exercise inside an admitted Pailaka Castle instance. */
public final class AcademyPailakaSupport068
{
	static final String ENCOUNTER = "pailaka:castle";
	static final int REPRESENTATIVE = 84;
	static final List<Integer> OPPONENTS = List.of(25656, 25657, 25658);
	static final int SECONDS = 16;

	private AcademyPailakaSupport068() { }

	public static int template(String encounter) { return ENCOUNTER.equals(encounter) ? REPRESENTATIVE : 0; }

	static boolean rank(int id, int rank)
	{
		return id == PailakaCastleSupport.RAPID_SHOT ? rank == 2 : id >= 5970 && id <= 5973 && rank == 1;
	}

	static int source(int id)
	{
		return id == PailakaCastleSupport.RAPID_SHOT ? PailakaCastleSupport.RANGER : PailakaCastleSupport.FIRST_GUARD + id - 5970;
	}

	static boolean roster(List<AcademyScenarioSpec.Actor> allies, List<AcademyScenarioSpec.Npc> foes)
	{
		return allies.size() >= 2 && allies.stream().allMatch(actor -> actor.level() >= 80)
			&& !foes.isEmpty() && foes.stream().allMatch(npc -> OPPONENTS.contains(npc.id()));
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, BooleanSupplier cancelled) throws Exception
	{
		final var owner = scene.left().getFirst();
		final var world = InstanceManager.getInstance().getPlayerWorld(owner);
		if (rank == null || !rank(rank.getId(), rank.getLevel()) || !scene.contains(owner) || world == null
			|| world.getInstanceId() != scene.instanceId() || world.getTemplateId() != REPRESENTATIVE)
		{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_CASTLE_SUPPORT_CONTEXT"); }
		final var template = NpcData.getInstance().getTemplate(source(rank.getId()));
		if (template == null || !template.isType("QuestGuard") || template.getSkills().get(rank.getId()) != rank)
		{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_CASTLE_SUPPORT_BOOK"); }
		final var guard = new QuestGuard(template);
		try
		{
			final var point = owner.getLocation();
			final int x = point.getX() + 36;
			final var spawn = new Spawn(template);
			spawn.setXYZ(x, point.getY(), point.getZ());
			spawn.setInstanceId(scene.instanceId());
			spawn.stopRespawn();
			guard.disableCoreAI(true);
			guard.setSpawn(spawn);
			guard.setInstanceId(scene.instanceId());
			guard.spawnMe(x, point.getY(), point.getZ());
			guard.fullRestore();
			final boolean self = rank.getId() == PailakaCastleSupport.RAPID_SHOT;
			final Creature target = self ? guard : owner;
			final String context = AcademyTactics.pailakaSupportComponentKey(owner, guard, target, rank);
			if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_CASTLE_SUPPORT_RANGE"); }
			final var roster = new HashSet<Creature>(scene.left());
			roster.addAll(scene.monsters());
			roster.add(guard);
			final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
				rank.getId(), -1, false, false);
			final long start = System.nanoTime();
			final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
			try (var trace = AcademyEffectTrace.openOpponent(owner.getNativeWorkOwner(), guard, target, rank, roster, AcademyActions::arenaPath))
			{
				if (self)
				{
					PlayerNativeWork.run(guard, List.of(owner, guard), "ACADEMY_PAILAKA_BOW", () ->
					{
						guard.setTarget(guard);
						guard.doCast(rank);
					});
				}
				else if (!PailakaCastleSupport.castHelp(guard, owner))
				{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_CASTLE_HELP_DISPATCH"); }
				while (!trace.primaryCastFinished() && System.nanoTime() < deadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				final var status = target.getEffectList().getBuffInfoBySkillId(rank.getId());
				if (!trace.primaryCastFinished() || !AcademyScenario066.statusActive(status, guard, rank.getId(), rank.getLevel()))
				{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_CASTLE_SUPPORT_STATUS"); }
				final var metrics = AcademyNpcScenario068.identity(guard, owner, target);
				metrics.put("nativePailakaGuard", (double) guard.getId());
				metrics.put("nativePailakaTemplate", (double) world.getTemplateId());
				return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), scene.monsters().size(),
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, trace.atoms(), Map.of());
			}
		}
		finally
		{
			guard.abortCast();
			guard.setSpawn(null);
			if (guard.isSpawned()) { guard.setInstanceId(0); guard.deleteMe(); }
			IdManager.getInstance().releaseId(guard.getObjectId());
			if (World.getInstance().findObject(guard.getObjectId()) != null) { throw new IllegalStateException("PRIVATE_PAILAKA_GUARD_REMAINS"); }
		}
	}
}
