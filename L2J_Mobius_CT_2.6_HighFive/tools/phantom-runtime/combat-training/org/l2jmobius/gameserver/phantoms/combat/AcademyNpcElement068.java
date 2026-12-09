package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.AcademyImpact;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActions;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** An annotation in the NPC book points at stats loaded from the template into the native attack. */
final class AcademyNpcElement068
{
	static final int WEAPON = 6364;
	static final int ARMOR = 6379;
	private static final int[] STONES = { 9546, 9547, 9549, 9548, 9551, 9550 };

	private AcademyNpcElement068() { }

	static boolean annotation(Skill skill)
	{
		if (!skill.isPassive() || skill.isGMSkill() || skill.isPvPOnly() || element(skill) < 0
			|| !skill.getStatFunctionTemplates().isEmpty()) { return false; }
		final var bindings = AcademyMechanics.bindings(skill);
		return bindings.size() == 1 && bindings.getFirst().handler().equals("Intrinsic")
			&& bindings.getFirst().mechanism() == AcademyMechanics.Mechanism.NO_MEASURED_HANDLER;
	}

	static byte element(Skill rank)
	{
		return holyWeakness(rank) ? Elementals.HOLY : rank.getId() >= 5462 && rank.getId() <= 5467 && rank.getLevel() == 1
			? (byte) (rank.getId() - 5462) : Elementals.NONE;
	}

	static boolean holyWeakness(Skill rank) { return rank.getId() == 4275; }

	static int strength(NpcTemplate npc, Skill rank)
	{
		if (holyWeakness(rank)) { return Math.max(0, -(int) npc.getBaseHolyRes()); }
		return switch (element(rank))
		{
			case Elementals.FIRE -> npc.getBaseFire();
			case Elementals.WATER -> npc.getBaseWater();
			case Elementals.WIND -> npc.getBaseWind();
			case Elementals.EARTH -> npc.getBaseEarth();
			case Elementals.HOLY -> npc.getBaseHoly();
			case Elementals.DARK -> npc.getBaseDark();
			default -> 0;
		};
	}

	static String bucket(int strength) { return strength <= 100 ? "LOW" : strength <= 220 ? "MEDIUM" : "HIGH"; }

	static AcademyScenarioSpec.Gear gear(Skill rank)
	{
		final byte element = element(rank);
		final var pieces = holyWeakness(rank) ? List.of(new AcademyScenarioSpec.Piece(WEAPON, 0,
			List.of(new AcademyScenarioSpec.Attribute(STONES[element], 25))), new AcademyScenarioSpec.Piece(ARMOR, 0))
			: List.of(new AcademyScenarioSpec.Piece(WEAPON, 0), new AcademyScenarioSpec.Piece(ARMOR, 0,
				List.of(new AcademyScenarioSpec.Attribute(STONES[Elementals.getOppositeElement(element)], 60))));
		return new AcademyScenarioSpec.Gear(pieces, List.of(), AcademyScenarioSpec.Shot.NONE, 0);
	}

