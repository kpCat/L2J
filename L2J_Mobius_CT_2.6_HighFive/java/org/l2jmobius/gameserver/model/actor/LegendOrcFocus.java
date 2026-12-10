package org.l2jmobius.gameserver.model.actor;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.instance.Folk;
import org.l2jmobius.gameserver.model.skill.Skill;

/** Stock sight-triggered blessing in the Crypts of Disgrace. */
public final class LegendOrcFocus
{
	public static final int SOURCE = 18837;
	public static final int RANK = 6235;

	private LegendOrcFocus() { }

	public static Skill skill() { return SkillData.getInstance().getExactSkill(RANK, 1); }

	public static boolean supplies(Creature source, Skill rank)
	{
		return source instanceof Folk && source.getId() == SOURCE && source.isSpawned() && !source.isAlikeDead()
			&& rank != null && rank == skill() && rank.getAffectRange() > 0 && source.getKnownSkill(RANK) == rank;
	}

	public static boolean admits(Creature source, Player target)
	{
		final var rank = skill();
		return supplies(source, rank) && target != null && target.isSpawned() && !target.isAlikeDead() && !target.isInvisible()
			&& source.getInstanceId() == target.getInstanceId() && source.isInsideRadius3D(target, rank.getAffectRange());
	}

	public static void onSee(Npc source, Creature creature)
	{
		if (!(creature instanceof Player witness) || !admits(source, witness)
			|| !source.isInsideRadius3D(witness, source.getTemplate().getAggroRange())) { return; }
		final var rank = skill();
		final var players = World.getInstance().getVisibleObjectsInRange(source, Player.class, rank.getAffectRange(), target -> admits(source, target));
		PlayerNativeWork.run(source, players, "legend-orc-focus", () -> AcademyEffectTrace.legendOrcFocus(source, rank, players, () ->
		{
			for (Player target : players)
			{
				if (admits(source, target)) { rank.applyEffects(source, target); }
			}
		}));
	}
}
