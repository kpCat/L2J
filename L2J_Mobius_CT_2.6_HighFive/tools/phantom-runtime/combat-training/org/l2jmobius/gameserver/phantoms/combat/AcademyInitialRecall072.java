package org.l2jmobius.gameserver.phantoms.combat;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipe;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Recipient;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Observe the stock fixed-destination pet command within one DB-free world. */
final class AcademyInitialRecall072
{
	private record Bound(AbstractEffect effect, Location destination) { }
	private record Departure(Creature entity, Player owner, long epoch, Location location) { }

	static boolean supports(Objective objective, Recipe recipe, Skill skill)
	{
		return objective.itemId() == 0 && objective.linkedSource().startsWith("p") && objective.selector().isEmpty()
			&& AcademyInitialComposition072.ordinaryScene(recipe.setup()) && recipe.setup().right().isEmpty()
			&& bound(skill) != null;
	}

	private static Bound bound(Skill skill)
	{
		if (skill == null || !skill.isActive() || skill.isGMSkill()
			|| skill.getTargetType() != TargetType.OWNER_PET && skill.getTargetType() != TargetType.PARTY
			|| !skill.hasEffects(EffectScope.GENERAL) || skill.getEffects(EffectScope.GENERAL).size() != 1) { return null; }
		final var effect = skill.getEffects(EffectScope.GENERAL).getFirst();
		if (!effect.isInstant() || effect.getClass() != EffectHandler.getInstance().getHandler("Teleport")
			|| !effect.getClass().getName().equals("handlers.skill.effects.Teleport")) { return null; }
		try
		{
			final Field field = effect.getClass().getDeclaredField("_loc");
			return field.trySetAccessible() && field.get(effect) instanceof Location position && position.getInstanceId() == 0
				? new Bound(effect, new Location(position.getX(), position.getY(), position.getZ(), position.getHeading(), position.getInstanceId())) : null;
		}
		catch (ReflectiveOperationException | SecurityException unavailable) { return null; }
	}

	static Result measure(AcademyActors scene, Recipe recipe, Skill skill, int control, BooleanSupplier cancelled) throws InterruptedException
	{
		final var owner = scene.left().getFirst();
		final var bound = bound(skill);
		if (scene.instanceId() <= 0 || bound == null || !(owner.getSummon() instanceof Pet pet)
			|| !scene.contains(pet) || !AcademyTactics.legalLinkedRank(owner, pet, skill)
			|| pet.getControlItem().getId() != control)
		{ throw new AcademyActors.Unsupported("EXACT_RECALL_PET"); }
		final var targets = skill.getTargetList(pet, false, owner);
		final var departures = new ArrayList<Departure>();
		final var recipients = new TreeMap<Integer, Recipient>();
		for (var target : targets)
		{
			if (!(target instanceof Creature entity) || !scene.contains(entity) || entity.isAlikeDead() || entity.isTeleporting()
				|| entity != pet && (!(entity instanceof Player player) || !scene.left().contains(player)))
			{ throw new AcademyActors.Unsupported("EXACT_RECALL_RECIPIENT"); }
			final Player controller = entity == pet ? owner : entity.asPlayer();
			if (!AcademyEffectTrace.privateOwner(controller) || controller.getKrateiArena() != null || controller.getUCState() != Player.UC_STATE_NONE)
			{ throw new AcademyActors.Unsupported("EXACT_RECALL_RECIPIENT_OWNER"); }
			departures.add(new Departure(entity, controller, controller.getNativeWorkOwner().epoch(), new Location(entity)));
			if (entity != pet && entity != owner) { recipients.put(entity.getObjectId(), Recipient.SECONDARY_ALLY); }
		}
		if (departures.isEmpty() || !departures.stream().map(Departure::entity).distinct().toList().equals(targets))
		{ throw new AcademyActors.Unsupported("EXACT_RECALL_TARGET_LIST"); }
		final String key = AcademyTactics.componentKey(owner, pet, owner, skill);
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_RECALL_CONTEXT"); }
		final String initial = AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup());
		final var metrics = AcademyNpcScenario068.identity(pet, owner, owner);
		final int instance = scene.instanceId(), ordinal = AcademyMechanics.ordinalOf(skill, EffectScope.GENERAL, bound.effect());
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final boolean[] issued = { false };
		PlayerNativeWork.run(owner, departures.stream().map(Departure::entity).toList(), "ACADEMY_FIXED_RECALL", () ->
		{
			owner.setTarget(owner);
			pet.setTarget(owner);
			if (skill.checkCondition(pet, owner, false, false)) { issued[0] = pet.useMagic(skill, false, false); }
		});
		if (!issued[0]) { throw new AcademyActors.Unsupported("EXACT_RECALL_DISPATCH"); }
		final var arrivals = new TreeMap<Integer, AcademyEffectTrace.Atom>();
		final var destination = bound.destination();
		while (System.nanoTime() < deadline && arrivals.size() < departures.size())
		{
			for (var member : departures)
			{
				final var entity = member.entity();
				if (arrivals.containsKey(entity.getObjectId()) || entity.getInstanceId() != destination.getInstanceId()
					|| Math.abs(entity.getX() - destination.getX()) > PlayerConfig.MAX_OFFSET_ON_TELEPORT
					|| Math.abs(entity.getY() - destination.getY()) > PlayerConfig.MAX_OFFSET_ON_TELEPORT
					|| member.location().getInstanceId() != instance || member.owner().getNativeWorkOwner() == null
					|| member.owner().getNativeWorkOwner().epoch() != member.epoch()) { continue; }
				if (entity instanceof Player player && player.isTeleporting())
				{ PlayerNativeWork.run(player, "ACADEMY_FIXED_RECALL_ARRIVAL", player::onTeleported); }
				if (!entity.isTeleporting() && entity.isSpawned())
				{
					arrivals.put(entity.getObjectId(), new AcademyEffectTrace.Atom(owner.getObjectId(),
						owner.getNativeWorkOwner().epoch(), pet.getObjectId(), entity.getObjectId(), instance, skill.getId(),
						skill.getLevel(), ordinal, "GENERAL", "Teleport", "INSTANT", "FIXED_RECALL_ARRIVAL", 0, 1));
				}
			}
			if (arrivals.size() < departures.size()) { AcademyNpcScenario068.pause(cancelled); }
		}
		if (arrivals.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_RECALL_WITHOUT_ARRIVAL"); }
		return new Result("MEASURED", List.of(), scene.left().size(), scene.monsters().size(),
			TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), metrics,
			new AcademyCampaign.Opening(key, initial, skill.getId(), -1, false, false), List.copyOf(arrivals.values()), Map.copyOf(recipients));
	}

	private AcademyInitialRecall072() { }
}
