package org.l2jmobius.gameserver.model.actor;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.model.actor.instance.QuestGuard;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Native support ranks supplied by the rescued guards in Hope within the Darkness. */
public final class PailakaCastleSupport
{
	public static final int RANGER = 36563;
	public static final int RAPID_SHOT = 5968;
	public static final int FIRST_GUARD = 36562;
	public static final int LAST_GUARD = 36565;

	private PailakaCastleSupport() { }

	public static boolean castleTemplate(int id) { return id >= 80 && id <= 88; }

	public static Skill help(int npc)
	{
		return npc >= FIRST_GUARD && npc <= LAST_GUARD
			? SkillData.getInstance().getExactSkill(5970 + npc - FIRST_GUARD, 1) : null;
	}

	public static boolean supplies(Creature source, Skill skill)
	{
		if (!(source instanceof QuestGuard) || skill == null || !source.isSpawned() || source.isAlikeDead()
			|| source.getKnownSkill(skill.getId()) != skill) { return false; }
		final var world = InstanceManager.getInstance().getWorld(source);
		if (world == null || !castleTemplate(world.getTemplateId())) { return false; }
		if (help(source.getId()) == skill) { return true; }
		final var weapon = source.getActiveWeaponItem();
		return source.getId() == RANGER && skill.getId() == RAPID_SHOT && skill.getLevel() == 2
			&& weapon != null && weapon.getItemType() == WeaponType.BOW;
	}

	public static boolean castHelp(Npc source, Player target)
	{
		final Skill rank = help(source.getId());
		if (target == null || !supplies(source, rank) || !canReach(source, target, rank)) { return false; }
		final boolean[] issued = { false };
		PlayerNativeWork.run(source, List.of(target), "pailaka-castle-help", () ->
		{
			if (!supplies(source, rank) || !canReach(source, target, rank)) { return; }
			source.setTarget(target);
			source.doCast(rank);
			issued[0] = source.isCastingNow() || source.isCastingSimultaneouslyNow();
		});
		return issued[0];
	}

	private static boolean canReach(Npc source, Player target, Skill rank)
	{
		return target.isSpawned() && !target.isAlikeDead() && source.getInstanceId() == target.getInstanceId()
			&& !source.isCastingNow() && !source.isCastingSimultaneouslyNow()
			&& LocationUtil.checkIfInRange(rank.getCastRange(), source, target, false);
	}
}
