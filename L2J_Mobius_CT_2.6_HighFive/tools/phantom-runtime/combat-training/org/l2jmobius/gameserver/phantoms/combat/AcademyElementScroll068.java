package org.l2jmobius.gameserver.phantoms.combat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.player.AcademyActors;

/** Couples the stock item write with the damage formula and a native strike of the matching element. */
record AcademyElementScroll068(Creature opponent, byte element, double factorBefore)
{
	static byte element(Skill skill, int itemId)
	{
		if (skill == null || skill.getLevel() != 1 || skill.getItemConsumeId() != itemId) { return Elementals.NONE; }
		return switch (skill.getId())
		{
			case 22079 -> Elementals.WATER;
			case 22080 -> Elementals.WIND;
			case 22081 -> Elementals.FIRE;
			case 22082 -> Elementals.HOLY;
			case 22083 -> Elementals.DARK;
			default -> Elementals.NONE;
		};
	}

	static boolean matches(NpcTemplate template, byte element)
	{
		return template != null && power(template, element) > 0
			&& java.util.stream.IntStream.rangeClosed(Elementals.FIRE, Elementals.DARK)
				.allMatch(other -> power(template, (byte) other) <= power(template, element) - (other < element ? 1 : 0));
	}

	static int power(NpcTemplate template, byte element)
	{
		return switch (element)
		{
			case Elementals.FIRE -> template.getBaseFire();
			case Elementals.WATER -> template.getBaseWater();
			case Elementals.WIND -> template.getBaseWind();
			case Elementals.EARTH -> template.getBaseEarth();
			case Elementals.HOLY -> template.getBaseHoly();
			case Elementals.DARK -> template.getBaseDark();
			default -> 0;
		};
	}

	static AcademyElementScroll068 prepare(Player actor, List<? extends Creature> enemies, Skill skill, int itemId)
	{
		final byte element = element(skill, itemId);
		if (element == Elementals.NONE) { return null; }
		final var opponent = enemies.stream().filter(enemy -> !enemy.isAlikeDead() && enemy.getAttackElement() == element
			&& enemy.getAttackElementValue(element) > 0).findFirst().orElse(null);
		return opponent == null ? null : new AcademyElementScroll068(opponent, element, Formulas.calcAttributeBonus(opponent, actor, null));
	}

	void observe(Player actor, Skill skill, List<AcademyEffectTrace.Atom> atoms, Map<String, Double> metrics, long deadline,
		BooleanSupplier cancelled) throws InterruptedException
	{
		final var effect = actor.getEffectList().getBuffInfoBySkillId(skill.getId());
		if (effect == null || effect.getEffector() != actor || effect.getSkill() != skill || !effect.isInUse()
			|| opponent.getInstanceId() != actor.getInstanceId() || opponent.getAttackElement() != element)
		{ throw new AcademyActors.Unsupported("EXACT_ELEMENT_SCROLL_NOT_ACTIVE"); }
		final double factorAfter = Formulas.calcAttributeBonus(opponent, actor, null);
		atoms.add(new AcademyEffectTrace.Atom(actor.getObjectId(), actor.getNativeWorkOwner().epoch(), actor.getObjectId(),
			actor.getObjectId(), actor.getInstanceId(), skill.getId(), skill.getLevel(), -1, "INTRINSIC", "ItemElementResistance",
			"PAIRED", "ATTRIBUTE_FACTOR", factorBefore, factorAfter));
		metrics.put("nativeElementScrollPower", (double) opponent.getAttackElementValue(element));
		final long limit = Math.min(deadline, System.nanoTime() + TimeUnit.SECONDS.toNanos(4));
		while (System.nanoTime() < limit && !opponent.isAlikeDead() && !actor.isAlikeDead())
		{
			if (!opponent.isAttackDisabled())
			{
				final var result = AcademyNpcScenario068.basicAttack(actor, opponent, true, limit, cancelled);
				if (result != null && result.hp() + result.cp() > 0)
				{
					metrics.put("nativeElementScrollHitHp", result.hp());
					metrics.put("nativeElementScrollHitCp", result.cp());
					break;
				}
			}
			AcademyNpcScenario068.pause(cancelled);
		}
	}
}
