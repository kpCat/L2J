package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.DevastatedCastlePhase;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** One bounded sample of crossing a native NPC's low-HP cast threshold. */
final class AcademyGustavWindow068
{
	static final int LEVEL = 78;
	static final int CONTROL_HP = 100;
	static final int PHASE_HP = 82;
	static final int SECONDS = 16;

	private AcademyGustavWindow068() { }

	static boolean admits(AcademyScenarioSpec setup, Skill rank)
	{
		if (setup == null || !setup.encounter().equals("ordinary") || setup.left().size() < AcademyScenarioSpec.MIN_RAID_PARTY
			|| setup.npcCast() != null || setup.npcs().size() != 1 || rank == null || rank != DevastatedCastlePhase.rank()) { return false; }
		final var npc = setup.npcs().getFirst();
		return npc.id() == DevastatedCastlePhase.GUSTAV && npc.level() == LEVEL
			&& (npc.hpPermille() == CONTROL_HP || npc.hpPermille() == PHASE_HP);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var source = scene.monsters().getFirst();
		if (!AcademyEffectTrace.privateOwner(actor) || source.getId() != DevastatedCastlePhase.GUSTAV || !admits(recipe.setup(), rank))
		{ throw new AcademyActors.Unsupported("EXACT_GUSTAV_WINDOW_SOURCE"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final var metrics = AcademyNpcScenario068.identity(source, actor, source);
		source.disableCoreAI(true);
		final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, source, start + TimeUnit.SECONDS.toNanos(4), cancelled);
		if (hit == null || source.isDead() || hit.hp() <= 0) { throw new AcademyActors.Unsupported("EXACT_GUSTAV_THRESHOLD_STRIKE"); }
		metrics.put("nativeGustavDamage", hit.hp());
		metrics.put("nativeGustavHpPermille", source.getCurrentHp() * 1000 / source.getMaxHp());
		PlayerNativeWork.run(actor, "ACADEMY_GUSTAV_WOUNDED", () -> actor.setCurrentHp(actor.getMaxHp() * .22));
		final int before = PhantomTacticalDecision.supportDangerMillis(actor, List.of(source.getObjectId()), deadline, knowledge).orElse(0);
		metrics.put("nativeGustavStockDangerMs", (double) before);
		final boolean phase = recipe.setup().npcs().getFirst().hpPermille() == PHASE_HP;
		if (DevastatedCastlePhase.permits(source) != phase) { throw new AcademyActors.Unsupported("EXACT_GUSTAV_THRESHOLD"); }
		PlayerNativeWork.run(source, List.of(actor), "ACADEMY_GUSTAV_PHASE", () -> DevastatedCastlePhase.cast(source, rank));
		final long observed;
		final List<AcademyCampaign.Action> actions;
		if (phase)
		{
			final long until = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
			long window = PhantomTacticalDecision.observedQuietNpcCastMillis(source);
			while (window <= 0 && System.nanoTime() < until)
			{
				AcademyNpcScenario068.pause(cancelled);
				window = PhantomTacticalDecision.observedQuietNpcCastMillis(source);
			}
			if (window <= 0 || DevastatedCastlePhase.permits(source)) { throw new AcademyActors.Unsupported("EXACT_GUSTAV_NATIVE_SELF_CAST"); }
			observed = window;
			final int during = PhantomTacticalDecision.supportDangerMillis(actor, List.of(source.getObjectId()), deadline, knowledge).orElse(0);
			metrics.put("nativeGustavWindowDangerMs", (double) during);
			final var support = AcademyActions.recoverFromThreat(scene.left().get(1), actor, knowledge);
			final var restored = heal(support, deadline, cancelled);
			if (restored == null || restored.amount() <= 0 || PhantomTacticalDecision.observedQuietNpcCastMillis(source) <= 0)
			{ throw new AcademyActors.Unsupported("EXACT_GUSTAV_WINDOW_HEAL"); }
			metrics.put("nativeGustavHealHp", restored.amount());
			actions = List.of(AcademyCampaign.Action.from(restored, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)));
		}
		else
		{
			if (source.isCastingNow()) { throw new AcademyActors.Unsupported("EXACT_GUSTAV_UNEXPECTED_CAST"); }
			observed = 0;
			actions = List.of();
		}
		metrics.put("nativeGustavNextPhaseMs", (double) observed);
		final var atom = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), source.getObjectId(),
			source.getObjectId(), source.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "DevastatedCastlePhase",
			"OBSERVE", "NEXT_NATIVE_PHASE_MS", 0, observed);
		return new AcademyCampaign.Result("MEASURED", actions, scene.left().size(), scene.monsters().size(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
			new AcademyCampaign.Opening("", initial, rank.getId(), -1, false, false), List.of(atom), Map.of());
	}

	private static AcademyActions.Receipt heal(AcademyActions.Pending support, long deadline, BooleanSupplier cancelled)
		throws InterruptedException
	{
		if (support == null) { return null; }
		try (support)
		{
			while (System.nanoTime() < deadline)
			{
				final var receipt = support.poll();
				if (receipt != null) { return receipt.verified() ? receipt : null; }
				AcademyNpcScenario068.pause(cancelled);
			}
		}
		return null;
	}
}
