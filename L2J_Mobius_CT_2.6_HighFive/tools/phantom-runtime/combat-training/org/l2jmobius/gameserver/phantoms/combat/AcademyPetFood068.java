package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** A pet food rank is an item-handler parameter, never a cast from the owner's skillbook. */
final class AcademyPetFood068
{
	static Skill foodRank(int itemId)
	{
		if (!(ItemData.getInstance().getTemplate(itemId) instanceof EtcItem item) || !"PetFood".equals(item.getHandlerName())
			|| !item.hasSkills() || item.getSkills().length != 1) { return null; }
		final var holder = item.getSkills()[0];
		final var skill = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
		return skill != null && skill.isActive() && !skill.isGMSkill() && skill.getFeed() > 0 ? skill : null;
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Skill action, AcademyKnowledge knowledge,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var meal = recipe.setup().petMeal();
		final var actor = scene.left().getFirst();
		if (!(actor.getSummon() instanceof Pet pet) || !scene.contains(pet) || pet.getOwner() != actor || pet.isAlikeDead()
			|| pet.getControlItem() == null || pet.getControlItem().getId() != meal.pet().id() || pet.getLevel() != meal.pet().rank()
			|| meal.initialFed() > pet.getMaxFed())
		{ throw new AcademyActors.Unsupported("EXACT_PET_MEAL_RECIPIENT"); }
		if (meal.item() == 0 && (action != null || meal.initialFed() == 0))
		{ throw new AcademyActors.Unsupported("EXACT_PET_MEAL_ACTION"); }

		AcademyScenario066.checkStop(cancelled);
		final long start = System.nanoTime();
		// The periodic hunger task is stopped for this short exact scene. Stock item use is measured synchronously below.
		pet.stopFeed();
		pet.setCurrentFed(meal.initialFed());
		final int before = pet.getCurrentFed();
		final boolean hungry = pet.isHungry();
		final double attackSpeed = pet.getPAtkSpd();
		final int castSpeed = pet.getMAtkSpd();
		final var enemies = scene.right().isEmpty() ? scene.monsters() : scene.right();
		final String digest = action == null ? "" : AcademyNativeEpisode.initialDigest(scene.left(), enemies, recipe.setup());
		String key = "";
		long stockBefore = 0;
		long stockAfter = 0;
		if (meal.item() > 0)
		{
			final var rank = foodRank(meal.item());
			if (rank == null || action != null && action != rank || !pet.canEatFoodId(meal.item()) || !hungry)
			{ throw new AcademyActors.Unsupported("EXACT_PET_MEAL_PROVIDER"); }
			final var food = prepareFood(pet, meal.item());
			final var handler = ItemHandler.getInstance().getHandler(food.getEtcItem());
			if (handler == null || !food.getTemplate().checkCondition(pet, pet, false))
			{ throw new AcademyActors.Unsupported("EXACT_PET_MEAL_ITEM_CONDITION"); }
			key = AcademyTactics.petFoodComponentKey(actor, pet, rank, food);
			if (key.isEmpty()) { throw new AcademyActors.Unsupported("EXACT_PET_MEAL_CONTEXT"); }
			stockBefore = pet.getInventory().getInventoryItemCount(meal.item(), -1);
			final boolean[] admitted = { false };
			PlayerNativeWork.run(actor, "ACADEMY_PET_MEAL", () -> admitted[0] = handler.onItemUse(pet, food, false));
			stockAfter = pet.getInventory().getInventoryItemCount(meal.item(), -1);
			final int expected = AcademyStockLocalTransition072.fedAfter(rank, before, pet.getMaxFed());
			if (!admitted[0] || stockBefore - stockAfter != 1 || pet.getCurrentFed() != expected || expected <= before)
			{ throw new AcademyActors.Unsupported("EXACT_PET_MEAL_NOT_OBSERVED"); }
		}
		final var evidence = AcademyNpcScenario068.identity(pet, actor, pet);
		evidence.put("petMealFedBefore", (double) before);
		evidence.put("petMealFedAfter", (double) pet.getCurrentFed());
		evidence.put("petMealMaxFed", (double) pet.getMaxFed());
		evidence.put("petMealAttackSpeedBefore", attackSpeed);
		evidence.put("petMealAttackSpeedAfter", pet.getPAtkSpd());
		evidence.put("petMealCastSpeedBefore", (double) castSpeed);
		evidence.put("petMealCastSpeedAfter", (double) pet.getMAtkSpd());
		evidence.put("petMealHungryBefore", hungry ? 1d : 0d);
		evidence.put("petMealHungryAfter", pet.isHungry() ? 1d : 0d);
		evidence.put("petMealConsumed", (double) (stockBefore - stockAfter));
		if (action != null)
		{
			final var opening = new AcademyCampaign.Opening(key, digest, action.getId(), -1, false, false);
			final var atoms = new ArrayList<AcademyEffectTrace.Atom>();
			atoms.add(atom(pet, action, "DEBIT", "ITEM_COUNT", stockBefore, stockAfter));
			atoms.add(atom(pet, action, "APPLY", "FEED", before, pet.getCurrentFed()));
			atoms.add(atom(pet, action, "APPLY", "ATTACK_SPEED", attackSpeed, pet.getPAtkSpd()));
			atoms.add(atom(pet, action, "APPLY", "CAST_SPEED", castSpeed, pet.getMAtkSpd()));
			return new AcademyCampaign.Result("MEASURED", List.of(), scene.left().size(), enemies.size(),
				TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), evidence, opening, atoms);
		}
		final var result = AcademyScenario066.measure(scene, recipe, null, AcademyScenario066.Target.ENEMY, 0, true, knowledge, cancelled);
		if (!result.outcome().equals("MEASURED")) { return result; }
		final Map<String, Double> metrics = new TreeMap<>(result.metrics());
		metrics.putAll(evidence);
		return new AcademyCampaign.Result(result.outcome(), result.actions(), result.leftSurvivors(), result.rightSurvivors(),
			result.elapsedMillis(), metrics, result.opening(), result.atoms(), result.recipients());
	}

	private static Item prepareFood(Pet pet, int id)
	{
		final var existing = pet.getInventory().getItemByItemId(id);
		if (existing != null) { return existing; }
		final Item[] added = { null };
		PlayerNativeWork.run(pet.getOwner(), "ACADEMY_PET_MEAL_STOCK", () ->
		{
			final var item = new Item(id) { @Override public void updateDatabase(boolean force) { } };
			item.setCount(1);
			added[0] = pet.getInventory().addItem(ItemProcessType.REWARD, item, pet.getOwner(), pet);
		});
		if (added[0] == null) { throw new AcademyActors.Unsupported("EXACT_PET_MEAL_STOCK"); }
		return added[0];
	}

	private static AcademyEffectTrace.Atom atom(Pet pet, Skill rank, String phase, String operation, double before, double after)
	{
		final var owner = pet.getOwner();
		return new AcademyEffectTrace.Atom(owner.getObjectId(), owner.getNativeWorkOwner().epoch(), pet.getObjectId(), pet.getObjectId(),
			pet.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "PetFood", phase, operation, before, after);
	}

	private AcademyPetFood068()
	{
	}
}
