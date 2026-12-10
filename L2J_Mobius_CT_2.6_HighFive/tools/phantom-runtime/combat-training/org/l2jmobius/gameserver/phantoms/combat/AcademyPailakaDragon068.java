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
	static final String OPENING = "pailaka-dragon-opening";
	static final int CONTROL_HP = 310;
	static final int ANGER_HP = 290;
	static final int SECONDS = 12;
	static final int OPENING_SECONDS = 18;
	private static final int ULTIMATE_DEFENSE = 110;
	private static final String DELAY = "-1:INTRINSIC:PailakaDragonPhase:INSTANT:OPENING_WINDOW:SOURCE";

	private AcademyPailakaDragon068() { }

	public static int template(String encounter)
	{
		return ENCOUNTER.equals(encounter) || OPENING.equals(encounter) ? PailakaDragonPhase.TEMPLATE : 0;
	}

	public static Skill rank(String encounter) { return OPENING.equals(encounter) ? PailakaDragonPhase.rise() : PailakaDragonPhase.rank(); }

	public static boolean admits(AcademyScenarioSpec setup, Skill rank)
	{
		return setup != null && template(setup.encounter()) > 0 && setup.npcCast() == null
			&& rank != null && rank == rank(setup.encounter()) && roster(setup.encounter(), setup.left(), setup.npcs());
	}

	static boolean roster(String encounter, List<AcademyScenarioSpec.Actor> left, List<AcademyScenarioSpec.Npc> npcs)
	{
		if (left.size() != 1 || left.getFirst().level() < 73 || left.getFirst().level() > 77 || npcs.size() != 1) { return false; }
		final var npc = npcs.getFirst();
		return npc.id() == PailakaDragonPhase.LATANA && npc.level() == 75
			&& (OPENING.equals(encounter) ? npc.hpPermille() == 1000 : npc.hpPermille() == CONTROL_HP || npc.hpPermille() == ANGER_HP);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		if (OPENING.equals(recipe.setup().encounter())) { return opening(scene, recipe, rank, knowledge, cancelled); }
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

	private static AcademyCampaign.Result opening(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill marker,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var source = scene.monsters().getFirst();
		if (!AcademyEffectTrace.privateOwner(actor) || !admits(recipe.setup(), marker))
		{ throw new AcademyActors.Unsupported("EXACT_LATANA_OPENING_INSTANCE"); }
		final var stun = PailakaDragonPhase.stun();
		final var defense = actor.getKnownSkill(ULTIMATE_DEFENSE);
		if (stun == null || defense == null || !AcademyMechanics.safeForPrivateDispatch(defense))
		{ throw new AcademyActors.Unsupported("EXACT_LATANA_OPENING_RANK"); }
		source.disableCoreAI(true);
		source.setScriptValue(1);
		PailakaDragonPhase.protectOpening(source);
		final String context = AcademyTactics.opponentComponentKey(actor, source, source, marker);
		if (context.isEmpty() || !source.isInvul() || source.checkDoCastConditions(stun))
		{ throw new AcademyActors.Unsupported("EXACT_LATANA_OPENING_LOCK"); }
		final String feature = context + "!" + DELAY;
		final long stock = PailakaDragonPhase.FIRST_STUN_DELAY;
		final var estimate = knowledge == null || !knowledge.products() ? null : knowledge.components(context).stream()
			.filter(row -> row.feature().equals(feature) && row.change() >= stock * .9 && row.change() <= stock * 1.1).findFirst().orElse(null);
		final long forecast = estimate == null ? stock : Math.round(estimate.change());
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			marker.getId(), -1, false, estimate != null);
		final var metrics = AcademyNpcScenario068.identity(source, actor, source);
		PlayerNativeWork.run(source, List.of(actor), "ACADEMY_LATANA_RISE", () ->
		{
			if (!PailakaDragonPhase.beginRise(source, actor)) { throw new IllegalStateException("ACADEMY_LATANA_RISE"); }
		});
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long release = start + TimeUnit.MILLISECONDS.toNanos(stock);
		final long prepare = start + TimeUnit.MILLISECONDS.toNanos(Math.max(0, forecast - actor.calculateSkillCastTime(defense) - 1500));
		while (System.nanoTime() < prepare) { AcademyNpcScenario068.pause(cancelled); }
		if (!source.isInvul() || !defense.checkCondition(actor, actor, false, false) || !actor.checkDoCastConditions(defense))
		{ throw new AcademyActors.Unsupported("EXACT_LATANA_OPENING_DEFENSE"); }
		final double baseDefense = actor.getPDef(source);
		final long prepared = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		PlayerNativeWork.run(actor, "ACADEMY_LATANA_PREPARED_DEFENSE", () ->
		{
			actor.setTarget(actor);
			actor.useMagic(defense, false, true);
		});
		while (System.nanoTime() < release) { AcademyNpcScenario068.pause(cancelled); }
		if (actor.getPDef(source) <= baseDefense || !source.isInvul() || !source.isParalyzed()
			|| !AcademyScenario066.statusActive(actor.getEffectList().getBuffInfoBySkillId(defense.getId()), actor, defense.getId(), defense.getLevel()))
		{ throw new AcademyActors.Unsupported("EXACT_LATANA_OPENING_DEFENSE_NOT_READY"); }

		final long window = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		try (var trace = AcademyEffectTrace.openOpponent(actor.getNativeWorkOwner(), source, actor, stun,
			new HashSet<Creature>(List.of(actor, source)), AcademyActions::arenaPath))
		{
			PlayerNativeWork.run(source, List.of(actor), "ACADEMY_LATANA_FIRST_STUN", () ->
			{
				if (!PailakaDragonPhase.firstStun(source, actor)) { throw new IllegalStateException("ACADEMY_LATANA_FIRST_STUN"); }
			});
			while (!trace.primaryCastFinished() && System.nanoTime() < deadline) { AcademyNpcScenario068.pause(cancelled); }
			if (!trace.primaryCastFinished() || source.isInvul() || source.isParalyzed())
			{ throw new AcademyActors.Unsupported("EXACT_LATANA_OPENING_STUN_UNRESOLVED"); }
			final var actual = trace.impact().settlement();
			metrics.put("nativeLatanaFirstStunDamage", actual == null ? 0d : actual.hp() + actual.cp());
			metrics.put("nativeLatanaFirstStunAtoms", (double) trace.atoms().size());
		}
		final var markerAtom = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), source.getObjectId(),
			source.getObjectId(), source.getInstanceId(), marker.getId(), marker.getLevel(), -1, "INTRINSIC", "PailakaDragonPhase",
			"INSTANT", "OPENING_WINDOW", 0, window);
		metrics.put("nativeLatanaOpeningWindow", (double) window);
		metrics.put("nativeLatanaOpeningForecast", (double) forecast);
		metrics.put("nativeLatanaDefenseIssued", (double) prepared);
		metrics.put("nativeLatanaOpeningDefenseGain", Math.max(0, actor.getPDef(source) - baseDefense));
		metrics.put("nativeLatanaOpeningReleased", 1d);
		if (estimate != null) { metrics.put(AcademyAdaptivePlanner.consultedComponent(feature, estimate.change()), 1d); }
		return new AcademyCampaign.Result("MEASURED", List.of(), actor.isAlikeDead() ? 0 : 1, source.isAlikeDead() ? 0 : 1,
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, List.of(markerAtom), Map.of());
	}
}