	static AcademyCampaign.Result measure(AcademyActors scene, AcademyCampaign.Recipe recipe, Monster npc, Player observer,
		Skill rank, BooleanSupplier cancelled) throws InterruptedException
	{
		final boolean weakness = holyWeakness(rank);
		final byte element = element(rank);
		final int template = strength(npc.getTemplate(), rank);
		final Creature attacker = weakness ? observer : npc;
		final Creature target = weakness ? npc : observer;
		final String key = AcademyTactics.opponentComponentKey(observer, npc, target, rank);
		final int slot = weakness ? Inventory.PAPERDOLL_RHAND : Inventory.PAPERDOLL_CHEST;
		final var item = observer.getInventory().getPaperdollItem(slot);
		final var attribute = item == null ? null : item.getElemental(element);
		if (key.isEmpty() || template <= 0 || attribute == null || attribute.getValue() <= 0
			|| !scene.contains(npc) || !scene.contains(observer) || observer.isAlikeDead()
			|| weakness && (observer.getAttackElement() != element || npc.getDefenseElementValue(element) >= 0)
			|| !weakness && (npc.getAttackElement() != element || npc.getAttackElementValue(element) <= 0))
		{ throw new AcademyActors.Unsupported("EXACT_NPC_TEMPLATE_ELEMENT_CONTEXT"); }
		final var opening = new AcademyCampaign.Opening(key, AcademyNativeEpisode.initialDigest(scene.left(), scene.monsters(), recipe.setup()),
			rank.getId(), -1, false, false);
		final var metrics = AcademyNpcScenario068.identity(npc, observer, target);
		final long start = System.nanoTime(), deadline = start + TimeUnit.SECONDS.toNanos(recipe.durationSeconds());
		final double[] control = new double[2];
		final double[] equipped = { observerAttribute(observer, weakness, element), Formulas.calcAttributeBonus(attacker, target, null) };
		PlayerNativeWork.run(observer, List.of(npc), "ACADEMY_NPC_ELEMENT_PAIR", () ->
		{
			observer.getInventory().unEquipItemInSlotAndRecord(slot);
			if (item.isEquipped()) { throw new IllegalStateException("ACADEMY_NPC_ELEMENT_UNEQUIP"); }
			try
			{
				control[0] = observerAttribute(observer, weakness, element);
				control[1] = Formulas.calcAttributeBonus(attacker, target, null);
			}
			finally { observer.getInventory().equipItem(item); }
		});
		if (observer.getInventory().getPaperdollItem(slot) != item || observerAttribute(observer, weakness, element) != equipped[0])
		{ throw new IllegalStateException("ACADEMY_NPC_ELEMENT_RESTORE"); }
		final var atoms = List.of(atom(observer, npc, observer, rank, "PAIRED", weakness ? "ATTACK_ELEMENT_POWER" : "DEFENCE_ELEMENT_POWER",
			control[0], equipped[0]), atom(observer, npc, target, rank, "PAIRED", "ATTRIBUTE_FACTOR", control[1], equipped[1]),
			atom(observer, npc, npc, rank, "OBSERVE", weakness ? "STOCK_HOLY_DEFENCE" : "STOCK_ATTACK_ELEMENT_POWER", 0,
				weakness ? npc.getDefenseElementValue(element) : npc.getAttackElementValue(element)));
		strike(observer, npc, attacker, target, deadline, cancelled, metrics);
		return new AcademyCampaign.Result("MEASURED", List.of(), (int) scene.left().stream().filter(actor -> !actor.isDead()).count(),
			(int) scene.monsters().stream().filter(actor -> !actor.isDead()).count(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
			metrics, opening, atoms, Map.of());
	}

	private static int observerAttribute(Player observer, boolean weakness, byte element)
	{
		return weakness ? observer.getAttackElementValue(element) : observer.getDefenseElementValue(element);
	}

	private static AcademyEffectTrace.Atom atom(Player observer, Monster source, Creature target, Skill rank,
		String phase, String operation, double before, double after)
	{
		return new AcademyEffectTrace.Atom(observer.getObjectId(), observer.getNativeWorkOwner().epoch(), source.getObjectId(), target.getObjectId(),
			source.getInstanceId(), rank.getId(), rank.getLevel(), -1, "INTRINSIC", "NpcTemplateElement", phase, operation, before, after);
	}

	private static void strike(Player observer, Monster source, Creature attacker, Creature target, long deadline,
		BooleanSupplier cancelled, Map<String, Double> metrics) throws InterruptedException
	{
		final double reach = attacker.getPhysicalAttackRange() + observer.getCollisionRadius() + source.getCollisionRadius();
		if (attacker.calculateDistance3D(target) > reach)
		{
			if (!AcademyActions.arenaPath(attacker, target.getLocation())) { return; }
			PlayerNativeWork.run(attacker, List.of(target), "ACADEMY_NPC_ELEMENT_APPROACH",
				() -> attacker.moveToLocation(target.getX(), target.getY(), target.getZ(), Math.max(1, (int) reach - 10)));
			while (attacker.isMoving() && attacker.calculateDistance3D(target) > reach && System.nanoTime() < deadline)
			{ pause(cancelled); }
		}
		if (attacker.calculateDistance3D(target) > reach || !target.isAutoAttackable(attacker) || System.nanoTime() >= deadline) { return; }
		try (var hit = attacker == source ? AcademyImpact.openOpponentBasic(observer.getNativeWorkOwner(), source)
			: AcademyImpact.open(observer.getNativeWorkOwner(), observer, source, null))
		{
			PlayerNativeWork.run(attacker, List.of(target), "ACADEMY_NPC_ELEMENT_STRIKE", () ->
			{
				attacker.setTarget(target);
				attacker.doAttack(target);
			});
			while (hit.settlement() == null && attacker.isAttackingNow() && System.nanoTime() < deadline) { pause(cancelled); }
			final var receipt = hit.settlement();
			if (receipt != null)
			{
				metrics.put("nativeNpcElementStrikeObserved", 1d);
				metrics.put("nativeNpcElementStrikeHp", receipt.hp());
			}
		}
	}

	private static void pause(BooleanSupplier cancelled) throws InterruptedException
	{
		if (cancelled.getAsBoolean()) { throw new InterruptedException("Academy NPC elemental attack cancelled"); }
		Thread.sleep(20);
	}
}
