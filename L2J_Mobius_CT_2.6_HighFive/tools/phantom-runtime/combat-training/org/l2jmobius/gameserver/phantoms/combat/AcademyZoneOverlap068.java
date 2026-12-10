package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The three naturally overlapping Plains curses and a field archer attacking the same recipient. */
final class AcademyZoneOverlap068
{
	static final String ENCOUNTER = "plains-poison-overlap";
	static final int ARCHER = 22772;
	static final int SECONDS = 18;
	private static final int STOCK_X = 81904;
	private static final int STOCK_Y = 77698;
	private static final int STOCK_Z = -3591;

	private AcademyZoneOverlap068() { }

	static boolean roster(List<AcademyScenarioSpec.Npc> opponents)
	{
		return opponents.size() == 1 && opponents.getFirst().id() == ARCHER && opponents.getFirst().level() == 83;
	}

	static AcademyFixedZone068.Source primary()
	{
		return AcademyFixedZone068.SOURCES.stream().filter(source -> source.name().equals("oren21_2220_a01_1")).findFirst().orElseThrow();
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var owner = scene.left().getFirst();
		final var archer = scene.monsters().getFirst();
		final var sources = AcademyFixedZone068.SOURCES.stream().filter(source -> source.skill() == 6435)
			.sorted(java.util.Comparator.comparingInt(AcademyFixedZone068.Source::rank).reversed()).toList();
		if (!AcademyEffectTrace.privateOwner(owner) || rank != primary().skillDefinition() || archer.getId() != ARCHER || sources.size() != 3
			|| sources.stream().anyMatch(source -> source.zone() == null || !source.zone().isInsideZone(STOCK_X, STOCK_Y, STOCK_Z)))
		{ throw new AcademyActors.Unsupported("EXACT_PLAINS_ZONE_OVERLAP"); }
		final var main = primary().zone();
		final var footprint = AcademyZoneEfficacy068.footprint(scene.left());
		final var zones = sources.stream().map(source -> source.zone().academyFixedCopy(owner, source.skillDefinition(), footprint)).toList();
		final var strongest = zones.getFirst();
		final var participants = new HashSet<Creature>(scene.left());
		participants.add(archer);
		final String context = AcademyTactics.fixedZoneComponentKey(owner, rank, main);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PLAINS_ZONE_CONTEXT"); }
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var actions = new ArrayList<AcademyCampaign.Action>();
		try
		{
			final List<AcademyEffectTrace.Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, participants, AcademyActions::arenaPath))
			{
				enter(strongest, scene.left());
				final long until = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(14));
				while (trace.atoms().stream().noneMatch(AcademyFixedZone068::damage) && System.nanoTime() < until)
				{ AcademyNpcScenario068.pause(cancelled); }
				atoms = trace.atoms();
			}
			if (atoms.stream().noneMatch(AcademyFixedZone068::damage)) { throw new AcademyActors.Unsupported("EXACT_PLAINS_ACTIVE_CURSE"); }
			for (var zone : zones.subList(1, zones.size())) { enter(zone, scene.left()); }
			if (zones.stream().anyMatch(zone -> !zone.isCharacterInZone(owner))) { throw new AcademyActors.Unsupported("EXACT_PLAINS_MEMBERSHIP"); }
			final var ongoing = AcademyTactics.projectedZoneDamage(owner, strongest, rank, knowledge);
			if (ongoing == null || !ongoing.active()) { throw new AcademyActors.Unsupported("EXACT_PLAINS_ONGOING_CURSE"); }
			final var strike = archer.getTemplate().getSkills().get(6423);
			if (strike == null || strike.getLevel() != 1) { throw new AcademyActors.Unsupported("EXACT_PLAINS_ARCHER_RANK"); }
			try (var pressure = AcademyEffectTrace.openOpponent(owner.getNativeWorkOwner(), archer, owner, strike, participants, AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(archer, List.of(owner), "ACADEMY_PLAINS_ARCHER", () ->
				{
					archer.setTarget(owner);
					archer.getAI().setIntention(Intention.CAST, strike, owner);
					if (!archer.announcesMagicCastAt(owner)) { throw new AcademyActors.Unsupported("EXACT_PLAINS_ARCHER_CAST"); }
					final long estimateUntil = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(1));
					recordDanger(metrics, "nativeOverlapSingleMs", owner, List.of(), List.of(strongest), knowledge, estimateUntil);
					recordDanger(metrics, "nativeOverlapZoneMs", owner, List.of(), zones, knowledge, estimateUntil);
					recordDanger(metrics, "nativeOverlapCombatMs", owner, List.of(archer.getObjectId()), zones, knowledge, estimateUntil);
				});
				final long attackUntil = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
				while ((!pressure.primaryCastFinished() || pressure.impact().settlement() == null) && System.nanoTime() < attackUntil)
				{ AcademyNpcScenario068.pause(cancelled); }
				final var contact = pressure.impact().settlement();
				if (!pressure.primaryCastFinished() || contact == null || contact.hp() + contact.cp() <= 0)
				{ throw new AcademyActors.Unsupported("EXACT_PLAINS_ARCHER_SETTLEMENT"); }
				metrics.put("nativeOverlapIncoming", contact.hp() + contact.cp());
				metrics.put("nativeOverlapArcherStun", owner.isAffectedBySkill(strike.getId()) ? 1d : 0d);
			}
			metrics.put("nativeOverlapActiveRank", (double) rank.getLevel());
			metrics.put("nativeOverlapTick", ongoing.tick());
			if (ongoing.estimate() != null)
			{
				metrics.put(AcademyAdaptivePlanner.consultedComponent(ongoing.estimate().feature(), ongoing.estimate().change()), 1d);
			}
			AcademyRaidReinforcement068.respond(scene.left(), scene.monsters(), actions, java.util.Set.of(), start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) scene.left().stream().filter(member -> !member.isAlikeDead()).count(),
				archer.isAlikeDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
		}
		finally
		{
			for (var zone : zones.reversed())
			{
				synchronized (zone)
				{
					for (var member : scene.left())
					{ PlayerNativeWork.run(member, "ACADEMY_PLAINS_EXIT", () -> zone.removeCharacter(member)); }
				}
			}
		}
	}

	private static void recordDanger(Map<String, Double> metrics, String key, Player owner, List<Integer> attackers, List<EffectZone> zones,
		AcademyKnowledge knowledge, long deadline)
	{
		PhantomTacticalDecision.supportZoneDangerMillis(owner, attackers, zones, knowledge, deadline)
			.ifPresent(value -> metrics.put(key, (double) value));
	}

	private static void enter(EffectZone zone, List<Player> allies)
	{
		synchronized (zone)
		{
			for (var ally : allies) { PlayerNativeWork.run(ally, "ACADEMY_PLAINS_ENTER", () -> zone.revalidateInZone(ally)); }
		}
	}
}
