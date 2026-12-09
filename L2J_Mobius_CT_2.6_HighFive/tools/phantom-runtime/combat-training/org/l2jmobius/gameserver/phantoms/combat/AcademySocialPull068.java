package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.AcademyScenarioSpec.Pull;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Compare a damaging pull with drawing a target out of range of its clan before striking. */
final class AcademySocialPull068
{
	static final int TEMPTATION = 511;
	static final int OPENING_DISTANCE = 300;
	static final int SECONDS = 24;

	private AcademySocialPull068() { }

	static boolean caller(NpcTemplate npc)
	{
		final int range = helpRange(npc);
		return !npc.isAggressive() && npc.getBaseAttackRange() <= 80 && npc.getLevel() >= 45 && npc.getLevel() <= 77
			&& AcademyEncounterProfiles068.social(npc) && range >= 120 && range + npc.getBaseAttackRange() + 32 <= OPENING_DISTANCE
			&& npc.getParameters().getMinionList("Privates").isEmpty();
	}

	static boolean related(NpcTemplate caller, NpcTemplate helper)
	{
		return !helper.isAggressive() && Math.abs(caller.getLevel() - helper.getLevel()) <= 5
			&& caller.isClan(helper.getClans()) && (!helper.hasIgnoreClanNpcIds() || !helper.getIgnoreClanNpcIds().contains(caller.getId()))
			&& helper.getParameters().getMinionList("Privates").isEmpty();
	}

