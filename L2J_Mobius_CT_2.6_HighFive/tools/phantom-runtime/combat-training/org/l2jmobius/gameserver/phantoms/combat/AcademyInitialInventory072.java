package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Observe a settled inventory transaction in the same native cast as its other effects. */
final class AcademyInitialInventory072
{
	static final String SCHEMA = "ACADEMY_INITIAL_TRANSIENT_INVENTORY/1";
	private static final String PROPERTY = "phantom.academy.transientInventory";

	enum Transaction
	{
		CONVERSION("ConvertItem", "WEAPON_REPLACED"),
		SWEEP("Sweeper", "CLAIM_SETTLED"),
		EMPTY_SWEEP("Sweeper", "CLAIM_WITHOUT_STOCK_PAYLOAD");

		final String handler;
		final String operation;

		Transaction(String handler, String operation)
		{
			this.handler = handler;
			this.operation = operation;
		}

		boolean witnesses(Atom atom)
		{
			return atom.ordinal() >= 0 && atom.scope().equals("GENERAL") && atom.handler().equals(handler)
				&& atom.phase().equals("SETTLED") && atom.operation().equals(operation) && atom.before() == 0 && atom.after() == 1;
		}

		boolean sweep() { return this != CONVERSION; }
	}

	static boolean enabled()
	{
		return Boolean.getBoolean(PROPERTY) && AcademyActors.transientInventoryRequested();
	}

	static Transaction transaction(AcademyCampaign.Recipe recipe, Skill skill)
	{
		if (!enabled() || skill == null || !skill.isActive() || skill.isGMSkill() || skill.isSimultaneousCast()
			|| skill.isChanneling() || skill.isToggle() || recipe.setup() == null || !AcademyInitialComposition072.ordinaryScene(recipe.setup())
			|| !recipe.setup().right().isEmpty() || recipe.setup().npcs().isEmpty()) { return null; }
		final var bindings = AcademyMechanics.bindings(skill);
		for (var transaction : List.of(Transaction.CONVERSION, Transaction.SWEEP))
		{
			if (bindings.stream().filter(binding -> binding.scope() == EffectScope.GENERAL && binding.handler().equals(transaction.handler)).count() != 1
				|| bindings.stream().anyMatch(binding -> !binding.researchable() && !binding.handler().equals(transaction.handler))) { continue; }
			if (transaction == Transaction.CONVERSION && skill.getTargetType() == TargetType.SELF) { return transaction; }
			if (transaction == Transaction.SWEEP && AcademyScenario066.target(skill) == AcademyScenario066.Target.DEAD_ENEMY)
			{
				final var templates = recipe.setup().npcs().stream().map(npc -> NpcData.getInstance().getTemplate(npc.id())).toList();
				if (templates.stream().anyMatch(template -> template == null || !template.isType("Monster"))) { return null; }
				final long withSpoil = templates.stream().filter(template -> template.getSpoilList() != null
					&& !template.getSpoilList().isEmpty()).count();
				return withSpoil == 0 ? Transaction.EMPTY_SWEEP : withSpoil == templates.size() ? transaction : null;
			}
		}
		return null;
	}

	record OpeningWeapon(Item item, int replacement, int enchant, byte element, int attribute)
	{
		static OpeningWeapon capture(Player player)
		{
			final var item = player.getActiveWeaponInstance();
			final var template = player.getActiveWeaponItem();
			if (item == null || template == null || template.getChangeWeaponId() <= 0 || item.isAugmented()
				|| player.isEnchanting() || item.getOwnerId() != player.getObjectId() || item.getCount() != 1) { return null; }
			final var elements = item.getElementals();
			final var first = elements == null || elements.length == 0 ? null : elements[0];
			return new OpeningWeapon(item, template.getChangeWeaponId(), item.getEnchantLevel(),
				first == null ? (byte) -1 : first.getElement(), first == null ? 0 : first.getValue());
		}

		boolean settled(Player player)
		{
			final var after = player.getActiveWeaponInstance();
			if (after == null || after == item || after.getId() != replacement || after.getOwnerId() != player.getObjectId()
				|| after.getCount() != 1 || after.getEnchantLevel() != enchant || player.getInventory().getItems().contains(item)) { return false; }
			final var actual = element < 0 ? null : after.getElemental(element);
			final var elements = after.getElementals();
			return element < 0 ? elements == null || elements.length == 0 : actual != null && actual.getValue() == attribute;
		}
	}

	record SweepClaim(Monster corpse, List<Player> recipients, Map<Integer, Long> before)
	{
		static SweepClaim capture(Monster corpse, List<Player> recipients, Transaction transaction)
		{
			final var player = recipients.getFirst();
			if (!corpse.isDead() || !corpse.isSpoiled() || !corpse.checkSpoilOwner(player, false)) { return null; }
			final var counts = new TreeMap<Integer, Long>();
			corpse.getSpoilLootItems().forEach(item -> counts.putIfAbsent(item.getId(), count(recipients, item.getId())));
			final var templateSpoils = corpse.getTemplate().getSpoilList();
			final boolean bounded = transaction == Transaction.EMPTY_SWEEP ? (templateSpoils == null || templateSpoils.isEmpty())
				&& counts.isEmpty() : corpse.isSweepActive() && !counts.isEmpty();
			return bounded ? new SweepClaim(corpse, List.copyOf(recipients), Map.copyOf(counts)) : null;
		}

		boolean settled()
		{
			return corpse.getSpoilLootItems().isEmpty() && (!before.isEmpty() || World.getInstance().findObject(corpse.getObjectId()) != corpse)
				&& before.entrySet().stream().allMatch(entry -> count(recipients, entry.getKey()) > entry.getValue());
		}
	}

	private static long count(List<Player> recipients, int id)
	{
		return recipients.stream().mapToLong(player -> player.getInventory().getInventoryItemCount(id, -1)).sum();
	}

	static boolean prepareSweep(Player player, Monster monster, long end, BooleanSupplier cancelled) throws InterruptedException
	{
		if (!PlayerNativeWork.transientInventory(player) || monster.isDead() || monster.isSpoiled() || monster.isSweepActive()) { return false; }
		final var spoil = AcademyTactics.trainingSkills(player).stream().filter(AcademyInitialRoll072::stockSpoil)
			.filter(rank -> rank.getTargetType() == TargetType.ONE && rank.checkCondition(player, monster, false, false))
			.findFirst().orElse(null);
		if (spoil == null) { return false; }
		final boolean[] started = { false };
		monster.disableCoreAI(true);
		PlayerNativeWork.run(player, List.of(monster), "ACADEMY_TRANSIENT_INVENTORY_SPOIL", () ->
		{
			player.setTarget(monster);
			started[0] = player.useMagic(spoil, false, false);
		});
		if (!started[0]) { return false; }
		final long castDeadline = Math.min(end, System.nanoTime() + TimeUnit.SECONDS.toNanos(6));
		while (player.isCastingNow() && System.nanoTime() < castDeadline)
		{
			if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy inventory preparation cancelled"); }
			Thread.sleep(20);
		}
		if (player.isCastingNow() || monster.getSpoilerObjectId() != player.getObjectId()) { return false; }
		while (!monster.isDead() && System.nanoTime() < end)
		{
			if (AcademyRaidReinforcement068.hitThatDamages(player, monster, end, cancelled) == null) { return false; }
		}
		return monster.isDead() && monster.isSpoiled() && monster.checkSpoilOwner(player, false);
	}

	private AcademyInitialInventory072() { }
}
