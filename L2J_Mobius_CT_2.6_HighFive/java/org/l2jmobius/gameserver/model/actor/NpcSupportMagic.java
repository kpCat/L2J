package org.l2jmobius.gameserver.model.actor;

import java.util.ArrayList;
import java.util.List;

import org.l2jmobius.gameserver.data.enums.CategoryType;
import org.l2jmobius.gameserver.data.xml.CategoryData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;

/** Stock beginner support shared by the guide dialogue and supportmagic bypass. */
public final class NpcSupportMagic
{
	public enum Route { GUIDE, BYPASS }
	public enum Admission { ALLOWED, CURSED, NO_SERVITOR, TOO_LOW, TOO_HIGH, THIRD_PROFESSION }

	public static final int LIFE_CUBIC = 4338;

	private static final List<Integer> COMMON = List.of(4322, 4323, 5637);
	private static final List<Integer> FIGHTER = List.of(4324, 4325, 4326);
	private static final List<Integer> MAGE = List.of(4328, 4329, 4330, 4331);

	public record Plan(Admission admission, List<Integer> buffs, boolean cubic)
	{
	}

	public static Plan plan(Route route, PlayerClass profession, int level, boolean servitor, boolean hasServitor, boolean cursed)
	{
		final Admission admission;
		if (route == Route.BYPASS && cursed) { admission = Admission.CURSED; }
		else if (servitor && !hasServitor) { admission = Admission.NO_SERVITOR; }
		else if (level < 6) { admission = Admission.TOO_LOW; }
		else if (level > 75) { admission = Admission.TOO_HIGH; }
		else if ((!servitor || route == Route.BYPASS) && profession.level() >= 3) { admission = Admission.THIRD_PROFESSION; }
		else { admission = Admission.ALLOWED; }
		if (admission != Admission.ALLOWED) { return new Plan(admission, List.of(), false); }

		final boolean mage = route == Route.GUIDE ? profession.isMage()
			: CategoryData.getInstance().isInCategory(CategoryType.BEGINNER_MAGE, profession.getId());
		final var buffs = new ArrayList<>(COMMON);
		if (route == Route.GUIDE && !servitor && !mage) { buffs.addFirst(COMMON.getFirst()); }
		if (servitor || !mage) { buffs.addAll(FIGHTER); }
		if (servitor || mage) { buffs.addAll(MAGE); }
		if (servitor || !mage) { buffs.add(level < 40 ? 4327 : 5632); }
		return new Plan(admission, List.copyOf(buffs), !servitor && level >= 16 && level <= 34);
	}

	public static Plan plan(Route route, Player player, boolean servitor)
	{
		final boolean hasServitor = route == Route.GUIDE
			? player.getSummon() != null && !player.getSummon().isPet() : player.hasServitor();
		return plan(route, player.getPlayerClass(), player.getLevel(), servitor, hasServitor, player.isCursedWeaponEquipped());
	}

	public static void dispatch(Npc npc, Player player, boolean servitor, Plan plan)
	{
		if (plan.admission() != Admission.ALLOWED) { return; }
		npc.setTarget(servitor ? player.getSummon() : player);
		for (int id : plan.buffs()) { npc.doCast(SkillData.getInstance().getExactSkill(id, 1)); }
		if (plan.cubic()) { castLifeCubic(player); }
	}

	public static void castLifeCubic(Player player)
	{
		player.doSimultaneousCast(SkillData.getInstance().getExactSkill(LIFE_CUBIC, 1));
	}

	public static boolean hasActiveBuffs(Creature creature)
	{
		return creature.getEffectList().getBuffs().stream().anyMatch(info ->
		{
			final int id = info.getSkill().getId();
			return info.isInUse() && info.getTime() > 0 && info.getSkill().getLevel() == 1 && info.getEffector() instanceof Npc
				&& (id >= 4322 && id <= 4331 || id == 5632 || id == 5637);
		});
	}

	private NpcSupportMagic()
	{
	}
}
