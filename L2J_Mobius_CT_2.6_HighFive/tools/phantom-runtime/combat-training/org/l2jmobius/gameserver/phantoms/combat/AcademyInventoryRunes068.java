package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.InventoryRecoveryCharm;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Stat;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;
import org.l2jmobius.gameserver.phantoms.player.AcademyEquipment066;

/** Passive combat properties follow the owned inventory rune throughout the paired observation. */
final class AcademyInventoryRunes068
{
	private AcademyInventoryRunes068() { }

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill rank, int id,
		AcademyKnowledge knowledge, BooleanSupplier cancelled) throws InterruptedException
	{
		final var actor = scene.left().getFirst();
		final var gear = recipe.setup().left().getFirst().gear();
		final var rune = actor.getInventory().getItemByItemId(id);
		if (gear == null || gear.supplies().stream().noneMatch(supply -> supply.id() == id && supply.count() == 1)
			|| rune == null || rune.getOwnerId() != actor.getObjectId() || !rune.hasPassiveSkills() || rune.getCount() != 1
			|| actor.getKnownSkill(rank.getId()) != rank || !AcademyEffectTrace.privateOwner(actor))
		{ throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_NOT_PRESENT"); }
		final String key = AcademyTactics.itemComponentKey(actor, actor, rank, id);
		if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_CONTEXT"); }
		final List<? extends Creature> enemies = scene.right().isEmpty() ? scene.monsters() : scene.right();
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), enemies, recipe.setup()),
			rank.getId(), -1, false, false);
		final long start = System.nanoTime();
		final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
		final var metrics = AcademyNpcScenario068.identity(actor, actor, actor);
		if (knowledge != null)
		{
			knowledge.components(key).forEach(estimate ->
				metrics.put(AcademyAdaptivePlanner.consultedComponent(estimate.feature(), estimate.change()), 1d));
		}
		final var charm = InventoryRecoveryCharm.forItem(id);
		if (charm != null)
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy recovery charm cancelled"); }
			final var foe = enemies.getFirst();
			try (var trace = AcademyEffectTrace.open(actor.getNativeWorkOwner(), actor, actor, rank, Set.of(actor, foe),
				org.l2jmobius.gameserver.phantoms.player.AcademyActions::arenaPath))
			{
				PlayerNativeWork.run(actor, List.of(foe), "ACADEMY_RECOVERY_CHARM_CROSSING",
					() -> crossThreshold(actor, foe, charm));
				atoms.addAll(trace.atoms());
			}
			if (atoms.stream().noneMatch(atom -> atom.operation().contains("_CHILD_") && atom.after() > atom.before()))
			{ throw new AcademyActors.Unsupported("EXACT_RECOVERY_CHARM_NATIVE_HEAL"); }
			return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(member -> !member.isDead()).count(),
				(int) enemies.stream().filter(enemy -> !enemy.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
				metrics, opening, atoms, Map.of());
		}
		PlayerNativeWork.run(actor, "ACADEMY_INVENTORY_RUNE_PAIR", () ->
		{
			final var equipped = snapshot(actor);
			if (actor.getInventory().destroyItem(ItemProcessType.NONE, rune, 1, actor, null) == null
				|| actor.getInventory().getItemByItemId(id) != null || actor.getKnownSkill(rank.getId()) != null)
			{ throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_NOT_REMOVED"); }
			actor.refreshExpertisePenalty();
			final var absent = snapshot(actor);
			AcademyEquipment066.acquireInventoryRune(actor, id, rank);
			if (!snapshot(actor).equals(equipped))
			{ throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_REACQUIRE_CHANGED_STATS"); }
			final var binding = AcademyMechanics.bindings(rank).getFirst();
			equipped.forEach((name, value) ->
			{
				final double before = absent.get(name);
				if (value == before) { return; }
				atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
					actor.getObjectId(), actor.getInstanceId(), rank.getId(), rank.getLevel(), binding.ordinal(),
					binding.scope().name(), binding.handler(), "PAIRED", name, before, value));
			});
		});
		if (atoms.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_INVENTORY_RUNE_WITHOUT_COMBAT_EFFECT"); }
		strike(actor, enemies.getFirst(), start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds()), cancelled, metrics);
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(member -> !member.isDead()).count(),
			(int) enemies.stream().filter(enemy -> !enemy.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}

	private static void crossThreshold(Player actor, Creature foe, InventoryRecoveryCharm charm)
	{
		final boolean hp = charm == InventoryRecoveryCharm.LIFE;
		final double boundary = charm.boundary(hp ? actor.getMaxHp() : actor.getMaxMp());
		final var inventory = actor.getInventory();
		if (hp)
		{
			actor.setCurrentCp(0);
			actor.setCurrentHp(boundary + 8);
			actor.reduceCurrentHp(8, foe, null);
		}
		else
		{
			actor.setCurrentMp(boundary + 8);
			actor.reduceCurrentMp(8);
		}
		if ((hp ? actor.getCurrentHp() : actor.getCurrentMp()) != boundary
			|| inventory.getInventoryItemCount(charm.itemId(), -1) != 1)
		{ throw new AcademyActors.Unsupported("EXACT_RECOVERY_CHARM_BOUNDARY_CONTROL"); }
		if (hp) { actor.reduceCurrentHp(4, foe, null); }
		else { actor.reduceCurrentMp(4); }
		if (inventory.getInventoryItemCount(charm.itemId(), -1) != 0)
		{ throw new AcademyActors.Unsupported("EXACT_RECOVERY_CHARM_NOT_SPENT"); }

		if (hp)
		{
			actor.setCurrentHp(boundary + 8);
			actor.reduceCurrentHp(12, foe, null);
		}
		else
		{
			actor.setCurrentMp(boundary + 8);
			actor.reduceCurrentMp(12);
		}
		if ((hp ? actor.getCurrentHp() : actor.getCurrentMp()) != boundary - 4)
		{ throw new AcademyActors.Unsupported("EXACT_RECOVERY_CHARM_EXHAUSTED_CONTROL"); }
	}

	private static Map<String, Double> snapshot(Player actor)
	{
		final var values = new TreeMap<String, Double>();
		values.put("EXPERTISE_BONUS", (double) actor.getExpertisePenaltyBonus());
		values.put("WEAPON_GRADE_PENALTY", (double) actor.getExpertiseWeaponPenalty());
		values.put("ARMOR_GRADE_PENALTY", (double) actor.getExpertiseArmorPenalty());
		values.put("POWER_ATTACK", actor.getPAtk(null));
		values.put("POWER_ATTACK_SPEED", (double) actor.getPAtkSpd());
		values.put("POWER_DEFENCE", actor.getPDef(null));
		values.put("MAX_HP", (double) actor.getMaxHp());
		values.put("P_REUSE", actor.calcStat(Stat.P_REUSE, 1, null, null));
		values.put("MAGIC_REUSE_RATE", actor.calcStat(Stat.MAGIC_REUSE_RATE, 1, null, null));
		values.put("REFLECT_DAMAGE_PERCENT", actor.calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null));
		values.put("WEIGHT_LIMIT", (double) actor.getMaxLoad());
		return values;
	}

	private static void strike(Player actor, Creature target, long deadline, BooleanSupplier cancelled, Map<String, Double> metrics)
		throws InterruptedException
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy inventory rune cancelled"); }
		final double reach = actor.getPhysicalAttackRange() + actor.getCollisionRadius() + target.getTemplate().getCollisionRadius();
		if (actor.calculateDistance3D(target) > reach || !target.isAutoAttackable(actor)) { return; }
		try (var receipt = AcademyImpact.open(actor.getNativeWorkOwner(), actor, target, null))
		{
			PlayerNativeWork.run(actor, List.of(target), "ACADEMY_INVENTORY_RUNE_STRIKE", () -> actor.doAttack(target));
			while (receipt.settlement() == null && actor.isAttackingNow() && System.nanoTime() < deadline)
			{ AcademyNpcScenario068.pause(cancelled); }
			if (receipt.settlement() != null)
			{
				metrics.put("nativeRuneStrikeObserved", 1d);
				metrics.put("nativeRuneStrikeHp", receipt.settlement().hp());
			}
		}
	}
}
