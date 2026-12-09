package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.DragonValleyMorale;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A normal Spoil and native kill lead to the stock party award. */
final class AcademyMorale068
{
	static final int SPOIL = 254;
	private static final int CRUSHING_STRIKE = 997;

	private AcademyMorale068() { }

	static boolean designated(Skill rank, Monster source)
	{
		return DragonValleyMorale.supplies(rank) && DragonValleyMorale.eligible(source.getId());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster source, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws Exception
	{
		final var actor = scene.left().getFirst();
		final var cast = recipe.setup().npcCast();
		final var row = recipe.setup().npcs().getFirst();
		final var spoil = actor.getKnownSkill(SPOIL);
		if (!scene.right().isEmpty() || !recipe.setup().encounter().equals("ordinary") || cast.source() != 0 || cast.recipient() != 0
			|| cast.id() != rank.getId() || cast.rank() != rank.getLevel() || cast.fieldSupport() || cast.absorbProbe()
			|| cast.reflectWeapon() != null || source.getId() != row.id() || source.getLevel() != row.level()
			|| scene.monsters().size() < 2 || source.isSpoiled())
		{ throw new AcademyActors.Unsupported("EXACT_MORALE_SOURCE"); }
		if (spoil == null || !spoil.isActive() || spoil.isToggle() || spoil.isGMSkill() || spoil.getTargetType() != TargetType.ONE)
		{ throw new AcademyActors.Unsupported("EXACT_MORALE_SPOIL_RANK"); }
		// Ordinary Spoil is a harvest action outside combat projections. Only its stock ownership mark is needed here.
		final var spoilBindings = AcademyMechanics.bindings(spoil);
		if (spoilBindings.stream().noneMatch(binding -> binding.handler().equals("Spoil"))
			|| spoilBindings.stream().anyMatch(binding -> !Set.of("Spoil", "EffectPoint").contains(binding.handler())))
		{ throw new AcademyActors.Unsupported("EXACT_MORALE_SPOIL_BINDINGS"); }

		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long spoilDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(5));
		final var snapshot = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final var evidence = actor.getNativeWorkOwner().evidence().currentSnapshot();
		final boolean[] dispatched = { false };
		PlayerNativeWork.run(actor, List.of(source), "ACADEMY_MORALE_SPOIL", () ->
		{
			actor.setTarget(source);
			dispatched[0] = actor.useMagic(spoil, false, false);
		});
		if (!dispatched[0]) { throw new AcademyActors.Unsupported("EXACT_MORALE_SPOIL_DISPATCH"); }
		while (source.getSpoilerObjectId() != actor.getObjectId() && !source.isAlikeDead()
			&& !actor.isAlikeDead() && System.nanoTime() < spoilDeadline)
		{ AcademyNpcScenario068.pause(cancelled); }
		if (source.getSpoilerObjectId() != actor.getObjectId() || actor.isAlikeDead())
		{ throw new AcademyActors.Unsupported("EXACT_MORALE_WITHOUT_SPOIL"); }
		if (!source.isDead())
		{
			final var finisher = actor.getKnownSkill(CRUSHING_STRIKE);
			if (finisher == null || !finisher.isDamage() || !AcademyMechanics.safeForPrivateDispatch(finisher))
			{ throw new AcademyActors.Unsupported("EXACT_MORALE_FINISHER_RANK"); }
			final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
			PlayerNativeWork.run(actor, List.of(source), "ACADEMY_MORALE_FINISHER", () ->
			{
				actor.setTarget(source);
				actor.useMagic(finisher, false, false);
			});
			while (!source.isDead() && !actor.isAlikeDead() && System.nanoTime() < until)
			{ AcademyNpcScenario068.pause(cancelled); }
		}
		final double damage = AcademyNpcScenario068.defeat(actor, source, evidence.killSequence(), evidence.damageSequence(),
			Math.min(deadline, start + TimeUnit.SECONDS.toNanos(16)), cancelled);

		final String context = AcademyTactics.fieldMoraleComponentKey(actor, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_MORALE_CONTEXT"); }
		final var metrics = AcademyNpcScenario068.identity(actor, actor, actor);
		metrics.put("nativeMoraleTriggerHp", damage);
		metrics.put("nativeMoralePowerBefore", actor.getPAtk(null));
		metrics.put("nativeMoraleCritBefore", (double) actor.getCriticalHit(null, null));
		metrics.put("nativeMoraleSpeedBefore", (double) actor.getPAtkSpd());

		final Set<Creature> roster = new HashSet<>(scene.left());
		roster.addAll(scene.monsters());
		final int[] awarded = { 0 };
		final List<AcademyEffectTrace.Atom> atoms;
		try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, actor, rank, roster, AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(actor, "ACADEMY_MORALE_AWARD", () -> awarded[0] = trace.observeDragonValleyMorale(source));
			atoms = trace.atoms();
		}
		if (awarded[0] != 0 && awarded[0] != rank.getLevel())
		{ throw new AcademyActors.Unsupported("EXACT_MORALE_RANK_CHANGED"); }

		int recipients = 0;
		int lowerLevel = 0;
		for (var member : scene.left())
		{
			final var info = member.getEffectList().getBuffInfoBySkillId(rank.getId());
			if (AcademyScenario066.statusActive(info, member, rank.getId(), rank.getLevel()))
			{
				recipients++;
				if (member.getLevel() < DragonValleyMorale.MIN_LEVEL) { lowerLevel++; }
			}
		}
		metrics.put("nativeMoraleRank", (double) awarded[0]);
		metrics.put("nativeMoraleRecipients", (double) recipients);
		metrics.put("nativeMoraleLowerLevel", (double) lowerLevel);
		metrics.put("nativeMoralePowerAfter", actor.getPAtk(null));
		metrics.put("nativeMoraleCritAfter", (double) actor.getCriticalHit(null, null));
		metrics.put("nativeMoraleSpeedAfter", (double) actor.getPAtkSpd());

		final var enemies = scene.monsters().subList(1, scene.monsters().size());
		final var actions = new ArrayList<AcademyCampaign.Action>();
		AcademyRaidReinforcement068.respond(scene.left(), enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
		final var opening = new AcademyCampaign.Opening(context, snapshot, rank.getId(), -1, false, false);
		return new AcademyCampaign.Result(atoms.isEmpty() ? "NO_PROGRESS" : "MEASURED", actions,
			(int) scene.left().stream().filter(member -> !member.isDead()).count(),
			(int) enemies.stream().filter(enemy -> !enemy.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}
}