	private static int helpRange(NpcTemplate npc) { return npc.getClanHelpRange() + npc.getCollisionRadius(); }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var party = scene.left();
		final var enemies = scene.monsters();
		final var marker = recipe.setup().fieldPull();
		final Player puller = party.getFirst();
		final Monster lead = enemies.getFirst();
		final var helpers = enemies.subList(1, enemies.size());
		final var geo = GeoEngine.getInstance();
		final int range = helpRange(lead.getTemplate());
		if (marker == null || !scene.right().isEmpty() || helpers.isEmpty() || !caller(lead.getTemplate()) || lead.isChampion()
			|| lead.isRaid() || lead.isRaidMinion() || lead.isInvul() || !lead.isAutoAttackable(puller)
			|| lead.getMostHated() != null || !geo.canSeeTarget(puller, lead)
			|| helpers.stream().anyMatch(helper -> !related(lead.getTemplate(), helper.getTemplate()) || helper.isChampion()
				|| helper.getMostHated() != null || helper.isInvul() || helper.isRaid() || helper.isRaidMinion()
				|| !lead.isInsideRadius3D(helper, range) || !geo.canSeeTarget(helper, puller)
				|| helper.getAI().getIntention() != Intention.IDLE && helper.getAI().getIntention() != Intention.ACTIVE))
		{ throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_CONTEXT"); }

		final boolean quiet = marker == Pull.TEMPTATION;
		final Skill skill = quiet ? AcademyTactics.trainingSkill(puller, TEMPTATION) : null;
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String snapshot = AcademyNativeEpisode.initialDigest(party, enemies, recipe.setup());
		final String component = quiet ? AcademyTactics.componentKey(puller, lead, skill) : "";
		final List<AcademyEffectTrace.Atom> atoms;
		if (quiet)
		{
			if (skill == null || skill.getLevel() != 1 || skill.isPvPOnly() || !AcademyMechanics.safeForPrivateDispatch(skill)
				|| component.isEmpty() || !puller.checkDoCastConditions(skill) || !skill.checkCondition(puller, lead, false, false)
				|| !skill.getTargetList(puller, false, lead).equals(List.of(lead)))
			{ throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_TEMPTATION"); }
			atoms = tempt(puller, lead, party, enemies, skill, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(6)), cancelled);
			retreat(puller, lead);
			// Temptation writes hate without the attacked callback that clears the stock post-spawn grace.
			final long pursuitDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(17));
			while (helpers.stream().anyMatch(helper -> lead.isInsideRadius3D(helper, range))
				&& helpers.stream().noneMatch(helper -> helper.getHating(puller) > 0)
				&& System.nanoTime() < pursuitDeadline && !puller.isAlikeDead())
			{ AcademyNpcScenario068.pause(cancelled); }
			if (helpers.stream().anyMatch(helper -> lead.isInsideRadius3D(helper, range) || helper.getHating(puller) > 0))
			{
				final long spacing = Math.round(helpers.stream().mapToDouble(lead::calculateDistance3D).min().orElseThrow());
				final long joined = helpers.stream().filter(helper -> helper.getHating(puller) > 0).count();
				throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_NOT_SEPARATED_" + spacing + "_HATE_" + joined);
			}
		}
		else { atoms = List.of(); }
		final double beforeHitSpacing = helpers.stream().mapToDouble(lead::calculateDistance3D).min().orElseThrow();
		final var strike = AcademyRaidReinforcement068.hitThatDamages(puller, lead,
			Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4)), cancelled);
		if (strike == null) { throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_WITHOUT_DAMAGE"); }
		final long settle = Math.min(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300));
		while (System.nanoTime() < settle) { AcademyNpcScenario068.pause(cancelled); }
		final long joined = helpers.stream().filter(helper -> helper.getHating(puller) > 0).count();
		if (quiet ? joined != 0 : joined == 0)
		{ throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_RECRUITMENT_" + joined); }
		final var actions = new ArrayList<AcademyCampaign.Action>();
		if (quiet)
		{ AcademyRaidReinforcement068.respond(party, List.of(lead), actions, Set.of(), start, deadline, knowledge, cancelled); }
		AcademyRaidReinforcement068.respond(party, enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
		final var metrics = Map.of("nativeSocialPullEligible", (double) helpers.size(), "nativeSocialPullJoined", (double) joined,
			"nativeSocialPullFirstDamage", strike.hp(), "nativeSocialPullHelpRange", (double) range, "nativeSocialPullSpacing", beforeHitSpacing);
		final var opening = new AcademyCampaign.Opening(component, snapshot, skill == null ? 0 : skill.getId(), -1, false, false);
		final int left = (int) party.stream().filter(actor -> !actor.isAlikeDead()).count();
		final int right = (int) enemies.stream().filter(enemy -> !enemy.isAlikeDead()).count();
		final String outcome = quiet ? "MEASURED" : left == 0 ? right == 0 ? "DRAW" : "LOSS" : right == 0 ? "WIN" : "TIMEOUT";
		return new AcademyCampaign.Result(outcome, actions, left, right, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms);
	}

	private static void retreat(Player puller, Monster lead)
	{
		final int dx = puller.getX() - lead.getX(), dy = puller.getY() - lead.getY();
		final double distance = Math.hypot(dx, dy);
		if (distance < 1) { return; }
		for (int step : new int[] { 120, 80, 40 })
		{
			final int x = puller.getX() + (int) Math.round(dx * step / distance);
			final int y = puller.getY() + (int) Math.round(dy * step / distance);
			final var point = new Location(x, y, GeoEngine.getInstance().getHeight(x, y, puller.getZ()));
			if (!AcademyActions.arenaPath(puller, point)) { continue; }
			PlayerNativeWork.run(puller, List.of(lead), "ACADEMY_SOCIAL_PULL_RETREAT", () -> puller.moveToLocation(x, y, point.getZ(), 0));
			return;
		}
	}

	private static List<AcademyEffectTrace.Atom> tempt(Player puller, Monster lead, List<Player> party, List<Monster> enemies,
		Skill skill, long deadline, BooleanSupplier cancelled) throws InterruptedException
	{
		final Set<Creature> roster = new HashSet<>(party);
		roster.addAll(enemies);
		try (var trace = AcademyEffectTrace.open(puller.getNativeWorkOwner(), puller, lead, skill, roster, AcademyActions::arenaPath))
		{
			final boolean[] issued = { false };
			PlayerNativeWork.run(puller, List.of(lead), "ACADEMY_SOCIAL_PULL", () ->
			{
				puller.setTarget(lead);
				issued[0] = puller.useMagic(skill, true, false);
			});
			if (!issued[0]) { throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_CAST_REFUSED"); }
			while (!trace.primaryCastFinished() && System.nanoTime() < deadline) { AcademyNpcScenario068.pause(cancelled); }
			final var atoms = trace.atoms();
			if (!trace.primaryCastFinished() || lead.getHating(puller) <= 0 || lead.getAttackByList().contains(puller)
				|| atoms.stream().noneMatch(atom -> atom.targetId() == lead.getObjectId() && atom.operation().equals("HATE") && atom.after() > atom.before()))
			{ throw new AcademyActors.Unsupported("EXACT_SOCIAL_PULL_TEMPTATION_WITHOUT_HATE"); }
			return atoms;
		}
	}
}
