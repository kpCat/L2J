package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence.DirectShot;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.ActionType;
import org.l2jmobius.gameserver.model.item.type.WeaponType;

/** Payment phases for one exact stock shot channel in single-hit solo combat. */
final class PhantomReserveShots055
{
	static final String MODEL = "solo-scalar-shot-reserve/055/1";
	// Each action can consume one charge. Basic recharge and timed-cast finalizers can leave one carried out.
	static final int ABUNDANT_USES = PhantomCombatScalarTraining.MAX_ACTIONS + 1;
	static final long ABUNDANT_KEY = -1;

	private PhantomReserveShots055() { }

	static boolean supported(WeaponType type)
	{
		return switch (type)
		{
			case SWORD, BLUNT, DAGGER, ANCIENTSWORD, RAPIER -> true;
			default -> false;
		};
	}

	record Stock(DirectShot mode, int itemId, Item item, Channel state)
	{
		int cost() { return state == null ? 0 : state.cost(); }
		long keyCount() { return state == null ? 0 : state.keyCount(); }
		String flags() { return state == null ? "-" : (state.auto() ? "a" : "-") + (state.charged() ? "c" : "-"); }
	}

	private static final Stock NONE = new Stock(DirectShot.NONE, 0, null, null);

	record Regime(PlayerNativeWork.Owner owner, boolean prepares, Stock physical, Stock magic)
	{
		PhantomShotSimIndex.Key key(int classId, int level, int weapon, int npc, String mechanics, PhantomShotSimIndex.Bands bands)
		{
			return PhantomReserveShots055.key(classId, level, weapon, npc, mechanics, prepares, physical, magic, bands);
		}
	}

	static PhantomShotSimIndex.Key key(int classId, int level, int weapon, int npc, String mechanics, boolean prepares,
		Stock physical, Stock magic, PhantomShotSimIndex.Bands bands)
	{
		return new PhantomShotSimIndex.Key(classId, level, weapon, npc,
			digest(MODEL + '/' + mechanics + '/' + prepares + '/' + physical.flags() + '/' + magic.flags()),
			physical.mode(), magic.mode(), physical.itemId(), physical.cost(), physical.keyCount(),
			magic.itemId(), magic.cost(), magic.keyCount(), bands);
	}

	/** Capture the existing stocks and flags. Ambiguous native handler order or a future alternate stock is refused. */
	static Regime capture(Player player, Item held, Weapon weapon, PlayerNativeWork.Owner owner, PhantomPaidCombatProjection.Mechanics facts)
	{
		return capture(player, held, weapon, owner, facts, false);
	}

	static Regime capture(Player player, Item held, Weapon weapon, PlayerNativeWork.Owner owner, PhantomPaidCombatProjection.Mechanics facts,
		boolean direct)
	{
		return capture(player, held, weapon, owner, facts.stock(), mode ->
			direct || facts.actions().values().stream().anyMatch(model -> model.damage().containsKey(mode)));
	}

	static Regime capture(Player player, Item held, Weapon weapon, PlayerNativeWork.Owner owner,
		Map<DirectShot, PhantomPaidCombatProjection.Reserve> stock, Predicate<DirectShot> supported)
	{
		if (player.getAutoSoulShot().size() > 2) { return null; }
		final Set<Integer> auto = Set.copyOf(player.getAutoSoulShot());
		final int flags = PlayerNativeEvidence.directShotFlags(held);
		if ((flags & 6) == 6) { return null; }
		final boolean prepares = owner.requiresOffensiveShots();
		final var physical = captureChannel(player, weapon, stock, auto, flags, prepares, false, supported);
		final var magic = captureChannel(player, weapon, stock, auto, flags, prepares, true, supported);
		if (physical == null || magic == null || physical == NONE && magic == NONE) { return null; }
		if (physical != NONE && magic != NONE && (missingAutoStock(physical) || missingAutoStock(magic))) { return null; }
		final int actualAuto = (physical.state() != null && physical.state().auto() ? 1 : 0) + (magic.state() != null && magic.state().auto() ? 1 : 0);
		return actualAuto == auto.size() && auto.equals(player.getAutoSoulShot()) && PlayerNativeEvidence.directShotFlags(held) == flags
			&& player.getActiveWeaponInstance() == held && player.getNativeWorkOwner() == owner && owner.requiresOffensiveShots() == prepares
			? new Regime(owner, prepares, physical, magic) : null;
	}

	private static boolean missingAutoStock(Stock stock) { return stock.state().auto() && stock.item() == null; }

