package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.model.actor.instance.VenomRaidDisplacement;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.npc.OnNpcSkillFinished;
import org.l2jmobius.gameserver.model.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.util.LocationUtil;

/** A raid group keeps an attacker within reach while a boss displaces its primary target. */
public final class AcademyVenomRaid068
{
	static final String AXIS = "RAID_VENOM_DISPLACEMENT";
	static final int SECONDS = 28;

	private AcademyVenomRaid068() { }

	public static boolean exercise(AcademyScenarioSpec setup)
	{
		return setup != null && setup.encounter().equals("raid:stock") && setup.npcs().size() == 1
			&& setup.npcs().getFirst().id() == VenomRaidDisplacement.VENOM && setup.npcCast() != null
			&& setup.npcCast().source() == 0 && setup.npcCast().recipient() == 0 && setup.npcCast().rank() == 1
			&& VenomRaidDisplacement.rank(setup.npcCast().id()) != null;
	}

	public static List<Location> formation(int party)
	{
		final var center = VenomRaidDisplacement.throne();
		final var points = new ArrayList<Location>(party + 1);
		points.add(point(center, -42, 0));
		points.add(point(center, -98, 44));
		for (int slot = 2; slot < party; slot++)
		{
			points.add(point(center, 230 + (slot / 3) * 28, (slot % 3 - 1) * 55));
		}
		points.add(point(center, 0, 0));
		return List.copyOf(points);
	}

	private static Location point(Location center, int offsetX, int offsetY)
	{
		final int x = center.getX() + offsetX;
		final int y = center.getY() + offsetY;
		final var geo = GeoEngine.getInstance();
		final int z = geo.getHeight(x, y, center.getZ());
		if (!geo.hasGeo(x, y) || Math.abs(z - center.getZ()) > 128)
		{ throw new AcademyActors.Unsupported("EXACT_VENOM_STOCK_POSITION"); }
		return new Location(x, y, z);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var party = scene.left();
		final var tank = party.getFirst();
		if (!exercise(recipe.setup()) || party.size() < AcademyScenarioSpec.MIN_RAID_PARTY
			|| !(scene.monsters().getFirst() instanceof RaidBoss boss) || boss.getId() != VenomRaidDisplacement.VENOM
			|| rank == null || VenomRaidDisplacement.rank(recipe.setup().npcCast().id()) != rank || !AcademyEffectTrace.privateOwner(tank))
		{ throw new AcademyActors.Unsupported("EXACT_VENOM_RAID_SOURCE"); }
		final boolean area = rank.getId() == VenomRaidDisplacement.AREA;
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final String initial = AcademyNativeEpisode.initialDigest(party, scene.monsters(), recipe.setup());
		final String context = AcademyTactics.opponentComponentKey(tank, boss, tank, rank);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_VENOM_RAID_CONTEXT"); }
		boss.disableCoreAI(true);
		boss.setCurrentHp(boss.getMaxHp() * (area ? .29 : .8));
		final var initialContact = AcademyRaidReinforcement068.hitThatDamages(tank, boss, Math.min(deadline, start + TimeUnit.SECONDS.toNanos(8)), cancelled);
		if (initialContact == null) { throw new AcademyActors.Unsupported("EXACT_VENOM_RAID_CONTACT"); }

		final var before = party.stream().map(Location::new).toList();
		final var moved = new AtomicReference<List<Player>>();
		final var listener = boss.addListener(new ConsumerEventListener(boss, EventType.ON_NPC_SKILL_FINISHED,
			(OnNpcSkillFinished finished) ->
			{
				if (finished.getTarget() != tank || finished.getSkill() != rank || !scene.contains(boss)) { return; }
				moved.set(VenomRaidDisplacement.finish(boss, tank, rank, party, bound -> area ? 5 : 0));
			}, tank.getNativeWorkOwner()));
		try
		{
			final var roll = new AtomicInteger();
			final var selected = new AtomicReference<Skill>();
			PlayerNativeWork.run(boss, party, "ACADEMY_VENOM_PHASE", () ->
			{
				boss.addDamageHate(tank, 0, 120);
				selected.set(VenomRaidDisplacement.onAttack(boss, tank, true, () -> area && roll.getAndIncrement() == 0 ? 99 : 0));
			});
			final long castDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(7));
			while (moved.get() == null && System.nanoTime() < castDeadline) { AcademyNpcScenario068.pause(cancelled); }
			if (selected.get() != rank || moved.get() == null)
			{ throw new AcademyActors.Unsupported("EXACT_VENOM_RAID_CAST"); }
		}
		finally
		{
			boss.removeListener(listener);
		}
		for (var member : moved.get())
		{
			PlayerNativeWork.run(member, "ACADEMY_VENOM_RELOCATED", () ->
			{
				if (member.isTeleporting()) { member.onTeleported(); }
			});
		}
		final var expected = new ArrayList<Player>();
		for (int slot = 0; slot < party.size(); slot++)
		{
			if (slot == 0 || area && LocationUtil.calculateDistance(before.get(slot), before.getFirst(), true, false)
				<= VenomRaidDisplacement.NEARBY_RADIUS) { expected.add(party.get(slot)); }
		}
		if (!moved.get().equals(expected) || party.stream().anyMatch(member -> !scene.contains(member))
			|| moved.get().stream().anyMatch(member -> member.calculateDistance3D(before.get(party.indexOf(member))) < 300)
			|| boss.getHating(tank) > 0)
		{ throw new AcademyActors.Unsupported("EXACT_VENOM_RAID_DISPLACEMENT"); }

		final var responder = party.stream().filter(member -> !moved.get().contains(member))
			.filter(member -> GeoEngine.getInstance().canSeeTarget(member, boss))
			.max(java.util.Comparator.comparingInt(Player::getPhysicalAttackRange)).orElse(null);
		final var handoff = responder == null ? null : AcademyRaidReinforcement068.hitThatDamages(responder, boss, deadline, cancelled);
		if (handoff == null) { throw new AcademyActors.Unsupported("EXACT_VENOM_RAID_HANDOFF"); }
		final double distance = tank.calculateDistance3D(before.getFirst());
		final var metrics = AcademyNpcScenario068.identity(boss, tank, tank);
		metrics.put("nativeRaidDisplacedPlayers", (double) moved.get().size());
		metrics.put("nativeRaidDisplacementDistance", distance);
		metrics.put("nativeRaidDisplacementResponseDamage", handoff.hp());
		final var atom = new AcademyEffectTrace.Atom(tank.getObjectId(), tank.getNativeWorkOwner().epoch(), boss.getObjectId(),
			tank.getObjectId(), boss.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "VenomRaidDisplacement",
			"INSTANT", "DISPLACEMENT_DISTANCE", 0, distance);
		return new AcademyCampaign.Result("MEASURED", List.of(), party.size(), 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, new AcademyCampaign.Opening(context, initial, rank.getId(), -1, false, false), List.of(atom), Map.of());
	}
}
