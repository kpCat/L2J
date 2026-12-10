package org.l2jmobius.gameserver.model.actor;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.util.LocationUtil;

/** Bomona's form and its independent Soul Weakness restriction. */
public final class TreykanRitual
{
	public static final int BOMONA = 32739;
	public static final int TRANSFORM = 6649;
	public static final int FORM = 126;
	public static final int WEAKNESS = 6408;

	public enum Result { STARTED, EXHAUSTED, REFUSED }

	private TreykanRitual() { }

	public static Skill transformation() { return SkillData.getInstance().getExactSkill(TRANSFORM, 1); }

	public static boolean supplies(Creature source, Skill rank)
	{
		return source instanceof Folk && source.getId() == BOMONA && source.isSpawned() && !source.isAlikeDead()
			&& rank != null && rank == transformation();
	}

	public static Result request(Npc source, Player player)
	{
		if (!(source instanceof Folk) || source.getId() != BOMONA || player == null) { return Result.REFUSED; }
		final Result[] result = { Result.REFUSED };
		PlayerNativeWork.run(source, List.of(player), "treykan-ritual", () ->
		{
			if (!source.isSpawned() || source.isAlikeDead() || !player.isSpawned() || player.isAlikeDead()
				|| source.getInstanceId() != player.getInstanceId() || !LocationUtil.checkIfInRange(Npc.INTERACTION_DISTANCE, source, player, true))
			{ return; }
			if (player.isAffectedBySkill(WEAKNESS))
			{
				result[0] = Result.EXHAUSTED;
				return;
			}
			final Skill form = transformation();
			final Skill weakness = SkillData.getInstance().getExactSkill(WEAKNESS, 1);
			if (form == null || weakness == null || source.isCastingNow() || source.isCastingSimultaneouslyNow()
				|| !form.checkCondition(player, player, false, false) || !source.checkDoCastConditions(form)
				|| !source.checkDoCastConditions(weakness) || source.getCurrentMp() < weakness.getMpConsume() + weakness.getMpInitialConsume())
			{ return; }
			source.setTarget(player);
			source.doCast(form);
			if (!source.announcesMagicCastAt(player) && (player.getTransformation() == null || player.getTransformation().getId() != FORM)) { return; }
			// NONE is an explicit script recipient. Using its ordinary target search cannot reach the player.
			source.doSimultaneousCast(weakness, player, List.of(player));
			result[0] = Result.STARTED;
		});
		return result[0];
	}
}