	static boolean matches(Player actor, Stock stock, Channel expected)
	{
		if (expected == null) { return true; }
		final var item = actor.getInventory().getItemByItemId(stock.itemId());
		final int flags = PlayerNativeEvidence.directShotFlags(actor.getActiveWeaponInstance());
		final var charged = PlayerNativeEvidence.directShotMode(flags, stock.mode() != DirectShot.SS);
		return (expected.count() == 0 ? item == null : item != null && item == stock.item() && item.getCount() == expected.count())
			&& actor.getAutoSoulShot().contains(stock.itemId()) == expected.auto()
			&& charged == (expected.charged() ? stock.mode() : DirectShot.NONE);
	}

	static int flag(Stock stock, Channel channel)
	{
		if (channel == null || !channel.charged()) { return 0; }
		return switch (stock.mode())
		{
			case SS -> 1;
			case SPS -> 2;
			case BSS -> 4;
			case NONE -> 0;
		};
	}

	private static Stock captureChannel(Player player, Weapon weapon, Map<DirectShot, PhantomPaidCombatProjection.Reserve> stock,
		Set<Integer> auto, int flags, boolean prepares, boolean magic, Predicate<DirectShot> supported)
	{
		final var action = magic ? ActionType.SPIRITSHOT : ActionType.SOULSHOT;
		final var charged = PlayerNativeEvidence.directShotMode(flags, magic);
		int id = 0;
		for (int enabled : auto)
		{
			final var template = ItemData.getInstance().getTemplate(enabled);
			if (template == null) { return null; }
			if (template.getDefaultAction() != action) { continue; }
			if (id != 0) { return null; }
			id = enabled;
		}
		if (prepares)
		{
			for (var item : player.getInventory().getItems())
			{
				final var template = item.getTemplate();
				if (item.getCount() <= 0 || template.getDefaultAction() != action || template.getCrystalType() != weapon.getCrystalTypePlus()) { continue; }
				if (id != 0 && id != item.getId()) { return null; }
				id = item.getId();
			}
		}
		if (id == 0 && charged == DirectShot.NONE) { return NONE; }
		if (id == 0)
		{
			final var canonical = stock.get(charged);
			if (canonical == null) { return null; }
			id = canonical.item();
		}
		if (!(ItemData.getInstance().getTemplate(id) instanceof org.l2jmobius.gameserver.model.item.EtcItem template)
			|| template.getCrystalTypePlus() != weapon.getCrystalTypePlus() || template.getDefaultAction() != action) { return null; }
		final var handler = ItemHandler.getInstance().getHandler(template);
		if (handler == null) { return null; }
		final var mode = switch (handler.getClass().getName())
		{
			case "handlers.items.SoulShots" -> DirectShot.SS;
			case "handlers.items.SpiritShot" -> DirectShot.SPS;
			case "handlers.items.BlessedSpiritShot" -> DirectShot.BSS;
			default -> DirectShot.NONE;
		};
		final var source = stock.get(mode);
		if (source == null || source.item() != id || charged != DirectShot.NONE && charged != mode
			|| magic != (mode != DirectShot.SS) || !supported.test(mode)) { return null; }
		final var item = player.getInventory().getItemByItemId(id);
		if (item != null && (item.getTemplate() != template || item.getOwnerId() != player.getObjectId()
			|| !player.getInventory().canManipulateWithItemId(id))) { return null; }
		return new Stock(mode, id, item, new Channel(item == null ? 0 : item.getCount(), source.price(), auto.contains(id), charged != DirectShot.NONE));
	}

	record Channel(long count, int cost, boolean auto, boolean charged)
	{
		Channel
		{
			if (count < 0 || cost <= 0) { throw new IllegalArgumentException("Invalid stock shot count or cost"); }
		}

		long keyCount() { return count / cost >= ABUNDANT_USES ? ABUNDANT_KEY : count; }

		/** The ordinary PlayerNativeWork hook prepares without changing auto settings. */
		Channel prepare(boolean ownerPrepares)
		{
			return ownerPrepares && !charged && count >= cost ? charge() : this;
		}

		/** An ordinary melee miss retains a charged SS. Its callback still runs auto recharge. */
		Channel afterBasic(boolean hit)
		{
			return (hit ? clear() : this).autoCharge();
		}

		Channel beforeSkillImpact() { return autoCharge(); }

		Channel afterSkillImpact() { return clear(); }

		/** Creature.advanceMagicHit increments the counter even for a single timed hit. */
		Channel finishSkill(boolean timedCast) { return timedCast ? autoCharge() : this; }

		Channel afterOtherRecharge() { return auto && count == 0 ? new Channel(0, cost, false, charged) : this; }

		private Channel autoCharge()
		{
			// Player.rechargeShots removes an exhausted stack before calling the handler.
			if (!auto) { return this; }
			if (count == 0) { return new Channel(0, cost, false, charged); }
			if (charged) { return this; }
			return count >= cost ? charge() : new Channel(count, cost, false, false);
		}

		private Channel charge() { return new Channel(count - cost, cost, auto, true); }
		private Channel clear() { return charged ? new Channel(count, cost, auto, false) : this; }
	}
}
