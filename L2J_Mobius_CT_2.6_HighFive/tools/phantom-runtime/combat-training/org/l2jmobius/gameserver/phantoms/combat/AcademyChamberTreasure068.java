package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.ChamberTreasurePhase;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.npc.OnNpcEventReceived;
import org.l2jmobius.gameserver.model.events.holders.actor.npc.OnNpcSkillFinished;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Private post-raid sample of the stock treasure-box broadcast and native peer cast. */
public final class AcademyChamberTreasure068
{
	static final int TRIGGER_HP = 95;
	static final int SECONDS = 12;
	private static final String PREFIX = "chamber-treasure-";

	public record Stage(int template, int level, boolean explosion)
	{
		String encounter() { return PREFIX + template + (explosion ? "-blast" : "-lucky"); }
		int box() { return ChamberTreasurePhase.box(template); }
		Skill rank() { return ChamberTreasurePhase.rank(explosion ? ChamberTreasurePhase.EXPLOSION : ChamberTreasurePhase.FIREWORK); }
	}

	static final List<Stage> STAGES = List.of(new Stage(127, 84, false), new Stage(127, 84, true),
		new Stage(131, 82, false), new Stage(131, 82, true), new Stage(132, 84, false), new Stage(132, 84, true));

	private AcademyChamberTreasure068() { }

	public static Stage stage(String encounter)
	{
		if (encounter == null || !encounter.startsWith(PREFIX)) { return null; }
		return STAGES.stream().filter(stage -> stage.encounter().equals(encounter)).findFirst().orElse(null);
	}

	static boolean roster(Stage stage, List<AcademyScenarioSpec.Actor> allies, List<AcademyScenarioSpec.Npc> npcs)
	{
		return allies.size() >= AcademyScenarioSpec.MIN_RAID_PARTY && allies.stream().allMatch(actor -> actor.level() >= 80)
			&& npcs.size() == 2 && npcs.stream().allMatch(npc -> npc.id() == stage.box() && npc.level() == stage.level())
			&& npcs.getFirst().hpPermille() == TRIGGER_HP && npcs.getLast().hpPermille() == 1000;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Stage stage, Skill rank,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var trigger = scene.monsters().getFirst();
		final var receiver = scene.monsters().getLast();
		final Creature target = stage.explosion() ? actor : receiver;
		if (!AcademyEffectTrace.privateOwner(actor) || stage.rank() != rank
			|| !ChamberTreasurePhase.supplies(actor, trigger, rank) || !ChamberTreasurePhase.supplies(actor, receiver, rank))
		{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_INSTANCE"); }
		final String context = AcademyTactics.opponentComponentKey(actor, receiver, target, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_CONTEXT"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		trigger.disableCoreAI(true);
		receiver.disableCoreAI(true);
		final var strike = AcademyRaidReinforcement068.hitThatDamages(actor, trigger, start + TimeUnit.SECONDS.toNanos(4), cancelled);
		if (strike == null || strike.hp() <= 0 || trigger.isAlikeDead() || trigger.getCurrentHp() >= trigger.getMaxHp() / 10)
		{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_STRIKE"); }
		final var metrics = AcademyNpcScenario068.identity(receiver, actor, target);
		if (stage.explosion())
		{
			final var burst = AcademyTactics.npcBurst(actor, receiver, rank);
			if (burst == null) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_BURST_MODEL"); }
			metrics.put("nativeChamberTreasureBurst", burst.stock());
		}
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(scene.monsters());
		final var delivered = new AtomicBoolean();
		final var event = receiver.addListener(new ConsumerEventListener(receiver, EventType.ON_NPC_EVENT_RECEIVED,
			(OnNpcEventReceived received) ->
			{
				if (received.getSender() != trigger || received.getReceiver() != receiver) { return; }
				PlayerNativeWork.run(receiver, scene.left(), "ACADEMY_CHAMBER_RECEIVER",
					() -> ChamberTreasurePhase.receive(trigger, receiver, stage.template(), received.getEventName()));
				delivered.set(true);
			}, actor.getNativeWorkOwner()));
		final var resolution = receiver.addListener(new ConsumerEventListener(receiver, EventType.ON_NPC_SKILL_FINISHED,
			(OnNpcSkillFinished finished) -> ChamberTreasurePhase.finish(receiver, stage.template(), finished.getTarget(), finished.getSkill()),
			actor.getNativeWorkOwner()));
		final var sourceEnd = trigger.addListener(new ConsumerEventListener(trigger, EventType.ON_NPC_SKILL_FINISHED,
			(OnNpcSkillFinished finished) -> ChamberTreasurePhase.finish(trigger, stage.template(), finished.getTarget(), finished.getSkill()),
			actor.getNativeWorkOwner()));
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		try (var trace = AcademyEffectTrace.openOpponent(actor.getNativeWorkOwner(), receiver, target, rank, roster, AcademyActions::arenaPath))
		{
			final var bound = new ChamberTreasurePhase.Outcome[1];
			// The fixture supplies one legal branch draw to cover both outcomes. The stock trigger, dispatch and cast run normally.
			PlayerNativeWork.run(trigger, scene.left(), "ACADEMY_CHAMBER_TRIGGER",
				() -> bound[0] = ChamberTreasurePhase.onAttack(trigger, stage.template(), () -> stage.explosion() ? 25 : 24, () -> { }));
			final var expected = stage.explosion() ? ChamberTreasurePhase.Outcome.EXPLODE : ChamberTreasurePhase.Outcome.LUCKY;
			if (bound[0] != expected) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_BRANCH"); }
			while ((!delivered.get() || !trace.primaryCastFinished() || !receiver.isDead() || !stage.explosion() && !trigger.isDead())
				&& System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			if (!delivered.get()) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_EVENT"); }
			if (!trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_CAST"); }
			if (!receiver.isDead() || !stage.explosion() && !trigger.isDead())
			{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_CLOSURE"); }
			atoms.addAll(trace.atoms());
			final var alliedIds = scene.left().stream().map(Creature::getObjectId).collect(java.util.stream.Collectors.toSet());
			metrics.put("nativeChamberTreasureAffected", (double) atoms.stream().filter(atom -> alliedIds.contains(atom.targetId())
				&& (atom.operation().equals("HP") || atom.operation().equals("CP")) && atom.phase().equals("INSTANT")
				&& atom.after() < atom.before()).map(AcademyEffectTrace.Atom::targetId).distinct().count());
			atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), receiver.getObjectId(),
				receiver.getObjectId(), receiver.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "ChamberTreasurePhase",
				"INSTANT", "CHEST_CLOSED", 0, 1));
			metrics.put("nativeChamberTreasureDamage", trace.impact().settlement() == null ? 0d
				: trace.impact().settlement().hp() + trace.impact().settlement().cp());
		}
		finally
		{
			trigger.removeListener(sourceEnd);
			receiver.removeListener(resolution);
			receiver.removeListener(event);
		}
		metrics.put("nativeChamberTreasureContact", strike.hp());
		metrics.put("nativeChamberTreasureTriggerAlive", trigger.isDead() ? 0d : 1d);
		metrics.put("nativeChamberTreasureSpacing", trigger.calculateDistance3D(receiver));
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
			trigger.isDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
	}
}
