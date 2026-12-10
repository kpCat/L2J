package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.model.zone.type.FourSepulcherHazards;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Starts at legal wave four and resolves its selected hazard through native combat. */
final class AcademySepulcherHazard068
{
	static final int SECONDS = 18;
	static final int ASTROLOGER = 18185;
	static final int KNIGHT = 18187;

	private AcademySepulcherHazard068() { }

	static FourSepulcherHazards source(AcademyScenarioSpec setup)
	{
		if (setup == null || setup.left().size() < FourSepulcherHazards.MIN_PARTY || !setup.encounter().equals("ordinary")
			|| setup.npcCast() == null || setup.npcs().isEmpty()) { return null; }
		final var npcs = setup.npcs();
		final var hazard = FourSepulcherHazards.forCharm(npcs.getFirst().id());
		if (hazard == null || !new AcademyScenarioSpec.NpcCast(0, 0, hazard.skill(), hazard.rank()).equals(setup.npcCast())
			|| npcs.size() != 1 && (npcs.size() != 3 || npcs.get(1).id() != ASTROLOGER || npcs.get(2).id() != KNIGHT))
		{ return null; }
		return hazard;
	}

	static String room(FourSepulcherHazards hazard, int parties, int opponents)
	{
		return FourSepulcherHazards.ROOMS.get((hazard.ordinal() + parties + opponents) % FourSepulcherHazards.ROOMS.size());
	}

	static EffectZone stock(FourSepulcherHazards hazard, String room)
	{
		final var zone = ZoneManager.getInstance().getZoneByName(hazard.zoneName(room), EffectZone.class);
		return hazard.supplies(zone) ? zone : null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, FourSepulcherHazards hazard,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final var charm = enemies.getFirst();
		final var stock = stock(hazard, room(hazard, allies.size(), enemies.size()));
		final String context = AcademyTactics.charmZoneComponentKey(owner, charm, rank, stock);
		if (context.isEmpty() || !scene.contains(charm) || recipe.durationSeconds() < SECONDS)
		{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HAZARD_SOURCE"); }
		final var intended = enemies.size() == 1 ? List.of(owner) : allies;
		final var zone = stock.academyCharmCopy(owner, charm, rank, AcademyZoneEfficacy068.footprint(intended));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final var effect = hazard == FourSepulcherHazards.POISON ? AcademyFixedZone068.Effect.HP_TICK : AcademyFixedZone068.Effect.STAT;
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long observationDeadline = start + TimeUnit.SECONDS.toNanos(7);
		final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var ally : allies)
					{ PlayerNativeWork.run(ally, "ACADEMY_SEPULCHER_ENTER", () -> zone.revalidateInZone(ally)); }
					if (allies.stream().anyMatch(ally -> zone.academyRecipient(ally, rank) != intended.contains(ally)))
					{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HAZARD_RECIPIENTS"); }
					if (effect == AcademyFixedZone068.Effect.HP_TICK)
					{ AcademyFixedZone068.observeDamageForecast(metrics, owner, zone, rank, knowledge); }
				}
				while (!AcademyFixedZone068.observed(trace, effect) && System.nanoTime() < observationDeadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!AcademyFixedZone068.observed(trace, effect))
				{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_HAZARD_NOT_OBSERVED"); }
				atoms = trace.atoms();
			}
			final var hit = AcademyRaidReinforcement068.hitThatDamages(owner, charm,
				Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
			final var actions = new ArrayList<AcademyCampaign.Action>();
			if (!FourSepulcherHazards.stops(charm, stock))
			{
				AcademyRaidReinforcement068.respond(allies, List.of(charm), actions, Set.of(), start,
					deadline - TimeUnit.SECONDS.toNanos(4), knowledge, cancelled);
			}
		if (!FourSepulcherHazards.stops(charm, stock) || zone.academyRecipient(owner, rank) || zone.isEnabled())
			{ throw new AcademyActors.Unsupported("EXACT_SEPULCHER_CHARM_NOT_DESTROYED"); }
			metrics.put("nativeSepulcherWave", (double) FourSepulcherHazards.WAVE);
			metrics.put("nativeSepulcherZone", (double) stock.getId());
			metrics.put("nativeSepulcherExposed", (double) intended.size());
			metrics.put("nativeSepulcherCharmDamage", (hit == null ? 0 : hit.hp()) + actions.stream()
				.filter(action -> action.targetId() == charm.getObjectId()).mapToDouble(AcademyCampaign.Action::hp).sum());
			metrics.put("nativeSepulcherCharmDestroyed", (double) charm.getId());
			AcademyRaidReinforcement068.respond(allies, enemies.subList(1, enemies.size()), actions, Set.of(),
				start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(ally -> !ally.isAlikeDead()).count(),
				(int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var ally : allies)
				{ PlayerNativeWork.run(ally, "ACADEMY_SEPULCHER_EXIT", () -> zone.removeCharacter(ally)); }
			}
		}
	}
}
