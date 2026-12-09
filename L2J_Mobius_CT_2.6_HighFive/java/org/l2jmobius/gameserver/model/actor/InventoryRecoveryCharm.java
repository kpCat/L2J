package org.l2jmobius.gameserver.model.actor;

import java.util.List;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.model.effects.AbstractEffect;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.skill.EffectScope;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.targets.TargetType;

/** The inventory passive grants one native recovery on a downward crossing, paid by its actual source item. */
public enum InventoryRecoveryCharm
{
	LIFE(21035, 22175, 30, "Heal"),
	MIND(21036, 22176, 10, "ManaHeal");

	private final int itemId;
	private final int skillId;
	private final int percent;
	private final String recovery;

	InventoryRecoveryCharm(int itemId, int skillId, int percent, String recovery)
	{
		this.itemId = itemId;
		this.skillId = skillId;
		this.percent = percent;
		this.recovery = recovery;
	}

	public static InventoryRecoveryCharm forItem(int id)
	{
		return switch (id) { case 21035 -> LIFE; case 21036 -> MIND; default -> null; };
	}

	public int itemId() { return itemId; }
	public int percent() { return percent; }
	public double boundary(double maximum) { return maximum * percent / 100; }

	public Skill passive(EtcItem item)
	{
		if (item == null || item.getId() != itemId || item.getItemType() != EtcItemType.RUNE || item.isForNpc()
			|| !item.hasSkills() || item.getSkills().length != 1 || item.getSkills()[0] == null) { return null; }
		final var holder = item.getSkills()[0];
		if (holder.getSkillId() != skillId || holder.getSkillLevel() != 1) { return null; }
		final var rank = SkillData.getInstance().getExactSkill(skillId, 1);
		return child(rank) == null ? null : rank;
	}

	public Skill child(Skill rank)
	{
		final var effect = trigger(rank);
		if (effect == null) { return null; }
		final var reference = effect.getReferencedSkills().getFirst();
		final var child = SkillData.getInstance().getExactSkill(reference.getSkillId(), reference.getSkillLevel());
		return child != null && child.isTriggeredSkill() && child.isStatic() && !child.isGMSkill()
			&& child.getTargetType() == TargetType.SELF && child.getItemConsumeId() == 0
			&& child.hasEffects(EffectScope.GENERAL) && child.getEffects(EffectScope.GENERAL).size() == 1
			&& child.getEffects(EffectScope.GENERAL).getFirst().getName().equals(recovery) ? child : null;
	}

	private AbstractEffect trigger(Skill rank)
	{
		if (rank == null || rank.getId() != skillId || rank.getLevel() != 1 || !rank.isPassive()
			|| rank.isGMSkill() || !rank.hasEffects(EffectScope.PASSIVE)) { return null; }
		final var effects = rank.getEffects(EffectScope.PASSIVE);
		if (effects.size() != 1) { return null; }
		final var effect = effects.getFirst();
		return effect.getName().equals("CallSkill") && effect.getReferencedSkills().size() == 1 ? effect : null;
	}

	/** Called after the committed pool write, outside its status lock. */
	public void afterDrop(Creature creature, double before, double after, double maximum)
	{
		if (!(creature instanceof Player owner) || before < boundary(maximum) || after >= boundary(maximum)
			|| (this == LIFE && after < 0.5) || !owner.isSpawned() || owner.isAlikeDead() || owner.isInvul()
			|| owner.isInOlympiadMode() || owner.getKnownSkill(skillId) == null) { return; }
		PlayerNativeWork.runAtNativeWriteBoundary(owner, List.of(owner), "inventory-recovery-charm", () -> recover(owner, after));
	}

	private void recover(Player owner, double after)
	{
		final var inventory = owner.getInventory();
		final var item = inventory.getItemByItemId(itemId);
		if (item == null) { return; }
		synchronized (item)
		{
			final var rank = passive(item.getEtcItem());
			final var child = child(rank);
			final double current = this == LIFE ? owner.getCurrentHp() : owner.getCurrentMp();
			final double recoverable = this == LIFE ? owner.getMaxRecoverableHp() : owner.getMaxRecoverableMp();
			if (rank == null || owner.getKnownSkill(skillId) != rank || child == null || current != after || current >= recoverable
				|| owner.isAlikeDead() || owner.isInvul() || owner.isInOlympiadMode() || owner.isSkillDisabled(child)
				|| item.getOwnerId() != owner.getObjectId() || inventory.getItemByObjectId(item.getObjectId()) != item
				|| !item.getTemplate().checkCondition(owner, owner, false) || !rank.checkCondition(owner, owner, false)
				|| !child.checkCondition(owner, owner, false)) { return; }
			final long count = inventory.getInventoryItemCount(itemId, -1);
			if (inventory.destroyItem(ItemProcessType.NONE, item, 1, owner, null) == null) { return; }
			final long remaining = inventory.getInventoryItemCount(itemId, -1);
			AcademyEffectTrace.inventoryRecovery(owner, rank, trigger(rank), itemId, count, remaining);
			final var spare = inventory.getItemByItemId(itemId);
			if (spare != null && owner.getKnownSkill(skillId) == null) { spare.giveSkillsToOwner(); }
		}
	}
}
