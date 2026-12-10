package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.player.MountType;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** One native mounted approach and dismount before ordinary ground combat. */
final class AcademyGroundMount068
{
	static final String ENCOUNTER = "ground-mount";
	static final int SECONDS = 16;

	private AcademyGroundMount068() { }

	static boolean control(int item)
	{
		final var pet = PetDataTable.getInstance().getPetDataByItemId(item);
		if (pet == null || AcademyPetCall068.rank(item) == null
			|| !org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066.unavailableStockItemSource(item).isEmpty()) { return false; }
		final var type = MountType.findByNpcId(pet.getNpcId());
		return type == MountType.STRIDER || type == MountType.WOLF;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, int item,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var enemy = scene.monsters().getFirst();
		final var skill = AcademyTactics.trainingSkill(actor, 3);
		final var weapon = actor.getActiveWeaponInstance();
		final var shield = actor.getSecondaryWeaponInstance();
		if (!AcademyEffectTrace.privateOwner(actor) || !control(item) || actor.isMounted() || actor.isFlying() || skill == null
			|| weapon == null || !(actor.getSummon() instanceof Pet pet) || !pet.isMountable()
			|| pet.getControlItem().getId() != item || skill.blockedByStockEquipment(actor))
		{ throw new AcademyActors.Unsupported("EXACT_GROUND_MOUNT_SOURCE"); }
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final var metrics = AcademyNpcScenario068.identity(enemy, actor, enemy);
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final double unmounted = actor.getRunSpeed();
		try
		{
			PlayerNativeWork.run(actor, List.of(pet), "ACADEMY_GROUND_MOUNT", () -> actor.mountPlayer(pet));
			if (!actor.isMounted() || actor.isFlying() || actor.getMountNpcId() != pet.getId()
				|| actor.hasSummon() || actor.getActiveWeaponInstance() != null || !skill.blockedByStockEquipment(actor))
			{ throw new AcademyActors.Unsupported("EXACT_GROUND_MOUNT_ADMISSION"); }
			metrics.put("nativeMountedSpeed", actor.getRunSpeed());
			metrics.put("nativeUnriddenSpeed", unmounted);
			metrics.put("nativeMountedFeed", (double) actor.getCurrentFeed());
			metrics.put("nativeMountedHostileSkillBlocked", 1d);
			final var from = new Location(actor);
			final var approach = new Location((from.getX() + enemy.getX()) / 2, (from.getY() + enemy.getY()) / 2, from.getZ());
			if (!AcademyActions.arenaPath(actor, approach)) { throw new AcademyActors.Unsupported("EXACT_GROUND_MOUNT_ROUTE"); }
			PlayerNativeWork.run(actor, List.of(enemy), "ACADEMY_MOUNTED_APPROACH",
				() -> actor.getAI().setIntention(Intention.MOVE_TO, approach));
			final long moveDeadline = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
			while (actor.calculateDistance2D(approach) > 10 && System.nanoTime() < moveDeadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			actor.stopMove(null);
			final double travelled = actor.calculateDistance2D(from);
			metrics.put("nativeMountedTravel", travelled);
			if (!actor.isMounted() || travelled < 40)
			{
				metrics.put("nativeMountedMovementDisabled", actor.isMovementDisabled() ? 1d : 0d);
				metrics.put("nativeMountedDestinationDistance", actor.calculateDistance2D(approach));
				return new AcademyCampaign.Result("UNSUPPORTED_EXACT_GROUND_MOUNT_MOVEMENT", List.of(), 0, 0,
					TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics);
			}
		}
		finally
		{
			if (actor.isMounted()) { PlayerNativeWork.run(actor, "ACADEMY_GROUND_DISMOUNT", () -> actor.mountPlayer(null)); }
			actor.stopFeed();
		}
		if (actor.isMounted()) { throw new AcademyActors.Unsupported("EXACT_GROUND_DISMOUNT"); }
		PlayerNativeWork.run(actor, "ACADEMY_GROUND_MOUNT_REEQUIP", () ->
		{
			actor.getInventory().equipItem(weapon);
			if (shield != null) { actor.getInventory().equipItem(shield); }
		});
		if (actor.getActiveWeaponInstance() != weapon || skill.blockedByStockEquipment(actor))
		{ throw new AcademyActors.Unsupported("EXACT_GROUND_MOUNT_REEQUIP"); }
		enemy.disableCoreAI(false);
		final var hit = AcademyRaidReinforcement068.hitThatDamages(actor, enemy, deadline, cancelled);
		if (hit == null) { throw new AcademyActors.Unsupported("EXACT_GROUND_MOUNT_FOLLOWUP"); }
		metrics.put("nativeDismountedDamage", hit.hp());
		final var atom = new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
			enemy.getObjectId(), actor.getInstanceId(), 0, 0, -1, "INTRINSIC", "Mount", "OBSERVE", "DISMOUNTED_HP", 0, hit.hp());
		return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), scene.monsters().size(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
			new AcademyCampaign.Opening("", initial, 0, -1, false, false), List.of(atom), Map.of());
	}
}
