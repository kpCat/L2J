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
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.form.ZoneCuboid;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.model.zone.type.SeedOfAnnihilationEfficacy;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Native region pulse followed by a short encounter with local opponents. */
public final class AcademyZoneEfficacy068
{
	static final int SECONDS = 12;
	private static final String PREFIX = "effect-zone:";

	private AcademyZoneEfficacy068() { }

	static String encounter(int zone, boolean full) { return PREFIX + zone + (full ? ":full" : ":lead"); }

	public static int zone(String encounter)
	{
		if (encounter == null || !encounter.startsWith(PREFIX)) { return 0; }
		for (int zone : SeedOfAnnihilationEfficacy.ZONES)
		{ if (encounter.equals(encounter(zone, true)) || encounter.equals(encounter(zone, false))) { return zone; } }
		return 0;
	}

	static List<Integer> opponents(int zone)
	{
		return switch (zone)
		{
			case 60006 -> List.of(22746, 22747);
			case 60007 -> List.of(22754, 22755);
			case 60008 -> List.of(22760, 22761);
			default -> List.of();
		};
	}

	static boolean admitsRoster(int zone, List<AcademyScenarioSpec.Actor> allies, List<AcademyScenarioSpec.Npc> foes)
	{
		final List<Integer> opponents = opponents(zone);
		return !foes.isEmpty() && foes.stream().allMatch(npc -> opponents.contains(npc.id()))
			&& allies.stream().allMatch(actor -> actor.level() >= 80);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final int zoneId = zone(recipe.setup().encounter());
		final boolean full = recipe.setup().encounter().equals(encounter(zoneId, true));
		final var stock = ZoneManager.getInstance().getZoneById(zoneId, EffectZone.class);
		final String context = AcademyTactics.zoneEfficacyComponentKey(owner, rank, zoneId);
		if (stock == null || context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_EFFICACY_ZONE_SOURCE"); }
		final var intended = full ? allies : List.of(owner);
		final var zone = stock.academyEfficacyCopy(owner, rank, footprint(intended));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		try
		{
			final List<AcademyEffectTrace.Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				for (var ally : allies)
				{ PlayerNativeWork.run(ally, "ACADEMY_ZONE_ENTER", () -> zone.revalidateInZone(ally)); }
				while ((!trace.primaryCastFinished() || intended.stream().anyMatch(ally -> !hasEfficacy(ally, rank))) && System.nanoTime() < deadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!trace.primaryCastFinished() || allies.stream().anyMatch(ally -> hasEfficacy(ally, rank) != intended.contains(ally)))
				{ throw new AcademyActors.Unsupported("EXACT_EFFICACY_ZONE_RECIPIENTS"); }
				atoms = trace.atoms();
			}
			final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
			metrics.put("nativeEfficacyZone", (double) zoneId);
			metrics.put("nativeEfficacyRecipients", (double) intended.size());
			metrics.put("nativeEfficacyOutside", (double) (allies.size() - intended.size()));
			metrics.put("nativeEfficacyOpeningDamage", openingDamage(scene, recipe, rank, deadline, cancelled));
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(allies, enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
			final var opponentIds = enemies.stream().map(Creature::getObjectId).collect(java.util.stream.Collectors.toSet());
			metrics.put("nativeEfficacyFollowupDamage", actions.stream().filter(action -> opponentIds.contains(action.targetId()))
				.mapToDouble(AcademyCampaign.Action::hp).sum());
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(a -> !a.isAlikeDead()).count(),
				(int) enemies.stream().filter(npc -> !npc.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var ally : allies)
				{ PlayerNativeWork.run(ally, "ACADEMY_ZONE_EXIT", () -> zone.removeCharacter(ally)); }
			}
		}
	}

	private static double openingDamage(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill efficacy, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var owner = scene.left().getFirst();
		final var opponent = scene.monsters().getFirst();
		if (efficacy.getId() == 6442)
		{
			final var prominence = AcademyTactics.trainingSkill(owner, 1230);
			final int seconds = (int) Math.min(4, TimeUnit.NANOSECONDS.toSeconds(deadline - System.nanoTime()));
			if (prominence == null || seconds < 1) { return 0; }
			final var probe = AcademyCampaignPlan.Job.schedule(recipe, recipe.seed(), seconds, recipe.holdout(), false);
			final var cast = AcademyScenario066.measure(scene, probe, prominence, AcademyScenario066.Target.ENEMY, null, cancelled);
			return cast.atoms().stream().filter(atom -> atom.sourceId() == owner.getObjectId() && atom.targetId() == opponent.getObjectId()
				&& atom.operation().equals("HP") && atom.before() > atom.after()).mapToDouble(atom -> atom.before() - atom.after()).sum();
		}
		final long openingDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
		while (System.nanoTime() < openingDeadline && !owner.isAlikeDead() && !opponent.isAlikeDead())
		{
			if (!owner.isAttackDisabled())
			{
				final var hit = AcademyNpcScenario068.basicAttack(owner, opponent, false, openingDeadline, cancelled);
				if (hit != null && hit.hp() > 0) { return hit.hp(); }
			}
			AcademyNpcScenario068.pause(cancelled);
		}
		return 0;
	}

	private static boolean hasEfficacy(Player actor, Skill rank)
	{
		return AcademyScenario066.statusActive(actor.getEffectList().getBuffInfoBySkillId(rank.getId()), actor, rank.getId(), rank.getLevel());
	}

	static ZoneCuboid footprint(List<? extends Creature> creatures)
	{
		return new ZoneCuboid(creatures.stream().mapToInt(Creature::getX).min().orElseThrow() - 2,
			creatures.stream().mapToInt(Creature::getX).max().orElseThrow() + 2,
			creatures.stream().mapToInt(Creature::getY).min().orElseThrow() - 2,
			creatures.stream().mapToInt(Creature::getY).max().orElseThrow() + 2,
			creatures.stream().mapToInt(Creature::getZ).min().orElseThrow() - 4,
			creatures.stream().mapToInt(Creature::getZ).max().orElseThrow() + 4);
	}
}
