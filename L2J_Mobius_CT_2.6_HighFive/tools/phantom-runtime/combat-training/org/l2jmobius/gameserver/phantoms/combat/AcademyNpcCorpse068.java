package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.CorpseNecromancy;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Measure a real corpse, the native cast and the party's response to the resulting minion. */
final class AcademyNpcCorpse068
{
	private AcademyNpcCorpse068() { }

	static int roll(long fixtureSeed) { return new SplittableRandom(fixtureSeed).nextInt(100); }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var cast = recipe.setup().npcCast();
		if (!recipe.setup().encounter().equals("ordinary") || scene.monsters().size() != 2
			|| cast.source() != 0 || cast.recipient() != 0 || cast.id() != rank.getId() || cast.rank() != rank.getLevel()
			|| cast.absorbProbe() || cast.reflectWeapon() != null || cast.reinforcementDefense() || cast.raidRecovery()
			|| !scene.contains(source) || CorpseNecromancy.minionId(source.getTemplate()) <= 0)
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_SUMMON_CONTEXT"); }
		final var observer = scene.left().getFirst();
		final var corpse = scene.monsters().get(1);
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		source.disableCoreAI(true);
		corpse.disableCoreAI(true);
		final var first = AcademyRaidReinforcement068.hitThatDamages(observer, source, start + TimeUnit.SECONDS.toNanos(4), cancelled);
		final var killed = AcademyRaidReinforcement068.hitThatDamages(observer, corpse, start + TimeUnit.SECONDS.toNanos(7), cancelled);
		if (first == null || killed == null || !corpse.isDead() || corpse.isDecayed() || !scene.contains(corpse))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_SUMMON_PREPARATION"); }
		final var relation = AcademyTactics.opponentComponentKey(observer, source, corpse, rank);
		if (relation.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_SUMMON_ADMISSION"); }
		final var opening = new AcademyCampaign.Opening(relation, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final int roll = roll(recipe.fixtureSeed());
		final var metrics = AcademyNpcScenario068.identity(source, observer, corpse);
		metrics.put("nativeCorpseSummonRoll", (double) roll);
		metrics.put("nativeCorpseSummonEngagementDamage", first.hp());
		metrics.put("nativeCorpseSummonKillDamage", killed.hp());
		final Monster minion;
		if (CorpseNecromancy.takesCorpse(roll))
		{
			try (var claim = CorpseNecromancy.reserve(source, corpse, roll, template -> new Monster(template)
			{
				@Override protected void calculateRewards(Creature killer) { }
			}))
			{
				if (claim == null) { throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_SUMMON_RESERVATION"); }
				source.setTarget(corpse);
				PlayerNativeWork.run(source, List.of(observer, corpse), "ACADEMY_NPC_CORPSE_SUMMON", () -> source.doCast(rank));
				final long limit = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
				while (claim.minion() == null && System.nanoTime() < limit) { AcademyNpcScenario068.pause(cancelled); }
				minion = claim.minion();
				if (!corpse.isDecayed() || minion == null) { throw new AcademyActors.Unsupported("EXACT_NPC_CORPSE_SUMMON_UNOBSERVED"); }
			}
			scene.registerCorpseMinion(source, minion);
			metrics.put("nativeCorpseSummonNpc", (double) minion.getId());
			metrics.put("nativeCorpseSummonEnemy", minion.getMostHated() == observer ? 1d : 0d);
		}
		else { minion = null; }
		metrics.put("nativeCorpseSummonConsumed", corpse.isDecayed() ? 1d : 0d);
		final var atom = new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), source.getObjectId(),
			corpse.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(), 0, "GENERAL", "ConsumeBody", "OBSERVE",
			"CORPSE_CONSUMED", 0, corpse.isDecayed() ? 1 : 0);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		source.disableCoreAI(false);
		AcademyRaidReinforcement068.respond(scene.left(), scene.monsters(), actions,
			minion == null ? Set.of() : Set.of(minion.getObjectId()), start, deadline, knowledge, cancelled);
		return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, List.of(atom), Map.of());
	}
}
