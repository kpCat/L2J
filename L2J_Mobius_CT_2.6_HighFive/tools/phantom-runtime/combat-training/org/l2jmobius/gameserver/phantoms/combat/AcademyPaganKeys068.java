package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.DoorData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Door;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.network.clientpackets.UseItem;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Named stock keys on private copies of their real door routes. */
public final class AcademyPaganKeys068
{
	static final int SECONDS = 16;
	static final int PAILAKA_TEMPLATE = 44;
	static final int PAILAKA_MIN_LEVEL = 61;
	static final int PAILAKA_MAX_LEVEL = 67;
	static final int CRYSTAL_CAVERNS_TEMPLATE = 10;
	private static final int CRYSTAL_MIN_LEVEL = 78;

	public record Gate(String encounter, int item, int skill, List<Integer> doors, int enemy, int enemyLevel, int leadLevel,
		int x, int y, int z, int dx, int dy, int passageDistance, int instanceTemplate)
	{
		public int firstDoor() { return doors.getFirst(); }
		Skill rank() { return SkillData.getInstance().getExactSkill(skill, 1); }
		int firstLeadLevel() { return instanceTemplate == PAILAKA_TEMPLATE ? PAILAKA_MIN_LEVEL : leadLevel; }
		int lastLeadLevel() { return instanceTemplate == PAILAKA_TEMPLATE ? PAILAKA_MAX_LEVEL : leadLevel; }
		int companionLevel(int slot) { return (instanceTemplate == CRYSTAL_CAVERNS_TEMPLATE ? 82 : 80) - slot % 5; }
		int minParty() { return instanceTemplate == CRYSTAL_CAVERNS_TEMPLATE ? 2 : 1; }
		int maxParty() { return instanceTemplate == PAILAKA_TEMPLATE ? 1 : 9; }
		String metricPrefix()
		{
			return switch (instanceTemplate)
			{
				case PAILAKA_TEMPLATE -> "nativePailakaKey";
				case CRYSTAL_CAVERNS_TEMPLATE -> "nativeCrystalKey";
				default -> encounter.startsWith("pagan-") ? "nativePaganKey" : "nativeMonasteryKey";
			};
		}

		public boolean permitsPlayers(List<AcademyScenarioSpec.Actor> players)
		{
			if (players.size() < minParty() || players.size() > maxParty()) { return false; }
			return switch (instanceTemplate)
			{
				case PAILAKA_TEMPLATE -> players.getFirst().level() >= PAILAKA_MIN_LEVEL && players.getFirst().level() <= PAILAKA_MAX_LEVEL;
				case CRYSTAL_CAVERNS_TEMPLATE -> players.stream().allMatch(member -> member.level() >= CRYSTAL_MIN_LEVEL);
				default -> true;
			};
		}

		boolean owns(Skill rank, int source)
		{
			if (rank == null || source != item || rank != rank() || rank.getTargetType() != TargetType.UNLOCKABLE
				|| rank.getItemConsumeId() != item || rank.getItemConsumeCount() != 1
				|| !(ItemData.getInstance().getTemplate(item) instanceof EtcItem key) || !"ItemSkills".equals(key.getHandlerName())
				|| !key.hasSkills() || key.getSkills().length != 1) { return false; }
			return java.util.Arrays.stream(key.getSkills()).anyMatch(holder -> holder != null && holder.getSkill() == rank)
				&& AcademyMechanics.bindings(rank).stream().anyMatch(binding -> binding.handler().equals("OpenDoor"));
		}

		public List<Location> formation(int party)
		{
			final var points = new ArrayList<Location>(party + 1);
			points.add(at(0, 0));
			for (int member = 1; member < party; member++)
			{ points.add(at(-48 - (member - 1) / 3 * 24, (member % 3 - 1) * 20)); }
			points.add(at(passageDistance + 24, 0));
			return List.copyOf(points);
		}

		private Location at(int forward, int sideways)
		{
			final int px = x + forward * dx + sideways * dy;
			final int py = y + forward * dy + sideways * dx;
			final var geo = GeoEngine.getInstance();
			final int height = geo.getHeight(px, py, z);
			if (!geo.hasGeo(px, py) || Math.abs(height - z) > 96)
			{ throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_GROUND:" + encounter + ":" + px + "/" + py + "/" + height); }
			return new Location(px, py, height);
		}

		boolean crossed(Location position, Location passage)
		{ return (position.getX() - passage.getX()) * dx + (position.getY() - passage.getY()) * dy >= -20; }
	}

	static final List<Gate> GATES = List.of(
		new Gate("pagan-anteroom-key", 8273, 2235, List.of(19160003), 22140, 78, 79, -14628, -39817, -10725, 1, 0, 130, 0),
		new Gate("pagan-chapel-key", 8274, 2236, List.of(19160010, 19160011), 22176, 78, 79, -16368, -44048, -10725, 0, -1, 245, 0),
		new Gate("pagan-darkness-key", 8275, 2237, List.of(19160012), 22155, 78, 79, -14566, -52484, -10974, 1, 0, 130, 0));
	static final List<Gate> MONASTERY = List.of(
		new Gate("monastery-secret-key", 15690, 9076, List.of(23150002), 22794, 84, 85, 114880, -71417, -548, 0, -1, 112, 0),
		new Gate("monastery-splendor-key", 8056, 2238, List.of(23150003, 23150004), 22800, 84, 85, 112800, -78120, 56, 0, 1, 104, 0));
	static final Gate PAILAKA = new Gate("pailaka-devils-key", 13150, 2607, List.of(22110103), 18623, 61, 64,
		85614, -219265, -3784, 1, 0, 120, PAILAKA_TEMPLATE);
	static final List<Gate> CRYSTAL = List.of(
		new Gate("crystal-blue-key", 9698, 2366, List.of(24220020), 22281, 82, 81, 144288, 148957, -12144, 0, -1, 108, CRYSTAL_CAVERNS_TEMPLATE),
		new Gate("crystal-red-key", 9699, 2367, List.of(24220022), 22305, 82, 81, 144288, 151620, -12144, 0, 1, 112, CRYSTAL_CAVERNS_TEMPLATE));

	private AcademyPaganKeys068() { }

	public static Gate gate(String encounter)
	{
		if (PAILAKA.encounter().equals(encounter)) { return PAILAKA; }
		return java.util.stream.Stream.of(GATES, MONASTERY, CRYSTAL).flatMap(List::stream)
			.filter(gate -> gate.encounter().equals(encounter)).findFirst().orElse(null);
	}

	public static boolean roster(Gate gate, List<AcademyScenarioSpec.Npc> npcs)
	{
		return npcs.size() == 1 && npcs.getFirst().id() == gate.enemy() && npcs.getFirst().level() == gate.enemyLevel();
	}

	public static boolean admits(Gate gate, Door door, int instance)
	{
		return door != null && instance > 0 && door.getInstanceId() == instance && door.getId() == gate.firstDoor()
			&& door.isSpawned() && door.isTargetable() && door.checkCollision() && !door.isOpen()
			&& door != DoorData.getInstance().getDoor(door.getId());
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Gate gate, Skill rank, int itemId,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var door = scene.lessonDoor();
		final var enemy = scene.monsters().getFirst();
		if (!AcademyEffectTrace.privateOwner(actor) || !admits(gate, door, scene.instanceId()) || !gate.owns(rank, itemId)
			|| !roster(gate, recipe.setup().npcs()) || !gate.permitsPlayers(recipe.setup().left()) || enemy.getId() != gate.enemy())
		{ throw new AcademyActors.Unsupported("EXACT_NAMED_DOOR_KEY_ROUTE"); }
		if (gate.instanceTemplate() > 0)
		{
			final var world = InstanceManager.getInstance().getPlayerWorld(actor);
			if (world == null || world.getInstanceId() != scene.instanceId() || world.getTemplateId() != gate.instanceTemplate())
			{ throw new AcademyActors.Unsupported("EXACT_NAMED_DOOR_KEY_INSTANCE"); }
		}
		final var item = actor.getInventory().getItemByItemId(itemId);
		if (item == null || item.getCount() != 1) { throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_STOCK"); }
		PlayerNativeWork.run(actor, List.of(door), "ACADEMY_PAGAN_TARGET", () -> actor.setTarget(door));
		if (!rank.checkCondition(actor, door, false, false)) { throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_TARGET"); }
		final String context = AcademyTactics.itemComponentKey(actor, door, rank, itemId);
		if (context.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_CONTEXT"); }
		final var geo = GeoEngine.getInstance();
		final var passage = gate.at(gate.passageDistance(), 0);
		if (!DoorData.getInstance().checkIfDoorsBetween(actor.getLocation(), passage, scene.instanceId())
			|| geo.canMoveToTarget(actor.getX(), actor.getY(), actor.getZ(), passage.getX(), passage.getY(), passage.getZ(), scene.instanceId()))
		{ throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_CLOSED_PATH"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var opening = new AcademyCampaign.Opening(context, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(actor, actor, door);
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, door, rank, Set.of(actor, door), (from, target) ->
			from.getInstanceId() == scene.instanceId() && from.calculateDistance2D(target) <= 240))
		{
			final boolean[] issued = { false };
			PlayerNativeWork.run(actor, List.of(door), "ACADEMY_PAGAN_KEY", () ->
			{
				if (actor.getTarget() == door) { issued[0] = UseItem.useOwnedAcademy(actor, item); }
			});
			while (issued[0] && !trace.primaryCastFinished() && System.nanoTime() < deadline) { AcademyNpcScenario068.pause(cancelled); }
			if (!trace.primaryCastFinished() || actor.getInventory().getInventoryItemCount(itemId, -1) != 0 || !door.isOpen())
			{ throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_CAST:" + issued[0]); }
			atoms.addAll(trace.atoms());
		}
		final int ordinal = AcademyMechanics.bindings(rank).stream().filter(binding -> binding.handler().equals("OpenDoor"))
			.findFirst().orElseThrow().ordinal();
		final var instance = InstanceManager.getInstance().getInstance(scene.instanceId());
		if (instance == null || gate.doors().stream().anyMatch(id ->
		{
			final var copy = instance.getDoor(id);
			return copy == null || !copy.isOpen() || copy == DoorData.getInstance().getDoor(id);
		})) { throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_DOOR_GROUP"); }
		atoms.add(AcademyDoorUnlock068.atom(actor, door, rank, ordinal, "TRIAL", "DOOR_UNLOCK", 1));
		for (var member : scene.left())
		{
			if (DoorData.getInstance().checkIfDoorsBetween(member.getLocation(), passage, scene.instanceId())
				|| !geo.canMoveToTarget(member.getX(), member.getY(), member.getZ(), passage.getX(), passage.getY(), passage.getZ(), scene.instanceId()))
			{ throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_OPEN_PATH:" + member.getLocation() + "/" + passage); }
			PlayerNativeWork.run(member, List.of(door, enemy), "ACADEMY_PAGAN_KEY_PASSAGE", () ->
			{
				member.setRunning();
				member.getAI().setIntention(Intention.MOVE_TO, passage);
			});
		}
		final long moveUntil = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
		while (scene.left().stream().anyMatch(member -> !gate.crossed(member.getLocation(), passage)) && System.nanoTime() < moveUntil)
		{ AcademyNpcScenario068.pause(cancelled); }
		final int crossed = (int) scene.left().stream().filter(member -> gate.crossed(member.getLocation(), passage)).count();
		if (crossed != scene.left().size()) { throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_PASSAGE:" + crossed); }
		final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, enemy, deadline, cancelled);
		if (hit == null || hit.hp() <= 0) { throw new AcademyActors.Unsupported("EXACT_PAGAN_KEY_COMBAT"); }
		atoms.add(AcademyDoorUnlock068.atom(actor, door, rank, ordinal, "INSTANT", "DOOR_PASSED_MEMBERS", crossed));
		atoms.add(AcademyDoorUnlock068.atom(actor, door, rank, ordinal, "INSTANT", "AFTER_DOOR_COMBAT_HP", hit.hp()));
		final String metric = gate.metricPrefix();
		metrics.put(metric + "Item", (double) itemId);
		metrics.put(metric + "Door", (double) door.getId());
		metrics.put(metric + "DoorsOpened", (double) gate.doors().size());
		metrics.put(metric + "Debit", 1d);
		metrics.put(metric + "Crossed", (double) crossed);
		metrics.put(metric + "Combat", hit.hp());
		if (gate.instanceTemplate() > 0) { metrics.put(metric + "InstanceTemplate", (double) gate.instanceTemplate()); }
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(member -> !member.isAlikeDead()).count(),
			enemy.isAlikeDead() ? 0 : 1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics, opening, atoms, Map.of());
	}
}
