package org.l2jmobius.gameserver.phantoms.player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.actor.MaguenPlasma;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;
import org.l2jmobius.gameserver.network.clientpackets.UseItem;
import org.l2jmobius.gameserver.phantoms.combat.AcademyMechanics;

/** Ordinary consumable skills. An inventory item remains their source throughout dispatch. */
public final class AcademyConsumables066
{
	public record Action(int item, Skill skill, String handler)
	{
		public boolean elixir() { return "Elixir".equals(handler); }

		public List<Integer> elixirLevels()
		{
			return elixir() ? java.util.stream.IntStream.rangeClosed(1, 85).filter(skill::matchesScalarLevelRange).boxed().toList() : List.of();
		}
	}

	public static List<Action> definitions()
	{
		final var out = new ArrayList<Action>();
		for (var item : ItemData.getInstance().getAllEtcItems())
		{
			if (supported(item))
			{
				for (var holder : item.getSkills()) { out.add(new Action(item.getId(), holder.getSkill(), item.getHandlerName())); }
			}
		}
		return out.stream().distinct().sorted(Comparator.comparingInt(Action::item).thenComparingInt(a -> a.skill().getId())
			.thenComparingInt(a -> a.skill().getLevel())).toList();
	}

	static boolean supported(EtcItem item)
	{
		if (item.isQuestItem() || item.isHeroItem() || item.isPetItem()
			|| !UseItem.supportsOwnedAcademyTemplate(item) || !item.hasSkills()) { return false; }
		// A handler can dispatch several skills. All must stay inside the private scene.
		for (var holder : item.getSkills())
		{
			final Skill skill = holder == null ? null : holder.getSkill();
			if (skill == null || skill.isGMSkill() || skill.isSuicideAttack() || skill.isTransformation()
				|| !AcademyMechanics.safeForPrivateDispatch(skill)) { return false; }
		}
		return true;
	}

	/** A form consumable must enter through the stock handler and debit its own exact item. */
	public static Skill formEntry(EtcItem item)
	{
		if (item.isQuestItem() || item.isHeroItem() || item.isPetItem() || item.isForNpc() || item.getTime() != -1
			|| item.getDuration() > 0 || item.getDefaultAction() != ActionType.SKILL_REDUCE || !"ItemSkills".equals(item.getHandlerName())
			|| !item.hasSkills() || item.getSkills().length != 1) { return null; }
		final var holder = item.getSkills()[0];
		final var rank = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
		return rank != null && rank.getItemConsumeId() == item.getId() && rank.getItemConsumeCount() > 0
			&& AcademyAcquisition066.groundCombatForm(rank) != null ? rank : null;
	}

	public static Skill resurrectionScroll(EtcItem item)
	{
		if (item.isQuestItem() || item.isHeroItem() || item.isPetItem() || item.isForNpc() || item.getTime() != -1
			|| item.getDuration() > 0 || item.getDefaultAction() != ActionType.SKILL_REDUCE || !"ItemSkills".equals(item.getHandlerName())
			|| !item.hasSkills() || item.getSkills().length != 1 || item.getSkills()[0] == null) { return null; }
		final var holder = item.getSkills()[0];
		final var rank = SkillData.getInstance().getExactSkill(holder.getSkillId(), holder.getSkillLevel());
		return AcademyMechanics.directResurrection(rank) && rank.getItemConsumeId() == item.getId() && rank.getItemConsumeCount() > 0 ? rank : null;
	}

	/** This reusable collector has a scripted response, independent of the ordinary cast effects. */
	public static Skill maguenCollector()
	{
		if (!(ItemData.getInstance().getTemplate(MaguenPlasma.COLLECTOR) instanceof EtcItem item)
			|| item.isForNpc() || item.getDefaultAction() != ActionType.SKILL_MAINTAIN || !"ItemSkills".equals(item.getHandlerName())
			|| !item.hasSkills() || item.getSkills().length != 1) { return null; }
		final var machine = SkillData.getInstance().getExactSkill(MaguenPlasma.MACHINE, 1);
		return machine != null && item.getSkills()[0] != null && item.getSkills()[0].getSkill() == machine
			&& machine.isActive() && machine.isStatic() && machine.getTargetType() == TargetType.AURA
			&& machine.getItemConsumeId() == 0 ? machine : null;
	}

	public static Item prepare(Player actor, int id, Skill requested)
	{
		if (!org.l2jmobius.commons.database.DatabaseFactory.isDisabledForProcess() || !AcademyActors.current(actor)
			|| actor.getNativeWorkOwner() == null || !(ItemData.getInstance().getTemplate(id) instanceof EtcItem item)
			|| !(requested.isTransformation() ? formEntry(item) == requested
				: AcademyMechanics.directResurrection(requested) ? resurrectionScroll(item) == requested
				: id == MaguenPlasma.COLLECTOR ? maguenCollector() == requested : supported(item))
			|| !item.checkCondition(actor, actor, false) || java.util.Arrays.stream(item.getSkills()).noneMatch(h -> h.getSkill() == requested))
		{ throw new AcademyActors.Unsupported("ITEM_SKILL_SOURCE_OR_CONDITION"); }
		if ("Elixir".equals(item.getHandlerName()) && !requested.checkCondition(actor, actor, false, false))
		{ throw new AcademyActors.Unsupported("ELIXIR_NATIVE_CASTER_CONDITION"); }
		int count = 1;
		for (var holder : item.getSkills())
		{
			final var skill = holder.getSkill();
			if (skill.getItemConsumeId() == id) { count = Math.addExact(count, skill.getItemConsumeCount()); }
		}
		final long existing = actor.getInventory().getInventoryItemCount(id, -1);
		return existing >= count ? actor.getInventory().getItemByItemId(id) : AcademyActors.add(actor, id, Math.toIntExact(count - existing));
	}

	public static boolean use(Player actor, Item item) { return UseItem.useOwnedAcademy(actor, item); }
	private AcademyConsumables066() { }
}
