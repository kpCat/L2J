package org.l2jmobius.gameserver.phantoms.combat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PailakaDragonPhase;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The private post-introduction phase of the solo Pailaka with the exact stock skill. */
public final class AcademyPailakaDragon068
{
	static final String ENCOUNTER = "pailaka-dragon-anger";
	static final int CONTROL_HP = 310;
	static final int ANGER_HP = 290;
	static final int SECONDS = 12;

	private AcademyPailakaDragon068() { }

	public static int template(String encounter) { return ENCOUNTER.equals(encounter) ? PailakaDragonPhase.TEMPLATE : 0; }

	public static boolean admits(AcademyScenarioSpec setup, Skill rank)
	{
		return setup != null && template(setup.encounter()) > 0 && setup.npcCast() == null
			&& rank != null && rank == PailakaDragonPhase.rank() && roster(setup.left(), setup.npcs());
	}

	static boolean roster(List<AcademyScenarioSpec.Actor> left, List<AcademyScenarioSpec.Npc> npcs)
	{
		if (left.size() != 1 || left.getFirst().level() < 73 || left.getFirst().level() > 77 || npcs.size() != 1) { return false; }
		final var npc = npcs.getFirst();
		return npc.id() == PailakaDragonPhase.LATANA && npc.level() == 75
			&& (npc.hpPermille() == CONTROL_HP || npc.hpPermille() == ANGER_HP);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var source = scene.monsters().getFirst();
		if (!AcademyEffectTrace.privateOwner(actor) || !admits(recipe.setup(), rank) || !PailakaDragonPhase.supplies(actor, source, rank))
		{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_ANGER_INSTANCE"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String context = AcademyTactics.opponentComponentKey(actor, source, source, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_ANGER_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(source, actor, source);
		source.disableCoreAI(true);
		final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, source, start + TimeUnit.SECONDS.toNanos(4), cancelled);
		if (hit == null || hit.hp() <= 0 || source.isAlikeDead()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_ANGER_CONTACT"); }
		final boolean expected = recipe.setup().npcs().getFirst().hpPermille() == ANGER_HP;
		final double attackBefore = source.getPAtk(actor), defenceBefore = source.getPDef(actor);
		final var admitted = new boolean[1];
		final var roster = new HashSet<Creature>(List.of(actor, source));
		final List<AcademyEffectTrace.Atom> atoms;
		try (var trace = expected ? AcademyEffectTrace.openOpponent(actor.getNativeWorkOwner(), source, source, rank, roster, AcademyActions::arenaPath) : null)
		{
			PlayerNativeWork.run(source, List.of(actor), "ACADEMY_PAILAKA_ANGER", () -> admitted[0] = PailakaDragonPhase.onAttack(source, actor));
			if (admitted[0] != expected) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_ANGER_THRESHOLD"); }
			if (trace != null)
			{
				while ((!trace.primaryCastFinished() || !source.isAffectedBySkill(rank.getId())) && System.nanoTime() < deadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_PAILAKA_ANGER_CAST_FINISH"); }
				if (!source.isAffectedBySkill(rank.getId()) || PailakaDragonPhase.ready(source))
				{ throw new AcademyActors.Unsupported("EXACT_PAILAKA_ANGER_BUFF_STATE"); }
				atoms = trace.atoms();
			}
			else
			{
				atoms = List.of(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), source.getObjectId(),
					source.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "PailakaDragonPhase",
					"ADMISSION", "HP_THRESHOLD", 0, 0));
			}
		}
		metrics.put("nativePailakaAngerTriggerHp", source.getCurrentHp() * 1000 / source.getMaxHp());
		metrics.put("nativePailakaAngerContact", hit.hp());
		metrics.put("nativePailakaAngerAttackDelta", source.getPAtk(actor) - attackBefore);
		metrics.put("nativePailakaAngerDefenceLoss", defenceBefore - source.getPDef(actor));
		PhantomTacticalDecision.supportDangerMillis(actor, List.of(source.getObjectId()), deadline, knowledge)
			.ifPresent(ms -> metrics.put("nativePailakaAngerSupportMs", (double) ms));
		return new AcademyCampaign.Result("MEASURED", List.of(), 1, 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}
}
