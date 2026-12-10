package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.DoorData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.ZoneManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Door;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.zone.type.OlympiadStadiumZone;
import org.l2jmobius.gameserver.model.zone.type.PeaceZone;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;

/** An actual Devil's Isle door between the entry corridor and the regular flyer spawn. */
public final class AcademyDoorUnlock068
{
	static final String ENCOUNTER = "devil-door";
	public static final int DOOR = 21240003;
	static final int FLYER = 20840;
	private static final int X = 42166;
	private static final int DOOR_Y = 213285;
	private static final int FLYER_Y = 213480;
	private static final int Z = -3643;

	private AcademyDoorUnlock068() { }

	public static boolean isEncounter(String encounter) { return ENCOUNTER.equals(encounter); }

	public static boolean supports(Skill rank)
	{
		return AcademyChestUnlock068.supports(rank)
			&& AcademyMechanics.bindings(rank).stream().anyMatch(binding -> binding.handler().equals("OpenDoor"));
	}

	public static boolean roster(List<AcademyScenarioSpec.Npc> npcs)
	{
		return npcs.size() == 1 && npcs.getFirst().id() == FLYER && npcs.getFirst().level() == 47 && npcs.getFirst().hpPermille() == 1000;
	}

	public static boolean admits(Door door, int instance)
	{
		return door != null && instance > 0 && door.getInstanceId() == instance && door.getId() == DOOR && door.isSpawned()
			&& door.getX() == X && door.getY() == DOOR_Y && door.isOpenableBySkill() && door.checkCollision()
			&& door.isTargetable() && !door.isOpen() && !door.isOpenableByTime() && door.getGroupName() == null
			&& door != DoorData.getInstance().getDoor(DOOR);
	}

	public static List<Location> formation(int party)
	{
		final var points = new ArrayList<Location>();
		points.add(ground(X, DOOR_Y - 32));
		for (int member = 1; member < party; member++)
		{
			points.add(ground(X + (member % 3 - 1) * 24, DOOR_Y - 64 - (member - 1) / 3 * 24));
		}
		points.add(ground(X, FLYER_Y));
		return points;
	}

