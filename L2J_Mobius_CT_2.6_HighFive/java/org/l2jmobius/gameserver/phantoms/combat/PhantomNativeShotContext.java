package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.handler.IItemHandler;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.phantoms.player.PhantomNativeWorkScope;

/** Read-only projection of the paid stock recharge that may happen before this skill's effects. */
final class PhantomNativeShotContext
{
	private static final int MAX_AUTO_ITEMS = 8;
	private static final int MAX_PREPARATION_ITEMS = 256;
	private static final String STOCK_HANDLERS = "handlers.items.";
	enum Status { KNOWN, DEPLETED, UNCERTAIN }
	private record AutoItem(int id, Item item, long count, IItemHandler handler) { }
	record State(Item weapon, int flags, boolean prepares, AutoItem preparation, List<AutoItem> auto, DirectShot mode) { }
	record Capture(Status status, State state) { }
	private static final Capture DEPLETED = new Capture(Status.DEPLETED, null);
	private static final Capture UNCERTAIN = new Capture(Status.UNCERTAIN, null);

	private PhantomNativeShotContext() { }

	static Capture capture(Player player, Skill skill, boolean magic)
	{
		if (player.isInOlympiadMode() || (magic ? !skill.useSpiritShot() || skill.useSoulShot()
			: !skill.isPhysical() || !skill.useSoulShot() || skill.useSpiritShot())) { return UNCERTAIN; }
		final var weapon = player.getActiveWeaponInstance();
		final var template = player.getActiveWeaponItem();
		if (weapon == null ? template != null && template != player.getFistsWeaponItem() : weapon.getTemplate() != template) { return UNCERTAIN; }
		final int flags = PlayerNativeEvidence.directShotFlags(weapon);
		final var owner = player.getNativeWorkOwner();
		final boolean prepares = owner != null && owner.requiresOffensiveShots();
		final var enabled = player.getAutoSoulShot();
		if (enabled.size() > MAX_AUTO_ITEMS) { return UNCERTAIN; }
		final var stock = new ArrayList<AutoItem>(enabled.size());
		int projected = flags;
		AutoItem preparation = null;
		if (prepares && PlayerNativeEvidence.directShotMode(flags, magic) == DirectShot.NONE && weapon != null)
		{
			if (!(owner instanceof PhantomNativeWorkScope) || player.getInventory().getSize() > MAX_PREPARATION_ITEMS) { return UNCERTAIN; }
			final var selected = PhantomNativeShotControl.select(player, template, magic);
			if (selected != null)
			{
				final var handler = ItemHandler.getInstance().getHandler(selected.getEtcItem());
				final int mask = mask(handler, magic);
				final int cost = cost(template, magic);
				if (mask == 0 || !validCost(template, selected.getEtcItem(), magic, cost)) { return UNCERTAIN; }
				final long count = selected.getCount();
				if (count < cost) { return UNCERTAIN; }
				preparation = new AutoItem(selected.getId(), selected, count, handler);
				projected |= mask;
			}
		}
		int relevant = 0;
		for (int id : enabled)
		{
			if (stock.size() == MAX_AUTO_ITEMS || !(ItemData.getInstance().getTemplate(id) instanceof EtcItem shot)) { return UNCERTAIN; }
			final var item = player.getInventory().getItemByItemId(id);
			if (item != null && item.getTemplate() != shot) { return UNCERTAIN; }
			final long count = item == null ? 0 : item.getCount();
			final var action = shot.getDefaultAction();
			if (action != (magic ? ActionType.SPIRITSHOT : ActionType.SOULSHOT))
			{
				stock.add(new AutoItem(id, item, count, null));
				continue;
			}
			if (weapon == null || shot.getCrystalTypePlus() != template.getCrystalTypePlus()) { return UNCERTAIN; }
			final var handler = ItemHandler.getInstance().getHandler(shot);
			final int mask = mask(handler, magic);
			if (mask == 0 || (relevant & mask) != 0) { return UNCERTAIN; }
			relevant |= mask;
			stock.add(new AutoItem(id, item, count, handler));
			if ((projected & mask) != 0) { continue; }
			final int cost = cost(template, magic);
			if (!validCost(template, shot, magic, cost)) { return UNCERTAIN; }
			if (count < cost) { return DEPLETED; }
			projected |= mask;
		}
		if (stock.size() != enabled.size() || player.getActiveWeaponInstance() != weapon || player.getNativeWorkOwner() != owner
			|| prepares != (owner != null && owner.requiresOffensiveShots()) || PlayerNativeEvidence.directShotFlags(weapon) != flags
			|| preparation != null && preparation.item().getCount() != preparation.count()) { return UNCERTAIN; }
		for (var item : stock)
		{
			if (!enabled.contains(item.id()) || player.getInventory().getItemByItemId(item.id()) != item.item()
				|| item.item() != null && item.item().getCount() != item.count()) { return UNCERTAIN; }
		}
		stock.sort(Comparator.comparingInt(AutoItem::id));
		return new Capture(Status.KNOWN, new State(weapon, flags, prepares, preparation, List.copyOf(stock),
			PlayerNativeEvidence.directShotMode(projected, magic)));
	}

	private static int cost(Weapon weapon, boolean magic) { return magic ? weapon.getSpiritShotCount() : weapon.getSoulShotCount(); }

	private static boolean validCost(Weapon weapon, EtcItem shot, boolean magic, int cost)
	{
		return cost > 0 && shot.getSkills() != null && shot.getSkills().length > 0
			&& (magic || weapon.getReducedSoulShot() <= 0 || weapon.getReducedSoulShotChance() <= 0);
	}

	private static int mask(IItemHandler handler, boolean magic)
	{
		if (handler == null) { return 0; }
		return switch (handler.getClass().getName())
		{
			case STOCK_HANDLERS + "SoulShots" -> magic ? 0 : 1;
			case STOCK_HANDLERS + "SpiritShot" -> magic ? 2 : 0;
			case STOCK_HANDLERS + "BlessedSpiritShot" -> magic ? 4 : 0;
			default -> 0;
		};
	}
}
