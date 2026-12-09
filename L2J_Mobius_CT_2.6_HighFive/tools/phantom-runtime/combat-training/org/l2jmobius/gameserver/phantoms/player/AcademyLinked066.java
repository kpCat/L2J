package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.List;

import org.l2jmobius.gameserver.data.holders.PetData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PetDataTable;
import org.l2jmobius.gameserver.data.xml.PetSkillData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativePetRolePolicy;

/** Resolve the actual stock control item or a learned summoning spell for a command rank. */
public final class AcademyLinked066
{
	record PetChoice(int item, int level) { }

	public static boolean available(PetData data)
	{
		return data.getItemId() > 0 && !data.getFood().isEmpty() && ItemData.getInstance().getTemplate(data.getItemId()) != null
			&& NpcData.getInstance().getTemplate(data.getNpcId()) != null;
	}

	public static boolean withoutFood(PetData data)
	{
		return data.getFood().isEmpty() && PetDataTable.getInstance().getPetDataByItemId(data.getItemId()) == data
			&& ItemData.getInstance().getTemplate(data.getItemId()) instanceof EtcItem control
			&& "SummonItems".equals(control.getHandlerName()) && NpcData.getInstance().getTemplate(data.getNpcId()) != null;
	}

	public static boolean controllableAt(PetData data, int level)
	{
		final var stats = data.getPetLevelData(level);
		return stats != null && stats.getPetMaxFeed() > 0;
	}

	public static List<Skill> petSkills(PetData data, int level)
	{
		if (level < data.getMinLevel() || level > data.getMaxLevel() || data.getPetLevelData(level) == null) { return List.of(); }
		return data.getAvailableSkills().stream().filter(row -> level >= row.getMinLevel()).map(row ->
		{
			final int rank = data.getAvailableLevel(row.getSkillId(), level);
			final var skill = rank <= 0 ? null : SkillData.getInstance().getSkill(row.getSkillId(), rank);
			return skill != null && skill.getLevel() == rank && skill.isActive() && !skill.isGMSkill() ? skill : null;
		}).filter(java.util.Objects::nonNull).distinct().toList();
	}

	static PetChoice pet(Player owner, Skill skill, int pinned)
	{
		for (var data : PetDataTable.getInstance().definitions())
		{
			if (pinned != 0 && data.getItemId() != pinned || !(available(data) || pinned > 0 && withoutFood(data))
				|| owner.getLevel() < data.getMinLevel()
				|| skill == null && pinned == 0 && !PhantomNativePetRolePolicy.combatPet(data.getNpcId())
				|| skill != null && data.getAvailableSkills().stream().noneMatch(row -> row.getSkillId() == skill.getId())
				|| !ItemData.getInstance().getTemplate(data.getItemId()).checkCondition(owner, owner, false)) { continue; }
			final int maximum = Math.min(owner.getLevel(), data.getMaxLevel());
			for (int level = data.isSynchLevel() ? maximum : data.getMinLevel(); level <= maximum; level++)
			{
				if (data.getPetLevelData(level) != null && (!data.getFood().isEmpty() || controllableAt(data, level))
					&& (skill == null || petSkills(data, level).contains(skill)))
				{ return new PetChoice(data.getItemId(), level); }
			}
		}
		return null;
	}

	public static org.l2jmobius.gameserver.model.actor.templates.NpcTemplate servitor(Skill summoning)
	{
		for (var scope : EffectScope.values())
		{
			final var effects = summoning.getEffects(scope);
			if (effects == null) { continue; }
			for (var effect : effects)
			{
				if (!effect.getClass().getSimpleName().equals("Summon")) { continue; }
				return NpcData.getInstance().getTemplate(effect.getLinkedDefinitionId());
			}
		}
		return null;
	}

	public static List<Skill> servitorCommands(Skill summoning)
	{
		final var npc = servitor(summoning);
		if (npc == null) { return List.of(); }
		final var out = new ArrayList<>(PhantomCombatLinkedScenarios.commandSkills(npc));
		final var commands = PetSkillData.getInstance();
		for (int id : commands.getAvailableSkills(npc.getId()))
		{
			final int rank = commands.getAvailableLevel(npc.getId(), npc.getLevel(), id);
			final var skill = rank <= 0 ? null : SkillData.getInstance().getSkill(id, rank);
			if (skill != null && skill.getLevel() == rank) { out.add(skill); }
		}
		return out.stream().filter(s -> s.isActive() && !s.isGMSkill()).distinct().toList();
	}

	private AcademyLinked066() { }
}
