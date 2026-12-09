package org.l2jmobius.gameserver.model.actor;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.effects.EffectFlag;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;

/** Primeval Isle's NPC-to-NPC feeding cast and its delayed native protection. */
public final class PrimevalFeeding
{
	public static final int FEED = 6172;
	public static final int SHIELD = 5225;
	private static final int WINDUP_MILLIS = 4000;
	private static final int REFRESH_MILLIS = 30000;

	private PrimevalFeeding() { }

	public static boolean predator(int id) { return id >= 22215 && id <= 22217; }

	public static boolean prey(int id)
	{
		return id >= 22200 && id <= 22205 || id == 22224 || id == 22225;
	}

	public static Skill shield()
	{
		final var shield = SkillData.getInstance().getExactSkill(SHIELD, 1);
		return shield != null && shield.getTargetType() == TargetType.SELF && shield.hasEffects(EffectScope.GENERAL)
			&& shield.getEffects(EffectScope.GENERAL).stream().anyMatch(effect -> (effect.getEffectFlags() & EffectFlag.INVUL.getMask()) != 0)
			? shield : null;
	}

	public static boolean begin(Npc caster, Creature target)
	{
		if (!(caster instanceof Monster tyrannosaur) || !(target instanceof Monster meal) || !validPair(tyrannosaur, meal)
			|| meal.isAlikeDead() || meal.isInvul() || tyrannosaur.isCastingNow()) { return false; }
		final var feed = SkillData.getInstance().getExactSkill(FEED, 1);
		if (feed == null || tyrannosaur.isSkillDisabled(feed) || !tyrannosaur.checkDoCastConditions(feed)
			|| !feed.checkCondition(tyrannosaur, meal, false, false)) { return false; }
		tyrannosaur.setTarget(meal);
		tyrannosaur.doCast(feed);
		return tyrannosaur.isCastingNow();
	}

	static void finished(Npc caster, WorldObject target, Skill skill)
	{
		if (skill.getId() != FEED || skill.getLevel() != 1 || !(caster instanceof Monster tyrannosaur)
			|| !(target instanceof Monster meal) || !validPair(tyrannosaur, meal) || meal.isInvul()) { return; }
		final var shield = shield();
		if (shield == null || !meal.isDead() && !meal.doDie(tyrannosaur)) { return; }
		final var spawn = tyrannosaur.getNativeEvidenceTarget();
		PlayerNativeWork.schedule(tyrannosaur, List.of(), "primeval-feeding-shield", PlayerNativeWork.Semantics.CANCELLABLE, () ->
		{
			if (!current(tyrannosaur, spawn)) { return; }
			tyrannosaur.doCast(shield);
			PlayerNativeWork.schedule(tyrannosaur, List.of(), "primeval-feeding-shield-refresh", PlayerNativeWork.Semantics.CANCELLABLE, () ->
			{
				if (current(tyrannosaur, spawn)) { shield.applyEffects(tyrannosaur, tyrannosaur); }
			}, REFRESH_MILLIS);
		}, WINDUP_MILLIS);
	}

	private static boolean validPair(Monster caster, Monster target)
	{
		return predator(caster.getId()) && prey(target.getId()) && caster.isSpawned() && target.isSpawned()
			&& !caster.isAlikeDead() && caster.getInstanceId() == target.getInstanceId();
	}

	private static boolean current(Monster caster, PlayerNativeEvidence.Target spawn)
	{
		return caster.isSpawned() && !caster.isAlikeDead() && caster.getNativeEvidenceTarget().equals(spawn);
	}
}
