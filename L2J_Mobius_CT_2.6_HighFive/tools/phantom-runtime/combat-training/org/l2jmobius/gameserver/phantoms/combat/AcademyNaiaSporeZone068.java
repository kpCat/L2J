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
import org.l2jmobius.gameserver.model.zone.type.NaiaSporeChallenge;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** The first spore wave and poison after a real Mutated Elpy death. */
public final class AcademyNaiaSporeZone068
{
	static final int SECONDS = 17;
	static final int MIN_PARTY = 2;

	private AcademyNaiaSporeZone068() { }

	public static boolean admits(AcademyScenarioSpec setup)
	{
		// The stock room managers start the preceding rooms only for a party.
		if (setup == null || setup.left().size() < MIN_PARTY || !setup.encounter().equals("ordinary")
			|| !new AcademyScenarioSpec.NpcCast(0, 0, NaiaSporeChallenge.SKILL, NaiaSporeChallenge.RANK).equals(setup.npcCast()))
		{ return false; }
		final var npcs = setup.npcs();
		return (npcs.size() == 2 || npcs.size() == 4) && npcs.getFirst().id() == NaiaSporeChallenge.ELPY
			&& npcs.getFirst().level() == 50 && npcs.stream().skip(1)
				.allMatch(npc -> npc.id() == NaiaSporeChallenge.BASIC_SPORE && npc.level() == 83 && npc.hpPermille() == 1000);
	}

	static EffectZone stock()
	{
		final var zone = ZoneManager.getInstance().getZoneById(NaiaSporeChallenge.ZONE, EffectZone.class);
		return NaiaSporeChallenge.supplies(zone) ? zone : null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws Exception
	{
		final var allies = scene.left();
		final var owner = allies.getFirst();
		final var elpy = scene.monsters().getFirst();
		final var stock = stock();
		if (stock == null || rank == null || rank.getId() != NaiaSporeChallenge.SKILL || rank.getLevel() != NaiaSporeChallenge.RANK
			|| scene.monsters().size() != 1 || !scene.contains(elpy) || elpy.isAlikeDead()
			|| NaiaSporeChallenge.unlocked(elpy, stock) || recipe.durationSeconds() < SECONDS)
		{ throw new AcademyActors.Unsupported("EXACT_NAIA_SPORE_SOURCE"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		double elpyDamage = 0;
		final long elpyDeadline = start + TimeUnit.SECONDS.toNanos(5);
		while (!elpy.isDead() && System.nanoTime() < elpyDeadline)
		{
			final var hit = AcademyRaidReinforcement068.hitThatDamages(owner, elpy, elpyDeadline, cancelled);
			if (hit != null) { elpyDamage += hit.hp(); }
		}
		if (elpyDamage <= 0 || !elpy.isDead()) { throw new AcademyActors.Unsupported("EXACT_NAIA_ELPY_DEFEAT"); }
		final var spores = scene.spawnNaiaSpores(elpy);
		final String context = AcademyTactics.defeatZoneComponentKey(owner, elpy, rank, stock);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_NAIA_SPORE_ZONE_CONTEXT"); }
		final var intended = spores.size() == 1 ? List.of(owner) : allies;
		final var zone = stock.academyDefeatCopy(owner, elpy, rank, AcademyZoneEfficacy068.footprint(intended));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(spores);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
		try
		{
			final List<Atom> atoms;
			final long observationDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var ally : allies)
					{ PlayerNativeWork.run(ally, "ACADEMY_NAIA_ENTER", () -> zone.revalidateInZone(ally)); }
					if (allies.stream().anyMatch(ally -> zone.academyRecipient(ally, rank) != intended.contains(ally)))
					{ throw new AcademyActors.Unsupported("EXACT_NAIA_SPORE_ZONE_RECIPIENTS"); }
					AcademyFixedZone068.observeDamageForecast(metrics, owner, zone, rank, knowledge);
				}
				while (!AcademyFixedZone068.observed(trace, AcademyFixedZone068.Effect.HP_TICK) && System.nanoTime() < observationDeadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!AcademyFixedZone068.observed(trace, AcademyFixedZone068.Effect.HP_TICK))
				{ throw new AcademyActors.Unsupported("EXACT_NAIA_POISON_NOT_OBSERVED"); }
				atoms = trace.atoms();
			}
			metrics.put("nativeNaiaZone", (double) stock.getId());
			metrics.put("nativeNaiaElpyDamage", elpyDamage);
			metrics.put("nativeNaiaInitialSpores", (double) spores.size());
			metrics.put("nativeNaiaExposed", (double) intended.size());
			metrics.put("nativeNaiaPoisonDamage", atoms.stream().filter(AcademyFixedZone068::damage).mapToDouble(atom -> atom.before() - atom.after()).sum());
			final var hit = AcademyRaidReinforcement068.hitThatDamages(owner, spores.getFirst(),
				Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3)), cancelled);
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(allies, spores, actions, Set.of(), start, deadline, knowledge, cancelled);
			final var sporeIds = spores.stream().map(Creature::getObjectId).collect(java.util.stream.Collectors.toSet());
			metrics.put("nativeNaiaSporeDamage", (hit == null ? 0 : hit.hp()) + actions.stream()
				.filter(action -> sporeIds.contains(action.targetId())).mapToDouble(AcademyCampaign.Action::hp).sum());
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(ally -> !ally.isAlikeDead()).count(),
				(int) spores.stream().filter(spore -> !spore.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var ally : allies)
				{ PlayerNativeWork.run(ally, "ACADEMY_NAIA_EXIT", () -> zone.removeCharacter(ally)); }
			}
		}
	}
}
