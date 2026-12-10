package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.ChamberTreasurePhase;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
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
	static final int SPACING_SECONDS = 16;
	private static final String PREFIX = "chamber-treasure-";

	public record Stage(int template, int level, boolean explosion, boolean spacing)
	{
		Stage(int template, int level, boolean explosion) { this(template, level, explosion, false); }
		String encounter() { return PREFIX + template + (spacing ? "-spacing" : explosion ? "-blast" : "-lucky"); }
		int box() { return ChamberTreasurePhase.box(template); }
		int boxes() { return spacing ? 3 : 2; }
		Skill rank() { return ChamberTreasurePhase.rank(explosion ? ChamberTreasurePhase.EXPLOSION : ChamberTreasurePhase.FIREWORK); }
	}

	static final List<Stage> STAGES = List.of(new Stage(127, 84, false), new Stage(127, 84, true),
		new Stage(131, 82, false), new Stage(131, 82, true), new Stage(132, 84, false), new Stage(132, 84, true));
	static final List<Stage> SPACING = List.of(new Stage(127, 84, true, true),
		new Stage(131, 82, true, true), new Stage(132, 84, true, true));

	private AcademyChamberTreasure068() { }

	public static Stage stage(String encounter)
	{
		if (encounter == null || !encounter.startsWith(PREFIX)) { return null; }
		return java.util.stream.Stream.concat(STAGES.stream(), SPACING.stream())
			.filter(stage -> stage.encounter().equals(encounter)).findFirst().orElse(null);
	}

	static boolean roster(Stage stage, List<AcademyScenarioSpec.Actor> allies, List<AcademyScenarioSpec.Npc> npcs)
	{
		return allies.size() >= AcademyScenarioSpec.MIN_RAID_PARTY && allies.stream().allMatch(actor -> actor.level() >= 80)
			&& npcs.size() == stage.boxes() && npcs.stream().allMatch(npc -> npc.id() == stage.box() && npc.level() == stage.level())
			&& npcs.getFirst().hpPermille() == TRIGGER_HP && npcs.stream().skip(1).allMatch(npc -> npc.hpPermille() == 1000);
	}

	private record Exposure(Player victim, double stock, double projected, List<AcademyKnowledge.ComponentEstimate> estimates)
	{
		boolean consulted() { return !estimates.isEmpty(); }
	}

	private static Exposure prepareSpacing(Player victim, List<Monster> peers, Skill rank, AcademyKnowledge knowledge) throws AcademyActors.Unsupported
	{
		double stock = 0, projected = 0;
		final var estimates = new ArrayList<AcademyKnowledge.ComponentEstimate>();
		for (var peer : peers)
		{
			if (victim.calculateDistance3D(peer) > rank.getAffectRange())
			{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_SPACING_INITIAL_REACH"); }
			final var burst = AcademyTactics.npcBurst(victim, peer, rank);
			if (burst == null) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_SPACING_BURST_MODEL"); }
			final var forecast = AcademyTactics.calibratedNpcBurst(burst, rank, knowledge);
			stock += burst.stock();
			projected += forecast.amount();
			if (forecast.estimate() != null) { estimates.add(forecast.estimate()); }
		}
		final double hp = Math.min(victim.getMaxRecoverableHp(), stock * 1.04);
		// A lawful post-fight pool near the stock forecast is fixed before either strategy acts.
		PlayerNativeWork.run(victim, "ACADEMY_CHAMBER_SPACING_POOLS", () ->
		{
			victim.setCurrentHp(hp);
			victim.setCurrentCp(0);
		});
		return new Exposure(victim, stock, projected, List.copyOf(estimates));
	}

	private static boolean outsideAll(Creature actor, List<Monster> peers, int radius)
	{
		return peers.stream().allMatch(peer -> actor.calculateDistance3D(peer) > radius);
	}

	private static void takeCover(Exposure exposure, List<Monster> peers, int radius, long deadline,
		Map<String, Double> metrics, BooleanSupplier cancelled) throws InterruptedException
	{
		final var victim = exposure.victim();
		final double pools = victim.getCurrentHp() + victim.getCurrentCp();
		metrics.put("nativeChamberSpacingStock", exposure.stock());
		metrics.put("nativeChamberSpacingForecast", exposure.projected());
		metrics.put("nativeChamberSpacingPools", pools);
		exposure.estimates().forEach(estimate -> metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d));
		if (exposure.projected() < pools)
		{
			metrics.put("nativeChamberSpacingMoved", 0d);
			return;
		}

		final var geo = GeoEngine.getInstance();
		final int stride = radius + 48;
		Location destination = null;
		for (var direction : new int[][] { { -1, 0 }, { 1, 0 }, { 0, -1 }, { 0, 1 }, { -1, -1 }, { -1, 1 }, { 1, -1 }, { 1, 1 } })
		{
			final int x = victim.getX() + direction[0] * stride, y = victim.getY() + direction[1] * stride;
			final var point = new Location(x, y, geo.getHeight(x, y, victim.getZ()));
			if (peers.stream().allMatch(peer -> peer.calculateDistance3D(point) > radius + 24) && AcademyActions.arenaPath(victim, point))
			{
				destination = point;
				break;
			}
		}
		if (destination == null) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_SPACING_PATH"); }
		final var escape = destination;
		PlayerNativeWork.run(victim, peers, "ACADEMY_CHAMBER_SPACING", () ->
		{
			victim.setRunning();
			victim.getAI().setIntention(Intention.MOVE_TO, escape);
		});
		while (!outsideAll(victim, peers, radius + 16) && System.nanoTime() < deadline && !victim.isAlikeDead())
		{ AcademyNpcScenario068.pause(cancelled); }
		if (!outsideAll(victim, peers, radius + 16) || victim.isAlikeDead())
		{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_SPACING_NOT_REACHED"); }
		metrics.put("nativeChamberSpacingMoved", 1d);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Stage stage, Skill rank,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var trigger = scene.monsters().getFirst();
		final var peers = scene.monsters().subList(1, scene.monsters().size());
		final var receiver = peers.getFirst();
		final Creature target = stage.explosion() ? actor : receiver;
		if (!AcademyEffectTrace.privateOwner(actor) || stage.rank() != rank
			|| !ChamberTreasurePhase.supplies(actor, trigger, rank) || peers.stream().anyMatch(peer ->
				!ChamberTreasurePhase.supplies(actor, peer, rank) || trigger.calculateDistance3D(peer) > ChamberTreasurePhase.EVENT_RADIUS))
		{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_INSTANCE"); }
		final String context = AcademyTactics.opponentComponentKey(actor, receiver, target, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_CONTEXT"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		scene.monsters().forEach(box -> box.disableCoreAI(true));
		final var metrics = AcademyNpcScenario068.identity(receiver, actor, target);
		final var exposure = stage.spacing() ? prepareSpacing(scene.left().get(1), peers, rank, knowledge) : null;
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, exposure != null && exposure.consulted());
		if (exposure != null) { takeCover(exposure, peers, rank.getAffectRange(), start + TimeUnit.SECONDS.toNanos(4), metrics, cancelled); }
		final var strike = AcademyRaidReinforcement068.hitThatDamages(actor, trigger,
			Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
		if (strike == null || strike.hp() <= 0 || trigger.isAlikeDead() || trigger.getCurrentHp() >= trigger.getMaxHp() / 10)
		{ throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_STRIKE"); }
		if (stage.explosion())
		{
			final var burst = AcademyTactics.npcBurst(actor, receiver, rank);
			if (burst == null) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_BURST_MODEL"); }
			metrics.put("nativeChamberTreasureBurst", burst.stock());
			metrics.put(AcademyTactics.NPC_BURST_STOCK + burst.domain(), burst.stock());
		}
		final var roster = new HashSet<Creature>(scene.left());
		roster.addAll(scene.monsters());
		final var delivered = ConcurrentHashMap.<Integer>newKeySet();
		final var cleanup = new ArrayList<Runnable>();
		for (var peer : peers)
		{
			final var event = peer.addListener(new ConsumerEventListener(peer, EventType.ON_NPC_EVENT_RECEIVED,
				(OnNpcEventReceived received) ->
				{
					if (received.getSender() != trigger || received.getReceiver() != peer) { return; }
					PlayerNativeWork.run(peer, scene.left(), "ACADEMY_CHAMBER_RECEIVER",
						() -> ChamberTreasurePhase.receive(trigger, peer, stage.template(), received.getEventName()));
					delivered.add(peer.getObjectId());
				}, actor.getNativeWorkOwner()));
			final var resolution = peer.addListener(new ConsumerEventListener(peer, EventType.ON_NPC_SKILL_FINISHED,
				(OnNpcSkillFinished finished) -> ChamberTreasurePhase.finish(peer, stage.template(), finished.getTarget(), finished.getSkill()),
				actor.getNativeWorkOwner()));
			cleanup.add(() ->
			{
				peer.removeListener(resolution);
				peer.removeListener(event);
			});
		}
		final var sourceEnd = trigger.addListener(new ConsumerEventListener(trigger, EventType.ON_NPC_SKILL_FINISHED,
			(OnNpcSkillFinished finished) -> ChamberTreasurePhase.finish(trigger, stage.template(), finished.getTarget(), finished.getSkill()),
			actor.getNativeWorkOwner()));
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		final double exposedHp = exposure == null ? 0 : exposure.victim().getCurrentHp();
		try (var trace = AcademyEffectTrace.openOpponent(actor.getNativeWorkOwner(), receiver, target, rank, roster, AcademyActions::arenaPath))
		{
			final var bound = new ChamberTreasurePhase.Outcome[1];
			// The fixture supplies one legal branch draw to cover both outcomes. The stock trigger, dispatch and cast run normally.
			PlayerNativeWork.run(trigger, scene.left(), "ACADEMY_CHAMBER_TRIGGER",
				() -> bound[0] = ChamberTreasurePhase.onAttack(trigger, stage.template(), () -> stage.explosion() ? 25 : 24, () -> { }));
			final var expected = stage.explosion() ? ChamberTreasurePhase.Outcome.EXPLODE : ChamberTreasurePhase.Outcome.LUCKY;
			if (bound[0] != expected) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_BRANCH"); }
			while ((delivered.size() != peers.size() || !trace.primaryCastFinished() || peers.stream().anyMatch(peer -> !peer.isDead())
				|| !stage.explosion() && !trigger.isDead())
				&& System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			if (delivered.size() != peers.size()) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_EVENT"); }
			if (!trace.primaryCastFinished()) { throw new AcademyActors.Unsupported("EXACT_CHAMBER_TREASURE_CAST"); }
			if (peers.stream().anyMatch(peer -> !peer.isDead()) || !stage.explosion() && !trigger.isDead())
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
			cleanup.forEach(Runnable::run);
		}
		if (exposure != null)
		{
			metrics.put("nativeChamberProtectedHpLoss", Math.max(0, exposedHp - exposure.victim().getCurrentHp()));
			metrics.put("nativeChamberBlastSources", (double) delivered.size());
		}
		metrics.put("nativeChamberTreasureContact", strike.hp());
		metrics.put("nativeChamberTreasureTriggerAlive", trigger.isDead() ? 0d : 1d);
		metrics.put("nativeChamberTreasureSpacing", trigger.calculateDistance3D(receiver));
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(player -> !player.isAlikeDead()).count(),
			trigger.isDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
	}
}
