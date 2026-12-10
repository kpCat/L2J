package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.EffectZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Representative field exposures with unmodified stock timing, effects and conditions. */
public final class AcademyFixedZone068
{
	private static final String PREFIX = "effect-hazard:";
	static final int SECONDS = 13;
	record Source(String name, int skill, int rank, int level, boolean periodic)
	{
		String encounter(boolean full) { return PREFIX + name + (full ? ":full" : ":lead"); }
		Skill skillDefinition() { return SkillData.getInstance().getExactSkill(skill, rank); }
		EffectZone zone()
		{
			final var zone = ZoneManager.getInstance().getZoneByName(name, EffectZone.class);
			return zone != null && zone.isEnabled() && zone.getInstanceTemplateId() <= 0 && zone.getInstanceId() <= 0
				&& InstanceType.Player.isType(zone.getTargetType()) && zone.configuredRanks().equals(Map.of(skill, rank)) ? zone : null;
		}
	}

	static final List<Source> SOURCES = List.of(
		new Source("spore_boss_poison_zone", 4070, 1, 48, false),
		new Source("devil_poison_001", 4148, 4, 45, true),
		new Source("fireswamp_1", 4150, 1, 64, true),
		new Source("godad_fire_zone1", 4150, 5, 76, true),
		new Source("18_25_naia_pillar_red", 4625, 8, 82, false),
		new Source("area_dehydration", 5399, 1, 80, true),
		new Source("godard11_2614_area_01", 5596, 1, 78, true),
		new Source("oren21_2220_a01_3", 6435, 1, 80, true),
		new Source("oren21_2220_a01_2", 6435, 2, 82, true),
		new Source("oren21_2220_a01_1", 6435, 3, 84, true),
		new Source("oren21_mb2220_ugoz01", 6436, 1, 84, true));

	private AcademyFixedZone068() { }

	public static boolean isEncounter(String encounter) { return source(encounter) != null; }

	static Source source(String encounter)
	{
		if (encounter == null || !encounter.startsWith(PREFIX)) { return null; }
		for (var source : SOURCES)
		{
			if (encounter.equals(source.encounter(true)) || encounter.equals(source.encounter(false))) { return source; }
		}
		return null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, Source source,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var allies = scene.left();
		final var enemies = scene.monsters();
		final var owner = allies.getFirst();
		final var stock = source.zone();
		final String context = AcademyTactics.fixedZoneComponentKey(owner, rank, stock);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_EFFECT_ZONE_SOURCE"); }
		final var intended = recipe.setup().encounter().equals(source.encounter(true)) ? allies : List.of(owner);
		final var zone = stock.academyFixedCopy(owner, rank, AcademyZoneEfficacy068.footprint(intended));
		final var roster = new HashSet<Creature>(allies);
		roster.addAll(enemies);
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(allies, enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final long observationDeadline = Math.min(deadline, start + TimeUnit.SECONDS.toNanos(7));
		try
		{
			final List<Atom> atoms;
			try (var trace = AcademyEffectTrace.open(owner.getNativeWorkOwner(), owner, owner, rank, roster, AcademyActions::arenaPath))
			{
				synchronized (zone)
				{
					for (var ally : allies)
					{ PlayerNativeWork.run(ally, "ACADEMY_HAZARD_ENTER", () -> zone.revalidateInZone(ally)); }
					if (allies.stream().anyMatch(ally -> zone.academyRecipient(ally, rank) != intended.contains(ally)))
					{ throw new AcademyActors.Unsupported("EXACT_EFFECT_ZONE_RECIPIENTS"); }
				}
				while (!observed(trace, source.periodic()) && System.nanoTime() < observationDeadline)
				{ AcademyNpcScenario068.pause(cancelled); }
				if (!observed(trace, source.periodic())) { throw new AcademyActors.Unsupported("EXACT_EFFECT_ZONE_NO_OBSERVATION"); }
				atoms = trace.atoms();
			}
			final var metrics = AcademyNpcScenario068.identity(owner, owner, owner);
			metrics.put("nativeHazardZone", (double) stock.getId());
			metrics.put("nativeHazardRecipients", (double) intended.size());
			metrics.put("nativeHazardOutside", (double) (allies.size() - intended.size()));
			metrics.put("nativeHazardHpLoss", atoms.stream().filter(AcademyFixedZone068::damage).mapToDouble(atom -> atom.before() - atom.after()).sum());
			final var actions = new ArrayList<AcademyCampaign.Action>();
			AcademyRaidReinforcement068.respond(allies, enemies, actions, Set.of(), start, deadline, knowledge, cancelled);
			return new AcademyCampaign.Result("MEASURED", actions, (int) allies.stream().filter(a -> !a.isAlikeDead()).count(),
				(int) enemies.stream().filter(npc -> !npc.isAlikeDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		finally
		{
			synchronized (zone)
			{
				for (var ally : allies)
				{ PlayerNativeWork.run(ally, "ACADEMY_HAZARD_EXIT", () -> zone.removeCharacter(ally)); }
			}
		}
	}

	private static boolean damage(Atom atom)
	{
		return atom.phase().equals("TICK") && atom.operation().equals("HP") && atom.after() < atom.before();
	}

	private static boolean observed(AcademyEffectTrace trace, boolean periodic)
	{
		final var atoms = trace.atoms();
		if (atoms.stream().anyMatch(atom -> atom.operation().equals("ZONE_CONDITION")
			|| atom.operation().equals("ZONE_PULSE") && atom.after() == 0)) { return true; }
		return trace.primaryCastFinished() && atoms.stream().anyMatch(atom -> atom.phase().equals("TRIAL") && atom.operation().equals("RESIST")
			&& atom.after() == 1 || (periodic ? damage(atom) : atom.phase().equals("STAT") && atom.before() != atom.after()));
	}
}
