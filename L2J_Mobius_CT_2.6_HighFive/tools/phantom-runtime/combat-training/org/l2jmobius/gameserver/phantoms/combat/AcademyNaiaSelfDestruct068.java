package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.NaiaSelfDestruct;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Native received casts after a real hit, with each chain reaction attributed to its own source. */
final class AcademyNaiaSelfDestruct068
{
	private AcademyNaiaSelfDestruct068() { }

	static boolean supported(Skill rank)
	{
		return NaiaSelfDestruct.rank(rank) && rank.getTargetType() == TargetType.AURA && rank.getAffectRange() == 300
			&& rank.getEffects(EffectScope.GENERAL).size() == 1
			&& rank.getEffects(EffectScope.GENERAL).getFirst().getName().equals("StaticDamage");
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source, Skill rank,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var cast = recipe.setup().npcCast();
		final var observer = scene.left().getFirst();
		final var monsters = scene.monsters();
		final String context = AcademyTactics.opponentComponentKey(observer, source, observer, rank);
		if (!supported(rank) || context.isEmpty() || cast.source() != 0 || cast.recipient() != 0
			|| !recipe.setup().encounter().equals("ordinary") || !scene.contains(source) || !scene.contains(observer)
			|| monsters.stream().anyMatch(mob -> mob.getId() != NaiaSelfDestruct.MONSTER || mob.getKnownSkill(rank.getId()) != rank
				|| !scene.contains(mob)) || cast.reflectWeapon() != null || cast.absorbProbe()
			|| cast.fieldSupport() || cast.raidRecovery() || cast.reinforcementDefense())
		{ throw new AcademyActors.Unsupported("EXACT_NAIA_SELF_DESTRUCT_ROSTER"); }

		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), monsters, recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(source, observer, observer);
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(monsters);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long hitDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(6));
		AcademyImpact.Settlement hit = null;
		while (System.nanoTime() < hitDeadline && !source.isAlikeDead())
		{
			hit = AcademyNpcScenario068.basicAttack(observer, source, false, hitDeadline, cancelled);
			if (hit != null && hit.hp() > 0 && source.getCurrentHp() * 100 < source.getMaxHp() * 30) { break; }
			AcademyNpcScenario068.pause(cancelled);
		}
		if (hit == null || hit.hp() <= 0 || source.isAlikeDead() || source.getCurrentHp() * 100 >= source.getMaxHp() * 30)
		{ throw new AcademyActors.Unsupported("EXACT_NAIA_SELF_DESTRUCT_HIT"); }

		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		final var roles = new HashMap<Integer, AcademyCampaign.Recipient>();
		for (var member : scene.left().subList(1, scene.left().size()))
		{ roles.put(member.getObjectId(), AcademyCampaign.Recipient.SECONDARY_ENEMY); }
		final var queue = new ArrayDeque<Npc>();
		queue.add(source);
		int detonations = 0;
		while (!queue.isEmpty())
		{
			final Npc actor = queue.remove();
			try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), actor, observer, rank, roster, AcademyActions::arenaPath))
			{
				final boolean[] issued = { false };
				PlayerNativeWork.run(actor, scene.left(), "ACADEMY_NAIA_SELF_DESTRUCT", () ->
					issued[0] = actor == source ? NaiaSelfDestruct.attacked(actor) : NaiaSelfDestruct.activateLinked(actor));
				if (!issued[0])
				{
					if (actor == source) { throw new AcademyActors.Unsupported("EXACT_NAIA_SELF_DESTRUCT_TRIGGER"); }
					continue;
				}
				while (!trace.primaryCastFinished() && System.nanoTime() < deadline) { AcademyNpcScenario068.pause(cancelled); }
				if (!trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_NAIA_SELF_DESTRUCT_CAST"); }
				final var writes = trace.atoms();
				atoms.addAll(writes);
				final double loss = writes.stream().filter(atom -> atom.handler().equals("StaticDamage")
					&& (atom.operation().equals("HP") || atom.operation().equals("CP")) && atom.before() > atom.after())
					.mapToDouble(atom -> atom.before() - atom.after()).sum();
				metrics.merge(actor == source ? "nativeNaiaPrimaryDamage" : "nativeNaiaLinkedDamage", loss, Double::sum);
				PlayerNativeWork.run(actor, scene.left(), "ACADEMY_NAIA_SELF_DESTRUCT_FINISH",
					() -> NaiaSelfDestruct.finish(actor, rank, monsters, queue::add));
				if (actor == source ? !actor.isDead() : actor.isSpawned())
				{ throw new AcademyActors.Unsupported("EXACT_NAIA_SELF_DESTRUCT_FINISH"); }
				detonations++;
			}
		}
		metrics.put("nativeNaiaTriggerHp", hit.hp());
		metrics.put("nativeNaiaDetonations", (double) detonations);
		metrics.put("nativeNaiaSurvivingMobs", (double) monsters.stream().filter(mob -> mob.isSpawned() && !mob.isDead()).count());
		if (detonations > 1)
		{
			atoms.add(new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(),
				source.getObjectId(), observer.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(),
				-1, "INTRINSIC", "NaiaSelfDestruct", "OBSERVE", "CHAIN_DETONATIONS", 0, detonations - 1));
			final double linkedDamage = metrics.getOrDefault("nativeNaiaLinkedDamage", 0d);
			if (linkedDamage > 0)
			{
				atoms.add(new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(),
					source.getObjectId(), observer.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(),
					-1, "INTRINSIC", "NaiaSelfDestruct", "OBSERVE", "CHAIN_DAMAGE", linkedDamage, 0));
			}
		}
		roles.keySet().retainAll(atoms.stream().map(AcademyEffectTrace.Atom::targetId).toList());
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(member -> !member.isDead()).count(),
			metrics.get("nativeNaiaSurvivingMobs").intValue(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, roles);
	}
}
