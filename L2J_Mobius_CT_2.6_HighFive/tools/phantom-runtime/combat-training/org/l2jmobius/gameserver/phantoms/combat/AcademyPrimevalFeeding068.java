package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.PrimevalFeeding;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A passive opportunity to redirect attacks from an actually protected opponent. */
final class AcademyPrimevalFeeding068
{
	static final int SECONDS = 14;

	private AcademyPrimevalFeeding068() { }

	static boolean supports(AcademyScenarioSpec setup)
	{
		return setup != null && setup.encounter().equals("ordinary") && setup.right().isEmpty()
			&& setup.npcs().size() == 3 && PrimevalFeeding.predator(setup.npcs().getFirst().id())
			&& PrimevalFeeding.prey(setup.npcs().get(1).id()) && !PrimevalFeeding.prey(setup.npcs().getLast().id())
			&& new AcademyScenarioSpec.NpcCast(0, 0, PrimevalFeeding.SHIELD, 1).equals(setup.npcCast());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill shield,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var party = scene.left();
		final var opponents = scene.monsters();
		final var observer = party.getFirst();
		final var predator = opponents.getFirst();
		final var prey = opponents.get(1);
		final var alternative = opponents.getLast();
		if (shield == null || shield != PrimevalFeeding.shield() || !scene.contains(predator)
			|| !scene.contains(prey) || !scene.contains(alternative) || predator.isInvul() || prey.isDead()
			|| recipe.durationSeconds() < SECONDS || PrimevalFeeding.begin(predator, alternative))
		{ throw new AcademyActors.Unsupported("EXACT_PRIMEVAL_FEEDING_ROSTER"); }
		final String key = AcademyTactics.opponentComponentKey(observer, predator, predator, shield);
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PRIMEVAL_SHIELD_CONTEXT"); }
		final String snapshot = AcademyNativeEpisode.initialDigest(party, opponents, recipe.setup());
		final var opening = new AcademyCampaign.Opening(key, snapshot, shield.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(predator, observer, predator);
		final var roster = new HashSet<Creature>(party);
		roster.addAll(opponents);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final List<AcademyEffectTrace.Atom> atoms;
		try (var trace = AcademyEffectTrace.openOpponent(observer.getNativeWorkOwner(), predator, predator, shield,
			Set.copyOf(roster), AcademyActions::arenaPath))
		{
			final int x = predator.getX() + 28, y = predator.getY();
			final var at = new Location(x, y, GeoEngine.getInstance().getHeight(x, y, predator.getZ()));
			final int alternateX = observer.getX() - 32 * Integer.signum(predator.getX() - observer.getX());
			final int alternateY = observer.getY() - 32 * Integer.signum(predator.getY() - observer.getY());
			final var alternateAt = new Location(alternateX, alternateY, GeoEngine.getInstance().getHeight(alternateX, alternateY, observer.getZ()));
			if (!AcademyActions.arenaPath(prey, at) || !AcademyActions.arenaPath(alternative, alternateAt)
				|| !AcademyActions.arenaPath(observer, alternateAt)) { throw new AcademyActors.Unsupported("EXACT_PRIMEVAL_PACK_PATH"); }
			PlayerNativeWork.run(predator, List.of(prey, alternative, observer), "ACADEMY_PRIMEVAL_FEED", () ->
			{
				prey.setXYZ(at);
				alternative.setXYZ(alternateAt);
				if (!PrimevalFeeding.begin(predator, prey)) { throw new AcademyActors.Unsupported("EXACT_PRIMEVAL_FEED_CAST"); }
			});
			while ((!predator.isInvul() || !trace.primaryCastFinished()) && System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			final var active = predator.getEffectList().getBuffInfoBySkillId(shield.getId());
			if (!prey.isDead() || !predator.isInvul() || !trace.primaryCastFinished()
				|| !AcademyScenario066.statusActive(active, predator, shield.getId(), shield.getLevel()))
			{ throw new AcademyActors.Unsupported("EXACT_PRIMEVAL_SHIELD_NOT_APPLIED"); }
			atoms = trace.atoms();
			metrics.put("nativePrimevalShieldSeconds", (double) active.getAbnormalTime());
			metrics.put("nativePrimevalShieldMillis", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) * 1d);
		}
		try (var refused = AcademyActions.chooseAndDispatch(observer, party, List.of(predator), false, 0, knowledge))
		{
			if (refused != null) { throw new IllegalStateException("ACADEMY_PRIMEVAL_INVULNERABLE_TARGET_ADMITTED"); }
		}
		final var actions = new ArrayList<AcademyCampaign.Action>();
		double openingDamage = 0;
		try (var choice = AcademyActions.chooseAndDispatch(observer, party, opponents, false, 0, knowledge))
		{
			if (observer.getTarget() == predator) { throw new IllegalStateException("ACADEMY_PRIMEVAL_SHIELD_SELECTED"); }
			metrics.put("nativePrimevalAlternateSelected", observer.getTarget() == alternative ? 1d : 0d);
			if (choice != null)
			{
				final long decisionDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1500));
				while (System.nanoTime() < decisionDeadline)
				{
					final var receipt = choice.poll();
					if (receipt == null) { AcademyNpcScenario068.pause(cancelled); continue; }
					if (receipt.verified())
					{
						actions.add(AcademyCampaign.Action.from(receipt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)));
						if (receipt.targetId() == alternative.getObjectId()) { openingDamage = receipt.hp(); }
					}
					break;
				}
			}
		}
		double controlDamage = 0;
		if (openingDamage == 0)
		{
			final var hit = AcademyRaidReinforcement068.hitThatDamages(observer, alternative, deadline, cancelled);
			if (hit != null) { controlDamage = hit.hp(); }
		}
		AcademyRaidReinforcement068.respond(party, opponents, actions, Set.of(), start, deadline, knowledge, cancelled);
		final double damage = controlDamage + actions.stream().filter(action -> action.targetId() == alternative.getObjectId())
			.mapToDouble(AcademyCampaign.Action::hp).sum();
		if (damage <= 0 || !predator.isInvul() || actions.stream().anyMatch(action -> action.targetId() == predator.getObjectId() && action.hp() > 0))
		{
			throw new AcademyActors.Unsupported("EXACT_PRIMEVAL_ALTERNATE_STRIKE_" + actions.size() + "_"
				+ Math.round(observer.calculateDistance3D(alternative)) + "_" + (alternative.isAutoAttackable(observer) ? 1 : 0));
		}
		metrics.put("nativePrimevalShieldActionRefused", 1d);
		metrics.put("nativePrimevalAlternateDamage", damage);
		return new AcademyCampaign.Result("MEASURED", actions, (int) party.stream().filter(member -> !member.isDead()).count(),
			(int) opponents.stream().filter(enemy -> !enemy.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}
}
