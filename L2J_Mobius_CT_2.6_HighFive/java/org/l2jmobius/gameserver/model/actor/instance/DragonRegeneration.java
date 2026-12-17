package org.l2jmobius.gameserver.model.actor.instance;

import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Npc;

/** The stock HP bands and native regeneration casts shared by the two dragon encounters. */
public final class DragonRegeneration
{
	public static final int ANTHARAS = 29019;
	private static final int ANTHARAS_HIGH_FIVE = 29068;
	public static final int VALAKAS = 29028;
	public static final long INTERVAL_MS = 60_000;
	private static final int VALAKAS_REGEN_ID = 4691;

	private DragonRegeneration() { }

	public record Phase(int band, int skillId, int rank) { }

	public static Phase phase(int npcId, double hp, double maxHp)
	{
		final int band = hp < maxHp * .25 ? 4 : hp < maxHp * .50 ? 3 : hp < maxHp * .75 ? 2 : 1;
		return switch (npcId)
		{
			case ANTHARAS, ANTHARAS_HIGH_FIVE -> new Phase(band, switch (band) { case 1 -> 4125; case 2 -> 4239; case 3 -> 4240; default -> 4241; }, 1);
			case VALAKAS -> new Phase(band, VALAKAS_REGEN_ID, band);
			default -> throw new IllegalArgumentException("UNKNOWN_DRAGON_REGENERATION:" + npcId);
		};
	}

	public static boolean cast(Npc dragon)
	{
		if (dragon.isAlikeDead() || dragon.isCastingNow()) { return false; }
		final var phase = phase(dragon.getId(), dragon.getCurrentHp(), dragon.getMaxHp());
		final var current = dragon.getEffectList().getBuffInfoBySkillId(phase.skillId());
		if (current != null && current.isInUse() && current.getTime() > 0 && current.getSkill().getLevel() == phase.rank())
		{ return false; }
		final var skill = SkillData.getInstance().getExactSkill(phase.skillId(), phase.rank());
		if (skill == null) { return false; }
		if (dragon.getId() == ANTHARAS || dragon.getId() == ANTHARAS_HIGH_FIVE) { dragon.getAI().setIntention(Intention.CAST, skill, dragon); }
		else
		{
			dragon.setTarget(dragon);
			dragon.doCast(skill);
		}
		return true;
	}
}