	private static Location ground(int x, int y)
	{
		final var geo = GeoEngine.getInstance();
		final int z = geo.getHeight(x, y, Z);
		final var zones = ZoneManager.getInstance();
		if (!geo.hasGeo(x, y) || Math.abs(z - Z) > 120 || zones.getZone(x, y, z, PeaceZone.class) != null
			|| zones.getZone(x, y, z, OlympiadStadiumZone.class) != null)
		{ throw new AcademyActors.Unsupported("EXACT_DOOR_STOCK_GROUND:" + x + "/" + y + "/" + z); }
		return new Location(x, y, z);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final Player actor = scene.left().getFirst();
		final Door door = scene.lessonDoor();
		final var enemy = scene.monsters().getFirst();
		if (!AcademyEffectTrace.privateOwner(actor) || !admits(door, scene.instanceId())
			|| !supports(rank) || actor.getKnownSkill(rank.getId()) != rank || enemy.getId() != FLYER)
		{ throw new AcademyActors.Unsupported("EXACT_DOOR_UNLOCK"); }
		final var grant = AcademyEquipment066.optionGrant(recipe.setup().left().getFirst().gear(), rank);
		if (rank.getId() == 3155)
		{
			final var equipped = grant == null ? null : grant.item(actor);
			if (equipped == null) { throw new AcademyActors.Unsupported("EXACT_DOOR_EQUIPMENT"); }
			AcademyEquipment066.awaitItemSkill(actor, equipped, rank, cancelled);
		}
		final var route = ground(X, FLYER_Y - 28);
		final var geo = GeoEngine.getInstance();
		final String context = AcademyTactics.componentKey(actor, door, rank);
		if (context.isEmpty() || !DoorData.getInstance().checkIfDoorsBetween(actor.getLocation(), route, scene.instanceId())
			|| geo.canMoveToTarget(actor.getX(), actor.getY(), actor.getZ(), route.getX(), route.getY(), route.getZ(), scene.instanceId()))
		{ throw new AcademyActors.Unsupported("EXACT_DOOR_CLOSED_PATH:" + actor.getLocation() + "/" + route); }
		final long keys = actor.getInventory().getInventoryItemCount(AcademyChestUnlock068.KEY, -1);
		if (keys < rank.getItemConsumeCount()) { throw new AcademyActors.Unsupported("EXACT_DOOR_KEYS"); }
		final long start = System.nanoTime();
		final long deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(actor, actor, door);
		metrics.put("nativeDoorOption", grant == null ? 0d : (double) grant.optionId());
		metrics.put("nativeDoorKeysBefore", (double) keys);
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		final boolean[] issued = { false };
		try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, door, rank, Set.of(actor, door), (from, destination) ->
			from.getInstanceId() == scene.instanceId() && from.calculateDistance2D(destination) <= 240
				&& geo.canMoveToTarget(from.getX(), from.getY(), from.getZ(), destination.getX(), destination.getY(), destination.getZ(), scene.instanceId())))
		{
			PlayerNativeWork.run(actor, List.of(door), "ACADEMY_DOOR_UNLOCK", () ->
			{
				actor.setTarget(door);
				issued[0] = actor.useMagic(rank, false, false);
			});
			while (issued[0] && !trace.primaryCastFinished() && System.nanoTime() < deadline) { AcademyNpcScenario068.pause(cancelled); }
			if (!trace.primaryCastFinished() || keys - actor.getInventory().getInventoryItemCount(AcademyChestUnlock068.KEY, -1) != rank.getItemConsumeCount())
			{ throw new AcademyActors.Unsupported("EXACT_DOOR_CAST_RECEIPT:" + issued[0]); }
			atoms.addAll(trace.atoms());
		}
		final int ordinal = AcademyMechanics.bindings(rank).stream().filter(binding -> binding.handler().equals("OpenDoor"))
			.findFirst().orElseThrow().ordinal();
		final boolean opened = door.isOpen();
		atoms.add(atom(actor, door, rank, ordinal, "TRIAL", "DOOR_UNLOCK", opened ? 1 : 0));
		metrics.put("nativeDoorOpened", opened ? 1d : 0d);
		int crossed = 0;
		if (opened)
		{
			for (var member : scene.left())
			{
				if (DoorData.getInstance().checkIfDoorsBetween(member.getLocation(), route, scene.instanceId())
					|| !geo.canMoveToTarget(member.getX(), member.getY(), member.getZ(), route.getX(), route.getY(), route.getZ(), scene.instanceId()))
				{ throw new AcademyActors.Unsupported("EXACT_OPEN_DOOR_PATH:" + member.getLocation() + "/" + route); }
				PlayerNativeWork.run(member, List.of(door, enemy), "ACADEMY_DOOR_PASSAGE", () ->
				{
					member.setRunning();
					member.getAI().setIntention(Intention.MOVE_TO, route);
				});
			}
			final long moveUntil = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
			while (scene.left().stream().anyMatch(member -> member.calculateDistance2D(route) > 16) && System.nanoTime() < moveUntil)
			{ AcademyNpcScenario068.pause(cancelled); }
			crossed = (int) scene.left().stream().filter(member -> member.getY() > DOOR_Y + 16 && member.isSpawned()).count();
			if (crossed != scene.left().size()) { throw new AcademyActors.Unsupported("EXACT_OPEN_DOOR_PASSAGE:" + crossed); }
			atoms.add(atom(actor, door, rank, ordinal, "INSTANT", "DOOR_PASSED_MEMBERS", crossed));
			final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, enemy, deadline, cancelled);
			if (hit != null && hit.hp() > 0)
			{
				metrics.put("nativeDoorCombatHp", hit.hp());
				atoms.add(atom(actor, door, rank, ordinal, "INSTANT", "AFTER_DOOR_COMBAT_HP", hit.hp()));
			}
		}
		metrics.put("nativeDoorMembersCrossed", (double) crossed);
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(member -> !member.isAlikeDead()).count(),
			enemy.isAlikeDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
	}

	private static AcademyEffectTrace.Atom atom(Player actor, Creature recipient, Skill rank, int ordinal, String phase, String operation, double value)
	{
		return new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(), recipient.getObjectId(),
			actor.getInstanceId(), rank.getId(), rank.getLevel(), ordinal, "GENERAL", "OpenDoor", phase, operation, 0, value);
	}
}
