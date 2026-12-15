/*
 * Copyright (c) 2013 L2jMobius
 * 
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * 
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 * 
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR
 * IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package org.l2jmobius.gameserver.model.item.instance;

import static org.l2jmobius.gameserver.model.itemcontainer.Inventory.ADENA_ID;
import static org.l2jmobius.gameserver.model.itemcontainer.Inventory.MAX_ADENA;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.util.StringUtil;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.OlympiadConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.TransmogConfig;
import org.l2jmobius.gameserver.data.xml.EnchantItemOptionsData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.OptionData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.managers.CursedWeaponsManager;
import org.l2jmobius.gameserver.managers.IdManager;
import org.l2jmobius.gameserver.managers.ItemsOnGroundManager;
import org.l2jmobius.gameserver.managers.MercTicketManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.WorldObject;
import org.l2jmobius.gameserver.model.WorldRegion;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeEvidence;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.enums.creature.InstanceType;
import org.l2jmobius.gameserver.model.events.EventDispatcher;
import org.l2jmobius.gameserver.model.events.EventType;
import org.l2jmobius.gameserver.model.events.holders.actor.player.OnPlayerAugment;
import org.l2jmobius.gameserver.model.events.holders.actor.player.inventory.OnPlayerItemDrop;
import org.l2jmobius.gameserver.model.events.holders.actor.player.inventory.OnPlayerItemPickup;
import org.l2jmobius.gameserver.model.events.holders.item.OnItemBypassEvent;
import org.l2jmobius.gameserver.model.events.holders.item.OnItemTalk;
import org.l2jmobius.gameserver.model.item.Armor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.ItemTemplate;
import org.l2jmobius.gameserver.model.item.Weapon;
import org.l2jmobius.gameserver.model.item.enums.BodyPart;
import org.l2jmobius.gameserver.model.item.enums.ItemLocation;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.holders.DropProtection;
import org.l2jmobius.gameserver.model.item.holders.Elementals;
import org.l2jmobius.gameserver.model.item.type.EtcItemType;
import org.l2jmobius.gameserver.model.item.type.ItemType;
import org.l2jmobius.gameserver.model.options.Augmentation;
import org.l2jmobius.gameserver.model.options.EnchantOptions;
import org.l2jmobius.gameserver.model.options.Options;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.model.stats.functions.AbstractFunction;
import org.l2jmobius.gameserver.model.variables.ItemVariables;
import org.l2jmobius.gameserver.network.SystemMessageId;
import org.l2jmobius.gameserver.network.serverpackets.DropItem;
import org.l2jmobius.gameserver.network.serverpackets.GetItem;
import org.l2jmobius.gameserver.network.serverpackets.InventoryUpdate;
import org.l2jmobius.gameserver.network.serverpackets.SpawnItem;
import org.l2jmobius.gameserver.network.serverpackets.StatusUpdate;
import org.l2jmobius.gameserver.network.serverpackets.SystemMessage;
import org.l2jmobius.gameserver.taskmanagers.ItemLifeTimeTaskManager;
import org.l2jmobius.gameserver.taskmanagers.ItemManaTaskManager;
import org.l2jmobius.gameserver.util.GMAudit;

/**
 * This class manages items.
 * @version $Revision: 1.4.2.1.2.11 $ $Date: 2005/03/31 16:07:50 $
 */
public class Item extends WorldObject
{
	private static final Logger LOGGER = Logger.getLogger(Item.class.getName());
	private static final Logger LOG_ITEMS = Logger.getLogger("item");
	
	/** Owner */
	private int _ownerId;
	private Player _owner;
	
	/** ID of who dropped the item last, used for knownlist */
	private int _dropperObjectId = 0;
	
	/** Quantity of the item */
	private volatile long _count;
	/** Initial Quantity of the item */
	private long _initCount;
	/** Remaining time (in miliseconds) */
	private long _time;
	/** Quantity of the item can decrease */
	private boolean _decrease = false;
	
	/** ID of the item */
	private final int _itemId;
	
	/** ItemTemplate associated to the item */
	private final ItemTemplate _itemTemplate;
	
	/** Location of the item : Inventory, PaperDoll, WareHouse */
	private ItemLocation _loc;
	
	/** Slot where item is stored : Paperdoll slot, inventory order ... */
	private int _locData;
	
	/** Level of enchantment of the item */
	private int _enchantLevel;
	
	/** Wear Item */
	private boolean _wear;
	
	/** Augmented Item */
	private Augmentation _augmentation = null;
	
	/** Shadow item */
	private int _mana = -1;
	private boolean _consumingMana = false;
	
	/** Custom item types (used loto, race tickets) */
	private int _type1;
	private int _type2;
	
	private long _dropTime;
	
	private boolean _published = false;
	
	private boolean _protected;
	
	public static final int UNCHANGED = 0;
	public static final int ADDED = 1;
	public static final int REMOVED = 3;
	public static final int MODIFIED = 2;
	
	// @formatter:off
	public static final int[] DEFAULT_ENCHANT_OPTIONS = { 0, 0, 0 };
	// @formatter:on
	
	private int _lastChange = 2; // 1 ??, 2 modified, 3 removed
	private boolean _existsInDb; // if a record exists in DB.
	private boolean _storedInDb; // if DB data is up-to-date.
	private volatile boolean _countTransactionUncertain;
	private volatile boolean _warehouseTransferPending;
	private boolean _warehouseRetainsAdena;
	private long _warehouseAdenaCredits;
	private volatile long _pendingInventoryDebitBase = -1;
	private volatile boolean _committedInventoryRemoval;
	
	private final ReentrantLock _dbLock = new ReentrantLock();
	
	private Elementals[] _elementals = null;
	
	private ScheduledFuture<?> _itemLootShedule = null;
	
	private final DropProtection _dropProtection = new DropProtection();
	
	private int _shotsMask = 0;
	
	private final List<Options> _enchantOptions = new ArrayList<>();
	
	/**
	 * Constructor of the Item from the objectId and the itemId.
	 * @param objectId : int designating the ID of the object in the world
	 * @param itemId : int designating the ID of the item
	 */
	public Item(int objectId, int itemId)
	{
		super(objectId);
		setInstanceType(InstanceType.Item);
		_itemId = itemId;
		_itemTemplate = ItemData.getInstance().getTemplate(itemId);
		if ((_itemId == 0) || (_itemTemplate == null))
		{
			throw new IllegalArgumentException();
		}
		
		super.setName(_itemTemplate.getName());
		setCount(1);
		_loc = ItemLocation.VOID;
		_type1 = 0;
		_type2 = 0;
		_dropTime = 0;
		_mana = _itemTemplate.getDuration();
		_time = _itemTemplate.getTime() == -1 ? -1 : System.currentTimeMillis() + (_itemTemplate.getTime() * 60 * 1000);
		_enchantLevel = 0;
		scheduleLifeTimeTask();
	}
	
	/**
	 * Constructor of the Item from the objetId and the description of the item given by the Item.
	 * @param objectId : int designating the ID of the object in the world
	 * @param itemTemplate : Item containing informations of the item
	 */
	public Item(int objectId, ItemTemplate itemTemplate)
	{
		super(objectId);
		setInstanceType(InstanceType.Item);
		_itemId = itemTemplate.getId();
		_itemTemplate = itemTemplate;
		if (_itemId == 0)
		{
			throw new IllegalArgumentException();
		}
		
		super.setName(_itemTemplate.getName());
		setCount(1);
		_loc = ItemLocation.VOID;
		_mana = _itemTemplate.getDuration();
		_time = _itemTemplate.getTime() == -1 ? -1 : System.currentTimeMillis() + (_itemTemplate.getTime() * 60 * 1000);
		scheduleLifeTimeTask();
	}
	
	/**
	 * Constructor overload.<br>
	 * Sets the next free object ID in the ID factory.
	 * @param itemId the item template ID
	 */
	public Item(int itemId)
	{
		this(IdManager.getInstance().getNextId(), itemId);
	}

	/** Creates a temporary item for an explicitly opted-in, database-free Academy inventory. */
	public static Item createTransientInventoryItem(ItemTemplate template, Player owner)
	{
		if (!PlayerNativeWork.transientInventory(owner) || template.isPetItem())
		{
			throw new IllegalStateException("ACADEMY_TRANSIENT_INVENTORY_ITEM_SCOPE");
		}
		final int objectId = IdManager.getInstance().getNextId();
		try
		{
			return new Item(objectId, template)
			{
				@Override
				public void updateDatabase(boolean force)
				{
					// This item belongs to an isolated, non-persistent inventory.
				}

				@Override
				public void setElementAttr(byte element, int value)
				{
					((Item) this).applyAttribute(element, value);
				}

				@Override
				public void stopAllTasks()
				{
					super.stopAllTasks();
					if (isShadowItem())
					{
						ItemManaTaskManager.getInstance().remove(this);
					}
				}
			};
		}
		catch (RuntimeException | Error failure)
		{
			IdManager.getInstance().releaseId(objectId);
			throw failure;
		}
	}
	
	/**
	 * Remove a Item from the world and send server->client GetItem packets.<br>
	 * <br>
	 * <b><u>Actions</u>:</b><br>
	 * <li>Send a Server->Client Packet GetItem to player that pick up and its _knowPlayers member</li>
	 * <li>Remove the WorldObject from the world</li><br>
	 * <font color=#FF0000><b><u>Caution</u>: This method DOESN'T REMOVE the object from _allObjects of World </b></font><br>
	 * <br>
	 * <b><u>Example of use</u>:</b><br>
	 * <li>Do Pickup Item : Player and Pet</li><br>
	 * @param creature Character that pick up the item
	 */
	public void pickupMe(Creature creature)
	{
		final WorldRegion oldregion = getWorldRegion();
		
		// Create a server->client GetItem packet to pick up the Item
		creature.broadcastPacket(new GetItem(this, creature.getObjectId()));
		
		synchronized (this)
		{
			setSpawned(false);
		}
		
		// if this item is a mercenary ticket, remove the spawns!
		
		if (MercTicketManager.ticketCastleId(_itemId) > 0)
		{
			MercTicketManager.getInstance().removeTicket(this);
			ItemsOnGroundManager.getInstance().removeObject(this);
		}
		
		// outside of synchronized to avoid deadlocks
		// Remove the Item from the world
		World.getInstance().removeVisibleObject(this, oldregion);
		setWorldRegion(null);
		
		// Notify to scripts
		if (creature.isPlayer())
		{
			if (EventDispatcher.getInstance().hasListener(EventType.ON_PLAYER_ITEM_PICKUP, getTemplate()))
			{
				EventDispatcher.getInstance().notifyEventAsync(new OnPlayerItemPickup(creature.asPlayer(), this), getTemplate());
			}
			else if (EventDispatcher.getInstance().hasListener(EventType.ON_PLAYER_ITEM_PICKUP, creature.asPlayer()))
			{
				EventDispatcher.getInstance().notifyEventAsync(new OnPlayerItemPickup(creature.asPlayer(), this), creature.asPlayer());
			}
		}
	}
	
	/**
	 * Sets the ownerID of the item
	 * @param process : ItemProcessType identifier of process triggering this action
	 * @param ownerId : int designating the ID of the owner
	 * @param creator : Player Player requesting the item creation
	 * @param reference : Object Object referencing current action like NPC selling item or previous item in transformation
	 */
	public void setOwnerId(ItemProcessType process, int ownerId, Player creator, Object reference)
	{
		setOwnerId(ownerId);
		
		if ((GeneralConfig.LOG_ITEMS && ((!GeneralConfig.LOG_ITEMS_SMALL_LOG) && (!GeneralConfig.LOG_ITEMS_IDS_ONLY))) || (GeneralConfig.LOG_ITEMS_SMALL_LOG && (_itemTemplate.isEquipable() || (_itemTemplate.getId() == ADENA_ID))) || (GeneralConfig.LOG_ITEMS_IDS_ONLY && GeneralConfig.LOG_ITEMS_IDS_LIST.contains(_itemTemplate.getId())))
		{
			if (_enchantLevel > 0)
			{
				LOG_ITEMS.info(StringUtil.concat("SETOWNER:", String.valueOf(process), ", item ", String.valueOf(getObjectId()), ":+", String.valueOf(_enchantLevel), " ", _itemTemplate.getName(), "(", String.valueOf(_count), "), ", String.valueOf(creator), ", ", String.valueOf(reference)));
			}
			else
			{
				LOG_ITEMS.info(StringUtil.concat("SETOWNER:", String.valueOf(process), ", item ", String.valueOf(getObjectId()), ":", _itemTemplate.getName(), "(", String.valueOf(_count), "), ", String.valueOf(creator), ", ", String.valueOf(reference)));
			}
		}
		
		if ((creator != null) && creator.isGM() && GeneralConfig.GMAUDIT)
		{
			final String targetName = (creator.getTarget() != null ? creator.getTarget().getName() : "no-target");
			String referenceName = "no-reference";
			if (reference instanceof WorldObject)
			{
				referenceName = ((WorldObject) reference).getName() != null ? ((WorldObject) reference).getName() : "no-name";
			}
			else if (reference instanceof String)
			{
				referenceName = (String) reference;
			}
			
			GMAudit.logAction(creator.toString(), StringUtil.concat(String.valueOf(process), "(id: ", String.valueOf(_itemId), " name: ", getName(), ")"), targetName, StringUtil.concat("Object referencing this action is: ", referenceName));
		}
	}
	
	/**
	 * Sets the ownerID of the item
	 * @param ownerId : int designating the ID of the owner
	 */
	public void setOwnerId(int ownerId)
	{
		if (ownerId == _ownerId)
		{
			return;
		}
		
		// Remove any inventory skills from the old owner.
		removeSkillsFromOwner();
		
		_owner = null;
		_ownerId = ownerId;
		_storedInDb = false;
		
		// Give any inventory skills to the new owner only if the item is in inventory
		// else the skills will be given when location is set to inventory.
		giveSkillsToOwner();
	}
	
	/**
	 * Returns the ownerID of the item
	 * @return int : ownerID of the item
	 */
	public int getOwnerId()
	{
		return _ownerId;
	}
	
	/**
	 * Sets the location of the item
	 * @param loc : ItemLocation (enumeration)
	 */
	public void setItemLocation(ItemLocation loc)
	{
		setItemLocation(loc, 0, true);
	}
	
	/**
	 * Sets the location of the item
	 * @param loc : ItemLocation (enumeration)
	 * @param locData : int designating the slot where the item is stored or the village for freights
	 */
	public void setItemLocation(ItemLocation loc, int locData)
	{
		setItemLocation(loc, locData, true);
	}
	
	/**
	 * Sets the location of the item.<br>
	 * <u><i>Remark :</i></u> If loc and loc_data different from database, say datas not up-to-date
	 * @param loc : ItemLocation (enumeration)
	 * @param locData : int designating the slot where the item is stored or the village for freights
	 * @param checkSkills : boolean used to remove or give skills to owner.
	 */
	public void setItemLocation(ItemLocation loc, int locData, boolean checkSkills)
	{
		if ((loc == _loc) && (locData == _locData))
		{
			return;
		}
		
		if (checkSkills)
		{
			// Remove any inventory skills from the old owner.
			removeSkillsFromOwner();
		}
		
		_loc = loc;
		_locData = locData;
		_storedInDb = false;
		
		if (checkSkills)
		{
			// Give any inventory skills to the new owner only if the item is in inventory
			// else the skills will be given when location is set to inventory.
			giveSkillsToOwner();
		}
	}
	
	public ItemLocation getItemLocation()
	{
		return _loc;
	}
	
	/**
	 * Sets the quantity of the item.
	 * @param count the new count to set
	 */
	public void setCount(long count)
	{
		_dbLock.lock();
		try
		{
			if (_countTransactionUncertain || _warehouseTransferPending) { throw new IllegalStateException("Item count transaction requires confirmation."); }
			if (_count == count)
			{
				return;
			}
			_count = count >= -1 ? count : 0;
			_storedInDb = false;
		}
		finally { _dbLock.unlock(); }
	}

	/** The full-stack destruction path uses the same count lock as partial native debits. */
	public void clearCountForDestruction(ItemProcessType process, Player actor)
	{
		if (actor == null || !PlayerNativeEvidence.observesResourceWrites())
		{
			setCount(0);
			return;
		}

		_dbLock.lock();
		try
		{
			final long before = _count;
			setCount(0);
			final var owner = before > 0 && _count == 0 ? currentDebitOwner(actor) : null;
			if (owner != null)
			{
				owner.evidence().itemDestroyed(actor.getObjectId(), owner.epoch(), getObjectId(), _itemId, before, process, _loc);
			}
		}
		finally { _dbLock.unlock(); }
	}

	private PlayerNativeWork.Owner currentDebitOwner(Player actor)
	{
		if (actor == null || _ownerId != actor.getObjectId()) { return null; }
		final var owner = actor.getNativeWorkOwner();
		return owner != null && owner.player() == actor && owner.isCurrent() && PlayerNativeWork.current(owner) != null && owner.evidence() != null ? owner : null;
	}
	
	/**
	 * @return Returns the count.
	 */
	public long getCount()
	{
		return _count;
	}

	@FunctionalInterface
	public interface CountTransaction<T>
	{
		T run(Connection connection) throws Exception;
	}

	@FunctionalInterface
	public interface CountReadback<T>
	{
		/** A non-null result authorizes publication of the exact durable count. */
		T verify(Connection connection, long durableCount) throws Exception;
	}

	/** Resolve the owned stack only after the caller's receipt and durable count agree. */
	public synchronized <T> T reconcileCountTransaction(int ownerId, long before, long after, CountReadback<T> readback) throws Exception
	{
		_dbLock.lock();
		try
		{
			if (_pendingInventoryDebitBase < 0 || _pendingInventoryDebitBase != after || _loc != ItemLocation.INVENTORY || _ownerId != ownerId) { return null; }
			final long earned = _count - _pendingInventoryDebitBase;
			final boolean removesStack = _itemId != ADENA_ID && after == 0;
			final long durable;
			final T verified;
			try (Connection connection = DatabaseFactory.getConnection())
			{
				connection.setAutoCommit(false);
				try (var query = connection.prepareStatement("SELECT owner_id,item_id,count,loc FROM items WHERE object_id=? FOR UPDATE"))
				{
					query.setInt(1, getObjectId());
					try (var rows = query.executeQuery())
					{
						if (rows.next())
						{
							if (rows.getInt(1) != _ownerId || rows.getInt(2) != _itemId || !"INVENTORY".equals(rows.getString(4))) { return null; }
							durable = rows.getLong(3);
							if (removesStack && durable == 0) { return null; }
						}
						else
						{
							if (!removesStack) { return null; }
							durable = 0;
						}
					}
				}
				if (durable != before && durable != after) { return null; }
				verified = readback.verify(connection, durable);
				if (verified == null) { return null; }
				connection.commit();
			}
			final long maximum = _itemId == ADENA_ID ? MAX_ADENA : Long.MAX_VALUE;
			_count = durable + Math.min(earned, maximum - durable);
			_existsInDb = !removesStack || durable > 0;
			_committedInventoryRemoval = !_existsInDb && _count == 0;
			_storedInDb = _existsInDb && _count == durable;
			_countTransactionUncertain = false;
			_pendingInventoryDebitBase = -1;
			setLastChange(MODIFIED);
			return verified;
		}
		finally { _dbLock.unlock(); }
	}

	/**
	 * Narrow native currency bridge: count and the caller's durable receipt commit together.
	 * No native mutation is published before commit. An unknown commit blocks this instance
	 * until native reload, which reads both the receipt and authoritative item row.
	 */
	public synchronized <T> T transactCount(long delta, CountTransaction<T> transaction) throws Exception
	{
		return transactCount(delta, transaction, false, 0, 0, null);
	}

	/** Hold this exact stack on an unconfirmed debit while native earnings can still accrue. */
	public synchronized <T> T transactRecoverableAdenaDebit(long debit, CountTransaction<T> transaction) throws Exception
	{
		if (_itemId != ADENA_ID || debit <= 0) { throw new IllegalArgumentException("Owned Adena debit required."); }
		return transactCount(-debit, transaction, true, 0, 0, null);
	}

	public boolean hasPendingAdenaDebit()
	{
		return _itemId == ADENA_ID && _pendingInventoryDebitBase >= 0;
	}

	public synchronized <T> T transactRecoverableInventoryDebit(int ownerId, long expectedCount, long debit, CountTransaction<T> transaction) throws Exception
	{
		return transactRecoverableInventoryDebit(ownerId, expectedCount, debit, null, transaction);
	}

	public synchronized <T> T transactRecoverableInventoryDebit(int ownerId, long expectedCount, long debit,
		CountTransaction<Void> lockAuthority, CountTransaction<T> transaction) throws Exception
	{
		if (ownerId <= 0 || debit <= 0 || expectedCount < debit)
		{
			throw new IllegalArgumentException("An exact owned inventory stack is required.");
		}
		return transactCount(-debit, transaction, true, ownerId, expectedCount, lockAuthority);
	}

	/** Require the durable currency preimage without flushing a dirty native stack before the receipt transaction. */
	public synchronized <T> T transactExactRecoverableAdenaDebit(int ownerId, long expectedCount, long debit,
		CountTransaction<Void> lockAuthority, CountTransaction<T> transaction) throws Exception
	{
		if (_itemId != ADENA_ID || ownerId <= 0 || debit <= 0 || expectedCount <= debit)
		{
			throw new IllegalArgumentException("An exact owned Adena debit with remaining currency is required.");
		}
		return transactCount(-debit, transaction, true, ownerId, expectedCount, java.util.Objects.requireNonNull(lockAuthority));
	}

	public boolean blocksInventoryDebit()
	{
		return _pendingInventoryDebitBase >= 0 || _committedInventoryRemoval || _warehouseTransferPending || _countTransactionUncertain;
	}

	public boolean isCommittedInventoryRemoval()
	{
		return _committedInventoryRemoval;
	}

	/** Hold late credits on a surviving stack. A possibly consumed stack must keep its retired identity. */
	public boolean tryCreditContainerStack(ItemProcessType process, long count, Player actor, Object reference, BooleanSupplier stillInContainer)
	{
		_dbLock.lock();
		try
		{
			if (_committedInventoryRemoval || _itemId != ADENA_ID && _pendingInventoryDebitBase == 0
				|| !stillInContainer.getAsBoolean()) { return false; }
			if (_warehouseTransferPending)
			{
				if (!_warehouseRetainsAdena || count <= 0) { return false; }
				_warehouseAdenaCredits += Math.min(count, MAX_ADENA - _warehouseAdenaCredits);
				return true;
			}
			changeCount(process, count, actor, reference);
			return true;
		}
		finally { _dbLock.unlock(); }
	}

	private <T> T transactCount(long delta, CountTransaction<T> transaction, boolean recoverableDebit, int expectedOwner, long expectedCount, CountTransaction<Void> lockAuthority) throws Exception
	{
		_dbLock.lock();
		try
		{
			if (_countTransactionUncertain || _committedInventoryRemoval || _warehouseTransferPending || !isStackable() || _loc != ItemLocation.INVENTORY || _ownerId <= 0 || delta == 0)
			{
				throw new IllegalStateException("Currency instance unavailable for transaction.");
			}
			if (expectedOwner != 0 && (_ownerId != expectedOwner || _count != expectedCount))
			{
				throw new IllegalStateException("Native inventory debit preimage changed.");
			}
			final boolean itemDebit = recoverableDebit && _itemId != ADENA_ID;
			final boolean exactStack = itemDebit || lockAuthority != null;
			if (exactStack && (_itemTemplate.isEquipable() || _wear || _augmentation != null || _elementals != null
				|| _type1 != 0 || _type2 != 0 || _enchantLevel != 0 || _mana > 0 || _time > 0))
			{
				throw new IllegalStateException("Native item debit requires a plain stack.");
			}
			final long next = Math.addExact(_count, delta);
			final boolean removesStack = itemDebit && next == 0;
			if (next < 0 || (_itemId == ADENA_ID && next > MAX_ADENA)) { throw new IllegalArgumentException("Currency count outside native limits."); }
			// A stock save may have left this stack dirty. An item fee must observe its durable
			// preimage before writing anything. A later native inventory save can make it eligible.
			if (!exactStack) { updateDatabase(true); }
			boolean committing = false;
			final T result;
			try (Connection connection = DatabaseFactory.getConnection())
			{
				connection.setAutoCommit(false);
				try
				{
					if (lockAuthority != null) { lockAuthority.run(connection); }
					if (!_existsInDb && _count == 0)
					{
						try (var insert = connection.prepareStatement("INSERT INTO items(owner_id,object_id,item_id,count,loc,loc_data,enchant_level,mana_left,time) VALUES(?,?,?,0,'INVENTORY',0,0,?,?)"))
						{ insert.setInt(1, _ownerId); insert.setInt(2, getObjectId()); insert.setInt(3, _itemId); insert.setInt(4, _mana); insert.setLong(5, _time); insert.executeUpdate(); }
					}
					final String columns = exactStack ? "owner_id,item_id,count,loc,loc_data,enchant_level,custom_type1,custom_type2,mana_left,time" : "owner_id,item_id,count,loc";
					try (var query = connection.prepareStatement("SELECT " + columns + " FROM items WHERE object_id=? FOR UPDATE"))
					{
						query.setInt(1, getObjectId());
						try (var rows = query.executeQuery())
						{
							if (!rows.next() || rows.getInt(1) != _ownerId || rows.getInt(2) != _itemId || rows.getLong(3) != _count || !"INVENTORY".equals(rows.getString(4)))
							{ throw new IllegalStateException("Native currency preimage differs."); }
							if (exactStack && (rows.getInt(5) != _locData || rows.getInt(6) != _enchantLevel || rows.getInt(7) != _type1
								|| rows.getInt(8) != _type2 || rows.getInt(9) != _mana || rows.getLong(10) != _time))
							{ throw new IllegalStateException("Native fee stack attributes differ."); }
						}
					}
					if (exactStack) { requirePlainStackRows(connection); }
					if (removesStack)
					{
						try (var delete = connection.prepareStatement("DELETE FROM items WHERE object_id=?"))
						{
							delete.setInt(1, getObjectId());
							if (delete.executeUpdate() != 1) { throw new IllegalStateException("Inventory fee row changed."); }
						}
					}
					else
					{
						try (var update = connection.prepareStatement("UPDATE items SET count=? WHERE object_id=?"))
						{
							update.setLong(1, next); update.setInt(2, getObjectId());
							if (update.executeUpdate() != 1) { throw new IllegalStateException("Currency row changed."); }
						}
					}
					result = transaction.run(connection);
					committing = true;
					connection.commit();
				}
				catch (Exception failure)
				{
					if (committing) { _countTransactionUncertain = true; }
					try { connection.rollback(); } catch (Exception rollback) { failure.addSuppressed(rollback); }
					throw failure;
				}
			}
			catch (Exception failure)
			{
				if (committing && recoverableDebit)
				{
					_countTransactionUncertain = true;
					_count = next;
					_pendingInventoryDebitBase = next;
				}
				throw failure;
			}
			_count = next;
			_existsInDb = !removesStack;
			_storedInDb = !removesStack;
			_committedInventoryRemoval = removesStack;
			setLastChange(MODIFIED);
			return result;
		}
		finally { _dbLock.unlock(); }
	}

	private void requirePlainStackRows(Connection connection) throws SQLException
	{
		for (String query : new String[]
		{
			"SELECT itemId FROM item_attributes WHERE itemId=? FOR UPDATE",
			"SELECT itemId FROM item_elementals WHERE itemId=? FOR UPDATE",
			"SELECT id FROM item_variables WHERE id=? FOR UPDATE"
		})
		{
			try (var statement = connection.prepareStatement(query))
			{
				statement.setInt(1, getObjectId());
				try (var rows = statement.executeQuery())
				{
					if (rows.next()) { throw new SQLException("Native fee stack has durable item metadata."); }
				}
			}
		}
	}

	/** Two owned native stacks and a durable caller receipt share one commit. Locks follow object ID order. */
	public static <T> T transactCounts(Item source, long debit, Item target, long credit, CountTransaction<T> transaction) throws Exception
	{
		if (source == null || target == null || source == target || debit <= 0 || credit <= 0) { throw new IllegalArgumentException("Invalid native stack exchange."); }
		final Item first = source.getObjectId() < target.getObjectId() ? source : target;
		final Item second = first == source ? target : source;
		// Native transfer/destroy validates counts under the item monitor before taking its dbLock.
		// Hold those monitors too, otherwise its prechecked count could race the paired publication.
		synchronized (first)
		{
			synchronized (second) { return transactCountsLocked(source, debit, target, credit, first, second, transaction); }
		}
	}
	private static <T> T transactCountsLocked(Item source, long debit, Item target, long credit, Item first, Item second, CountTransaction<T> transaction) throws Exception
	{
		first._dbLock.lock(); second._dbLock.lock();
		try
		{
			if (source._ownerId <= 0 || source._ownerId != target._ownerId || source._loc != ItemLocation.INVENTORY || target._loc != ItemLocation.INVENTORY
				|| !source.isStackable() || !target.isStackable() || source._countTransactionUncertain || target._countTransactionUncertain
				|| source._committedInventoryRemoval || target._committedInventoryRemoval || source._warehouseTransferPending || target._warehouseTransferPending)
			{ throw new IllegalStateException("Native stack ownership or transaction state differs."); }
			final long sourceAfter = Math.subtractExact(source._count, debit), targetAfter = Math.addExact(target._count, credit);
			if (sourceAfter < 0 || (target._itemId == ADENA_ID && targetAfter > MAX_ADENA)) { throw new IllegalArgumentException("Native stack count outside limits."); }
			source.updateDatabase(true); target.updateDatabase(true);
			try (Connection connection = DatabaseFactory.getConnection())
			{
				connection.setAutoCommit(false); boolean committing = false;
				try
				{
					for (Item item : new Item[] {first, second})
					{
						if (!item._existsInDb && item._count == 0)
						{
							try (var insert = connection.prepareStatement("INSERT INTO items(owner_id,object_id,item_id,count,loc,loc_data,enchant_level,mana_left,time) VALUES(?,?,?,0,'INVENTORY',0,0,?,?)"))
							{ insert.setInt(1, item._ownerId); insert.setInt(2, item.getObjectId()); insert.setInt(3, item._itemId); insert.setInt(4, item._mana); insert.setLong(5, item._time); insert.executeUpdate(); }
						}
						try (var query = connection.prepareStatement("SELECT owner_id,item_id,count,loc FROM items WHERE object_id=? FOR UPDATE"))
						{
							query.setInt(1, item.getObjectId());
							try (var rows = query.executeQuery())
							{
								if (!rows.next() || rows.getInt(1) != item._ownerId || rows.getInt(2) != item._itemId || rows.getLong(3) != item._count || !"INVENTORY".equals(rows.getString(4)))
								{ throw new IllegalStateException("Native exchange preimage differs."); }
							}
						}
						if (item == source && sourceAfter == 0)
						{
							try (var update = connection.prepareStatement("DELETE FROM items WHERE object_id=?"))
							{ update.setInt(1, item.getObjectId()); if (update.executeUpdate() != 1) { throw new IllegalStateException("Native exchange row changed."); } }
						}
						else
						{
							try (var update = connection.prepareStatement("UPDATE items SET count=? WHERE object_id=?"))
							{ update.setLong(1, item == source ? sourceAfter : targetAfter); update.setInt(2, item.getObjectId()); if (update.executeUpdate() != 1) { throw new IllegalStateException("Native exchange row changed."); } }
						}
					}
					final T result = transaction.run(connection);
					committing = true; connection.commit();
					source._count = sourceAfter; target._count = targetAfter;
					source._storedInDb = true; target._storedInDb = true; source._existsInDb = sourceAfter > 0; target._existsInDb = true;
					source.setLastChange(MODIFIED); target.setLastChange(MODIFIED);
					return result;
				}
				catch (Exception failure)
				{
					if (committing) { source._countTransactionUncertain = true; target._countTransactionUncertain = true; }
					try { connection.rollback(); } catch (Exception rollback) { failure.addSuppressed(rollback); }
					throw failure;
				}
			}
		}
		finally { second._dbLock.unlock(); first._dbLock.unlock(); }
	}
	
	/**
	 * Sets the quantity of the item.<br>
	 * <u><i>Remark :</i></u> If loc and loc_data different from database, say datas not up-to-date
	 * @param process : ItemProcessType identifier of process triggering this action
	 * @param count : int
	 * @param creator : Player Player requesting the item creation
	 * @param reference : Object Object referencing current action like NPC selling item or previous item in transformation
	 */
	public void changeCount(ItemProcessType process, long count, Player creator, Object reference)
	{
		_dbLock.lock();
		try
		{
			if (_warehouseTransferPending) { throw new IllegalStateException("Clan warehouse item transfer requires confirmation."); }
			if (count == 0)
			{
				return;
			}

			final long old = _count;
			final long max = _itemId == ADENA_ID ? MAX_ADENA : Long.MAX_VALUE;
			if (count > 0 && (_pendingInventoryDebitBase > 0 || hasPendingAdenaDebit()))
			{
				// This is a native increment on the lower possible balance. Hold the delta until readback.
				_count += Math.min(count, max - _count);
			}
			else if ((count > 0) && (_count > (max - count)))
			{
				setCount(max);
			}
			else
			{
				setCount(_count + count);
			}

			if (_count < 0)
			{
				setCount(0);
			}

			_storedInDb = false;

			// The existing opt-in native observer needs the actual serialized count change,
			// including ItemProcessType.NONE used by stock soulshot handlers.
			if (count < 0)
			{
				final var nativeOwner = currentDebitOwner(creator);
				if (nativeOwner != null)
				{
					nativeOwner.evidence().consumed(creator.getObjectId(), nativeOwner.epoch(), getObjectId(), _itemId, old, _count, process, _loc);
				}
			}

			if ((process != null) && (process != ItemProcessType.NONE))
			{
				if ((GeneralConfig.LOG_ITEMS && ((!GeneralConfig.LOG_ITEMS_SMALL_LOG) && (!GeneralConfig.LOG_ITEMS_IDS_ONLY))) || (GeneralConfig.LOG_ITEMS_SMALL_LOG && (_itemTemplate.isEquipable() || (_itemTemplate.getId() == ADENA_ID))) || (GeneralConfig.LOG_ITEMS_IDS_ONLY && GeneralConfig.LOG_ITEMS_IDS_LIST.contains(_itemTemplate.getId())))
				{
					if (_enchantLevel > 0)
					{
						LOG_ITEMS.info(StringUtil.concat("CHANGE:", String.valueOf(process), ", item ", String.valueOf(getObjectId()), ":+", String.valueOf(_enchantLevel), " ", _itemTemplate.getName(), "(", String.valueOf(_count), "), PrevCount(", String.valueOf(old), "), ", String.valueOf(creator), ", ", String.valueOf(reference)));
					}
					else
					{
						LOG_ITEMS.info(StringUtil.concat("CHANGE:", String.valueOf(process), ", item ", String.valueOf(getObjectId()), ":", _itemTemplate.getName(), "(", String.valueOf(_count), "), PrevCount(", String.valueOf(old), "), ", String.valueOf(creator), ", ", String.valueOf(reference)));
					}
				}

				if ((creator != null) && creator.isGM() && GeneralConfig.GMAUDIT)
				{
					final String targetName = (creator.getTarget() != null ? creator.getTarget().getName() : "no-target");
					String referenceName = "no-reference";
					if (reference instanceof WorldObject)
					{
						referenceName = ((WorldObject) reference).getName() != null ? ((WorldObject) reference).getName() : "no-name";
					}
					else if (reference instanceof String)
					{
						referenceName = (String) reference;
					}

					GMAudit.logAction(creator.toString(), StringUtil.concat(String.valueOf(process), "(id: ", String.valueOf(_itemId), " objId: ", String.valueOf(getObjectId()), " name: ", getName(), " count: ", String.valueOf(count), ")"), targetName, StringUtil.concat("Object referencing this action is: ", referenceName));
				}
			}
		}
		finally { _dbLock.unlock(); }
	}

	/**
	 * Return true if item can be enchanted
	 * @return boolean
	 */
	public boolean isEnchantable()
	{
		if ((_loc == ItemLocation.INVENTORY) || (_loc == ItemLocation.PAPERDOLL))
		{
			return _itemTemplate.isEnchantable();
		}
		
		return false;
	}
	
	/**
	 * Returns if item is equipable
	 * @return boolean
	 */
	public boolean isEquipable()
	{
		return (_itemTemplate.getBodyPart() != BodyPart.NONE) && (_itemTemplate.getItemType() != EtcItemType.ARROW) && (_itemTemplate.getItemType() != EtcItemType.BOLT) && (_itemTemplate.getItemType() != EtcItemType.LURE);
	}
	
	/**
	 * Returns if item is equipped
	 * @return boolean
	 */
	public boolean isEquipped()
	{
		return (_loc == ItemLocation.PAPERDOLL) || (_loc == ItemLocation.PET_EQUIP);
	}
	
	/**
	 * Returns the slot where the item is stored
	 * @return int
	 */
	public int getLocationSlot()
	{
		return _locData;
	}
	
	/**
	 * Returns the characteristics of the item.
	 * @return ItemTemplate
	 */
	public ItemTemplate getTemplate()
	{
		return _itemTemplate;
	}
	
	public int getCustomType1()
	{
		return _type1;
	}
	
	public int getCustomType2()
	{
		return _type2;
	}
	
	public void setCustomType1(int newtype)
	{
		_type1 = newtype;
	}
	
	public void setCustomType2(int newtype)
	{
		_type2 = newtype;
	}
	
	public void setDropTime(long time)
	{
		_dropTime = time;
	}
	
	public long getDropTime()
	{
		return _dropTime;
	}
	
	/**
	 * @return the type of item.
	 */
	public ItemType getItemType()
	{
		return _itemTemplate.getItemType();
	}
	
	/**
	 * Gets the item ID.
	 * @return the item ID
	 */
	@Override
	public int getId()
	{
		return _itemId;
	}
	
	/**
	 * @return the display Id of the item.
	 */
	public int getDisplayId()
	{
		return _itemTemplate.getDisplayId();
	}
	
	/**
	 * @return {@code true} if item is an EtcItem, {@code false} otherwise.
	 */
	public boolean isEtcItem()
	{
		return _itemTemplate instanceof EtcItem;
	}
	
	/**
	 * @return {@code true} if item is a Weapon/Shield, {@code false} otherwise.
	 */
	public boolean isWeapon()
	{
		return _itemTemplate instanceof Weapon;
	}
	
	/**
	 * @return {@code true} if item is an Armor, {@code false} otherwise.
	 */
	public boolean isArmor()
	{
		return _itemTemplate instanceof Armor;
	}
	
	/**
	 * @return the characteristics of the EtcItem, {@code false} otherwise.
	 */
	public EtcItem getEtcItem()
	{
		if (_itemTemplate instanceof EtcItem)
		{
			return (EtcItem) _itemTemplate;
		}
		
		return null;
	}
	
	/**
	 * @return the characteristics of the Weapon.
	 */
	public Weapon getWeaponItem()
	{
		if (_itemTemplate instanceof Weapon)
		{
			return (Weapon) _itemTemplate;
		}
		
		return null;
	}
	
	/**
	 * @return the characteristics of the Armor.
	 */
	public Armor getArmorItem()
	{
		if (_itemTemplate instanceof Armor)
		{
			return (Armor) _itemTemplate;
		}
		
		return null;
	}
	
	/**
	 * @return the quantity of crystals for crystallization.
	 */
	public int getCrystalCount()
	{
		return _itemTemplate.getCrystalCount(_enchantLevel);
	}
	
	/**
	 * @return the reference price of the item.
	 */
	public int getReferencePrice()
	{
		return _itemTemplate.getReferencePrice();
	}
	
	/**
	 * @return the name of the item.
	 */
	public String getItemName()
	{
		return _itemTemplate.getName();
	}
	
	/**
	 * @return the reuse delay of this item.
	 */
	public int getReuseDelay()
	{
		return _itemTemplate.getReuseDelay();
	}
	
	/**
	 * @return the shared reuse item group.
	 */
	public int getSharedReuseGroup()
	{
		return _itemTemplate.getSharedReuseGroup();
	}
	
	/**
	 * @return the last change of the item
	 */
	public int getLastChange()
	{
		return _lastChange;
	}
	
	/**
	 * Sets the last change of the item
	 * @param lastChange : int
	 */
	public void setLastChange(int lastChange)
	{
		_lastChange = lastChange;
	}
	
	/**
	 * Returns if item is stackable
	 * @return boolean
	 */
	public boolean isStackable()
	{
		return _itemTemplate.isStackable();
	}
	
	/**
	 * Returns if item is dropable
	 * @return boolean
	 */
	public boolean isDropable()
	{
		if (!_itemTemplate.isDropable())
		{
			return false;
		}
		
		if (isEquipable() && (getTransmogId() > 0))
		{
			return false;
		}
		
		if (isAugmented())
		{
			return PlayerConfig.ALT_ALLOW_AUGMENT_TRADE;
		}
		
		return true;
	}
	
	/**
	 * Returns if item is destroyable
	 * @return boolean
	 */
	public boolean isDestroyable()
	{
		if (!_itemTemplate.isDestroyable())
		{
			return false;
		}
		
		if (isAugmented())
		{
			return PlayerConfig.ALT_ALLOW_AUGMENT_DESTROY;
		}
		
		return true;
	}
	
	/**
	 * Returns if item is tradeable
	 * @return boolean
	 */
	public boolean isTradeable()
	{
		if (!_itemTemplate.isTradeable())
		{
			return false;
		}
		
		if (isEquipable() && (getTransmogId() > 0))
		{
			return false;
		}
		
		if (isAugmented())
		{
			return PlayerConfig.ALT_ALLOW_AUGMENT_TRADE;
		}
		
		return true;
	}
	
	/**
	 * Returns if item is sellable
	 * @return boolean
	 */
	public boolean isSellable()
	{
		if (!_itemTemplate.isSellable())
		{
			return false;
		}
		
		if (isEquipable() && (getTransmogId() > 0))
		{
			return false;
		}
		
		if (isAugmented())
		{
			return PlayerConfig.ALT_ALLOW_AUGMENT_TRADE;
		}
		
		return true;
	}
	
	/**
	 * @param isPrivateWareHouse
	 * @return if item can be deposited in warehouse or freight
	 */
	public boolean isDepositable(boolean isPrivateWareHouse)
	{
		if (!_itemTemplate.isDepositable() || isEquipped())
		{
			return false;
		}
		
		if (!isPrivateWareHouse && (!isTradeable() || isShadowItem()))
		{
			return false;
		}
		
		return true;
	}
	
	public boolean isPotion()
	{
		return _itemTemplate.isPotion();
	}
	
	public boolean isElixir()
	{
		return _itemTemplate.isElixir();
	}
	
	public boolean isScroll()
	{
		return _itemTemplate.isScroll();
	}
	
	public boolean isHeroItem()
	{
		return _itemTemplate.isHeroItem();
	}
	
	public boolean isCommonItem()
	{
		return _itemTemplate.isCommon();
	}
	
	/**
	 * Returns whether this item is pvp or not
	 * @return boolean
	 */
	public boolean isPvp()
	{
		return _itemTemplate.isPvpItem();
	}
	
	public boolean isOlyRestrictedItem()
	{
		return _itemTemplate.isOlyRestrictedItem();
	}
	
	/**
	 * @param player
	 * @param allowAdena
	 * @param allowNonTradeable
	 * @return if item is available for manipulation
	 */
	public boolean isAvailable(Player player, boolean allowAdena, boolean allowNonTradeable)
	{
		return ((!isEquipped()) // Not equipped
			&& (_itemTemplate.getType2() != ItemTemplate.TYPE2_QUEST) // Not Quest Item
			&& ((_itemTemplate.getType2() != ItemTemplate.TYPE2_MONEY) || (_itemTemplate.getType1() != ItemTemplate.TYPE1_SHIELD_ARMOR)) // not money, not shield
			&& (!player.hasSummon() || (getObjectId() != player.getSummon().getControlObjectId())) // Not Control item of currently summoned pet
			&& (player.getActiveEnchantItemId() != getObjectId()) // Not momentarily used enchant scroll
			&& (player.getActiveEnchantSupportItemId() != getObjectId()) // Not momentarily used enchant support item
			&& (player.getActiveEnchantAttrItemId() != getObjectId()) // Not momentarily used enchant attribute item
			&& (allowAdena || (_itemId != ADENA_ID)) // Not Adena
			&& ((player.getCurrentSkill() == null) || (player.getCurrentSkill().getSkill().getItemConsumeId() != _itemId)) && (!player.isCastingSimultaneouslyNow() || (player.getLastSimultaneousSkillCast() == null) || (player.getLastSimultaneousSkillCast().getItemConsumeId() != _itemId)) && (allowNonTradeable || (isTradeable() && (!((_itemTemplate.getItemType() == EtcItemType.PET_COLLAR) && player.havePetInvItems())))));
	}
	
	/**
	 * Returns the level of enchantment of the item
	 * @return int
	 */
	public int getEnchantLevel()
	{
		return _enchantLevel;
	}
	
	/**
	 * @return {@code true} if item is enchanted, {@code false} otherwise
	 */
	public boolean isEnchanted()
	{
		return _enchantLevel > 0;
	}
	
	/**
	 * @param level the enchant value to set
	 */
	public void setEnchantLevel(int level)
	{
		final int newLevel = Math.max(0, level);
		if (_enchantLevel == newLevel)
		{
			return;
		}
		
		clearEnchantStats();
		_enchantLevel = newLevel;
		applyEnchantStats();
		_storedInDb = false;
	}
	
	/**
	 * Returns whether this item is augmented or not
	 * @return true if augmented
	 */
	public boolean isAugmented()
	{
		return _augmentation != null;
	}
	
	/**
	 * Returns the augmentation object for this item
	 * @return augmentation
	 */
	public Augmentation getAugmentation()
	{
		return _augmentation;
	}
	
	/**
	 * Sets a new augmentation
	 * @param augmentation
	 * @return return true if sucessfull
	 */
	public boolean setAugmentation(Augmentation augmentation)
	{
		// there shall be no previous augmentation..
		if (_augmentation != null)
		{
			LOGGER.info("Warning: Augment set for (" + getObjectId() + ") " + getName() + " owner: " + _ownerId);
			return false;
		}
		
		_augmentation = augmentation;
		try (Connection con = DatabaseFactory.getConnection())
		{
			updateItemAttributes(con);
		}
		catch (SQLException e)
		{
			LOGGER.log(Level.SEVERE, "Could not update atributes for item: " + this + " from DB:", e);
		}
		
		// Notify to scripts.
		if (EventDispatcher.getInstance().hasListener(EventType.ON_PLAYER_AUGMENT, getTemplate()))
		{
			EventDispatcher.getInstance().notifyEventAsync(new OnPlayerAugment(asPlayer(), this, augmentation, true), getTemplate());
		}
		
		return true;
	}
	
	/**
	 * Remove the augmentation
	 */
	public void removeAugmentation()
	{
		if (_augmentation == null)
		{
			return;
		}
		
		// Copy augmentation before removing it.
		final Augmentation augment = _augmentation;
		_augmentation = null;
		
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement("DELETE FROM item_attributes WHERE itemId = ?"))
		{
			ps.setInt(1, getObjectId());
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not remove augmentation for item: " + this + " from DB:", e);
		}
		
		// Notify to scripts.
		if (EventDispatcher.getInstance().hasListener(EventType.ON_PLAYER_AUGMENT, getTemplate()))
		{
			EventDispatcher.getInstance().notifyEventAsync(new OnPlayerAugment(asPlayer(), this, augment, false), getTemplate());
		}
	}
	
	public void restoreAttributes()
	{
		try (Connection con = DatabaseFactory.getConnection())
		{
			restoreAttributes(con);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not restore augmentation and elemental data for item " + this + " from DB: " + e.getMessage(), e);
		}
	}
	
	private void restoreAttributes(Connection con) throws SQLException
	{
		try (PreparedStatement ps1 = con.prepareStatement("SELECT augAttributes FROM item_attributes WHERE itemId=?");
			PreparedStatement ps2 = con.prepareStatement("SELECT elemType,elemValue FROM item_elementals WHERE itemId=?"))
		{
			ps1.setInt(1, getObjectId());
			try (ResultSet rs = ps1.executeQuery())
			{
				if (rs.next())
				{
					final int aug_attributes = rs.getInt(1);
					if (aug_attributes != -1)
					{
						_augmentation = new Augmentation(rs.getInt("augAttributes"));
					}
				}
			}
			
			ps2.setInt(1, getObjectId());
			try (ResultSet rs = ps2.executeQuery())
			{
				while (rs.next())
				{
					final byte elem_type = rs.getByte(1);
					final int elem_value = rs.getInt(2);
					if ((elem_type != -1) && (elem_value != -1))
					{
						applyAttribute(elem_type, elem_value);
					}
				}
			}
		}
	}
	
	private void updateItemAttributes(Connection con)
	{
		try (PreparedStatement ps = con.prepareStatement("REPLACE INTO item_attributes VALUES(?,?)"))
		{
			ps.setInt(1, getObjectId());
			ps.setInt(2, _augmentation != null ? _augmentation.getAugmentationId() : -1);
			ps.executeUpdate();
		}
		catch (SQLException e)
		{
			LOGGER.log(Level.SEVERE, "Could not update atributes for item: " + this + " from DB:", e);
		}
	}
	
	private void updateItemElements(Connection con)
	{
		try (PreparedStatement ps = con.prepareStatement("DELETE FROM item_elementals WHERE itemId = ?"))
		{
			ps.setInt(1, getObjectId());
			ps.executeUpdate();
		}
		catch (SQLException e)
		{
			LOGGER.log(Level.SEVERE, "Could not update elementals for item: " + this + " from DB:", e);
		}
		
		if (_elementals == null)
		{
			return;
		}
		
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO item_elementals VALUES(?,?,?)"))
		{
			for (Elementals elm : _elementals)
			{
				ps.setInt(1, getObjectId());
				ps.setByte(2, elm.getElement());
				ps.setInt(3, elm.getValue());
				ps.executeUpdate();
				ps.clearParameters();
			}
		}
		catch (SQLException e)
		{
			LOGGER.log(Level.SEVERE, "Could not update elementals for item: " + this + " from DB:", e);
		}
	}
	
	public Elementals[] getElementals()
	{
		return _elementals;
	}
	
	public Elementals getElemental(byte attribute)
	{
		if (_elementals == null)
		{
			return null;
		}
		
		for (Elementals elm : _elementals)
		{
			if (elm.getElement() == attribute)
			{
				return elm;
			}
		}
		
		return null;
	}
	
	public byte getAttackElementType()
	{
		if (!isWeapon())
		{
			return -2;
		}
		else if (_itemTemplate.getElementals() != null)
		{
			return _itemTemplate.getElementals()[0].getElement();
		}
		else if (_elementals != null)
		{
			return _elementals[0].getElement();
		}
		
		return -2;
	}
	
	public int getAttackElementPower()
	{
		if (!isWeapon())
		{
			return 0;
		}
		else if (_itemTemplate.getElementals() != null)
		{
			return _itemTemplate.getElementals()[0].getValue();
		}
		else if (_elementals != null)
		{
			return _elementals[0].getValue();
		}
		
		return 0;
	}
	
	public int getElementDefAttr(byte element)
	{
		if (!isArmor())
		{
			return 0;
		}
		else if (_itemTemplate.getElementals() != null)
		{
			final Elementals elm = _itemTemplate.getElemental(element);
			if (elm != null)
			{
				return elm.getValue();
			}
		}
		else if (_elementals != null)
		{
			final Elementals elm = getElemental(element);
			if (elm != null)
			{
				return elm.getValue();
			}
		}
		
		return 0;
	}
	
	private void applyAttribute(byte element, int value)
	{
		if (_elementals == null)
		{
			_elementals = new Elementals[1];
			_elementals[0] = new Elementals(element, value);
		}
		else
		{
			Elementals elm = getElemental(element);
			if (elm != null)
			{
				elm.setValue(value);
			}
			else
			{
				elm = new Elementals(element, value);
				final Elementals[] array = new Elementals[_elementals.length + 1];
				System.arraycopy(_elementals, 0, array, 0, _elementals.length);
				array[_elementals.length] = elm;
				_elementals = array;
			}
		}
	}
	
	/**
	 * Add elemental attribute to item and save to db
	 * @param element
	 * @param value
	 */
	public void setElementAttr(byte element, int value)
	{
		applyAttribute(element, value);
		try (Connection con = DatabaseFactory.getConnection())
		{
			updateItemElements(con);
		}
		catch (SQLException e)
		{
			LOGGER.log(Level.SEVERE, "Could not update elementals for item: " + this + " from DB:", e);
		}
	}
	
	/**
	 * Remove elemental from item
	 * @param element byte element to remove, -1 for all elementals remove
	 */
	public void clearElementAttr(byte element)
	{
		if ((getElemental(element) == null) && (element != -1))
		{
			return;
		}
		
		Elementals[] array = null;
		if ((element != -1) && (_elementals != null) && (_elementals.length > 1))
		{
			array = new Elementals[_elementals.length - 1];
			int i = 0;
			for (Elementals elm : _elementals)
			{
				if (elm.getElement() != element)
				{
					array[i++] = elm;
				}
			}
		}
		
		_elementals = array;
		
		final String query = (element != -1) ? "DELETE FROM item_elementals WHERE itemId = ? AND elemType = ?" : "DELETE FROM item_elementals WHERE itemId = ?";
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(query))
		{
			if (element != -1)
			{
				// Item can have still others
				ps.setInt(2, element);
			}
			
			ps.setInt(1, getObjectId());
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not remove elemental enchant for item: " + this + " from DB:", e);
		}
	}
	
	/**
	 * Returns true if this item is a shadow item Shadow items have a limited life-time
	 * @return
	 */
	public boolean isShadowItem()
	{
		return _mana >= 0;
	}
	
	/**
	 * Returns the remaining mana of this shadow item
	 * @return lifeTime
	 */
	public int getMana()
	{
		return _mana;
	}
	
	/**
	 * Decreases the mana of this shadow item, sends a inventory update schedules a new consumption task if non is running optionally one could force a new task
	 * @param resetConsumingMana if true forces a new consumption task if item is equipped
	 */
	public void decreaseMana(boolean resetConsumingMana)
	{
		decreaseMana(resetConsumingMana, 1);
	}
	
	/**
	 * Decreases the mana of this shadow item, sends a inventory update schedules a new consumption task if non is running optionally one could force a new task
	 * @param resetConsumingMana if forces a new consumption task if item is equipped
	 * @param count how much mana decrease
	 */
	public void decreaseMana(boolean resetConsumingMana, int count)
	{
		if (!isShadowItem())
		{
			return;
		}
		
		if ((_mana - count) >= 0)
		{
			_mana -= count;
		}
		else
		{
			_mana = 0;
		}
		
		if (_storedInDb)
		{
			_storedInDb = false;
		}
		
		if (resetConsumingMana)
		{
			_consumingMana = false;
		}
		
		final Player player = asPlayer();
		if (player == null)
		{
			return;
		}
		
		SystemMessage sm;
		switch (_mana)
		{
			case 10:
			{
				sm = new SystemMessage(SystemMessageId.S1_S_REMAINING_MANA_IS_NOW_10);
				sm.addItemName(_itemTemplate);
				player.sendPacket(sm);
				break;
			}
			case 5:
			{
				sm = new SystemMessage(SystemMessageId.S1_S_REMAINING_MANA_IS_NOW_5);
				sm.addItemName(_itemTemplate);
				player.sendPacket(sm);
				break;
			}
			case 1:
			{
				sm = new SystemMessage(SystemMessageId.S1_S_REMAINING_MANA_IS_NOW_1_IT_WILL_DISAPPEAR_SOON);
				sm.addItemName(_itemTemplate);
				player.sendPacket(sm);
				break;
			}
		}
		
		if (_mana == 0) // The life time has expired.
		{
			sm = new SystemMessage(SystemMessageId.S1_S_REMAINING_MANA_IS_NOW_0_AND_THE_ITEM_HAS_DISAPPEARED);
			sm.addItemName(_itemTemplate);
			player.sendPacket(sm);
			
			// Unequip.
			if (isEquipped())
			{
				final InventoryUpdate iu = new InventoryUpdate();
				for (Item item : player.getInventory().unEquipItemInSlotAndRecord(getLocationSlot()))
				{
					item.unChargeAllShots();
					iu.addModifiedItem(item);
				}
				
				player.sendInventoryUpdate(iu);
				player.broadcastUserInfo();
			}
			
			if (_loc != ItemLocation.WAREHOUSE)
			{
				// Destroy.
				player.getInventory().destroyItem(ItemProcessType.DESTROY, this, player, null);
				
				// Send update.
				final InventoryUpdate iu = new InventoryUpdate();
				iu.addRemovedItem(this);
				player.sendInventoryUpdate(iu);
				
				final StatusUpdate su = new StatusUpdate(player);
				su.addAttribute(StatusUpdate.CUR_LOAD, player.getCurrentLoad());
				player.sendPacket(su);
			}
			else
			{
				player.getWarehouse().destroyItem(ItemProcessType.DESTROY, this, player, null);
			}
			
			// Delete from world.
			World.getInstance().removeObject(this);
		}
		else
		{
			// Reschedule if still equipped.
			if (!_consumingMana && isEquipped())
			{
				scheduleConsumeManaTask();
			}
			
			if (_loc != ItemLocation.WAREHOUSE)
			{
				final InventoryUpdate iu = new InventoryUpdate();
				iu.addModifiedItem(this);
				player.sendInventoryUpdate(iu);
			}
		}
	}
	
	public void scheduleConsumeManaTask()
	{
		if (_consumingMana)
		{
			return;
		}
		
		_consumingMana = true;
		ItemManaTaskManager.getInstance().add(this);
	}
	
	/**
	 * Returns false cause item can't be attacked
	 * @return boolean false
	 */
	@Override
	public boolean isAutoAttackable(Creature attacker)
	{
		return false;
	}
	
	/**
	 * This function basically returns a set of functions from Item/Armor/Weapon, but may add additional functions, if this particular item instance is enhanced for a particular player.
	 * @param creature the player
	 * @return the functions list
	 */
	public List<AbstractFunction> getStatFuncs(Creature creature)
	{
		return _itemTemplate.getStatFuncs(this, creature);
	}
	
	/**
	 * Updates the database.
	 */
	public void updateDatabase()
	{
		updateDatabase(false);
	}
	
	/**
	 * Updates the database.
	 * @param force if the update should necessarily be done.
	 */
	public void updateDatabase(boolean force)
	{
		_dbLock.lock();
		
		try
		{
			// An ambiguous commit must never be overwritten by an obsolete in-memory count.
			if (_countTransactionUncertain || _committedInventoryRemoval || _warehouseTransferPending) { return; }
			if (_existsInDb)
			{
				if ((_ownerId == 0) || (_loc == ItemLocation.VOID) || (_loc == ItemLocation.REFUND) || ((_count == 0) && (_loc != ItemLocation.LEASE)))
				{
					removeFromDb();
				}
				else if (!GeneralConfig.LAZY_ITEMS_UPDATE || force)
				{
					updateInDb();
				}
			}
			else
			{
				if ((_ownerId == 0) || (_loc == ItemLocation.VOID) || (_loc == ItemLocation.REFUND) || ((_count == 0) && (_loc != ItemLocation.LEASE)))
				{
					return;
				}
				
				insertIntoDb();
			}
		}
		finally
		{
			_dbLock.unlock();
		}
	}
	
	/**
	 * Returns a Item stored in database from its objectID
	 * @param ownerId
	 * @param rs
	 * @return Item
	 */
	public static Item restoreFromDb(int ownerId, ResultSet rs)
	{
		return restoreFromDb(ownerId, rs, null);
	}
	
	/** The container owns this connection; restoring attributes must not borrow another pool entry. */
	public static Item restoreFromDb(int ownerId, ResultSet rs, Connection con)
	{
		return restoreFromDb(ownerId, readRestoreRow(ownerId, rs), con);
	}
	
	public record RestoreRow(int objectId, int itemId, long count, ItemLocation loc, int locData, int enchantLevel, int customType1, int customType2, int manaLeft, long time)
	{
	}

	/** Native row identity for the two supported clan warehouse locations. */
	public record WarehouseRow(int ownerId, RestoreRow item)
	{
		public WarehouseRow at(int newOwner, ItemLocation location, long count)
		{
			return new WarehouseRow(newOwner, new RestoreRow(item.objectId(), item.itemId(), count, location, 0, item.enchantLevel(),
				item.customType1(), item.customType2(), item.manaLeft(), item.time()));
		}
	}

	public WarehouseRow warehouseRow()
	{
		return new WarehouseRow(_ownerId, new RestoreRow(getObjectId(), _itemId, _count, _loc, _locData, _enchantLevel, _type1, _type2, _mana, _time));
	}

	/** The caller supplies the exact warehouse objects in increasing ID order. */
	public static <T> T withWarehouseLocks(List<Item> items, Supplier<T> action)
	{
		if (items.isEmpty() || items.size() > 3) { throw new IllegalArgumentException("One to three warehouse objects required."); }
		for (int index = 1; index < items.size(); index++)
		{
			if (items.get(index - 1).getObjectId() >= items.get(index).getObjectId())
			{
				throw new IllegalArgumentException("Warehouse objects must follow strict native ID order.");
			}
		}
		return lockWarehouseItems(items, 0, action);
	}

	private static <T> T lockWarehouseItems(List<Item> items, int index, Supplier<T> action)
	{
		if (index < items.size())
		{
			synchronized (items.get(index)) { return lockWarehouseItems(items, index + 1, action); }
		}
		for (Item item : items) { item._dbLock.lock(); }
		try { return action.get(); }
		finally
		{
			for (int locked = items.size() - 1; locked >= 0; locked--) { items.get(locked)._dbLock.unlock(); }
		}
	}

	public void setWarehouseTransferPending(boolean pending, boolean retainsAdena)
	{
		if (!_dbLock.isHeldByCurrentThread()) { throw new IllegalStateException("Native warehouse item lock is required."); }
		if (!pending && _warehouseAdenaCredits > 0)
		{
			_count += Math.min(_warehouseAdenaCredits, MAX_ADENA - _count);
			_storedInDb = false;
			setLastChange(MODIFIED);
			_warehouseAdenaCredits = 0;
		}
		_warehouseRetainsAdena = pending && retainsAdena;
		_warehouseTransferPending = pending;
	}

	public boolean hasStoredWarehouseRow()
	{
		return _existsInDb;
	}

	public boolean isPlainWarehouseStack()
	{
		return isStackable() && !_itemTemplate.isEquipable() && !_wear && _augmentation == null && _elementals == null
			&& _type1 == 0 && _type2 == 0 && _enchantLevel == 0 && _mana == -1 && _time == -1;
	}

	public static WarehouseRow readWarehouseRow(Connection connection, int objectId) throws java.sql.SQLException
	{
		try (var query = connection.prepareStatement("SELECT object_id,owner_id,item_id,count,loc,loc_data,enchant_level,custom_type1,custom_type2,mana_left,time FROM items WHERE object_id=? FOR UPDATE"))
		{
			query.setInt(1, objectId);
			try (var row = query.executeQuery())
			{
				if (!row.next()) { return null; }
				final int owner = row.getInt("owner_id");
				final var item = readRestoreRow(owner, row);
				if (item == null) { throw new java.sql.SQLException("Could not decode exact warehouse item row."); }
				return new WarehouseRow(owner, item);
			}
		}
	}

	/** Write only custody and count. Moving a whole object keeps its auxiliary rows and traits. */
	public void stageWarehouseRow(Connection connection, WarehouseRow before, WarehouseRow after) throws java.sql.SQLException
	{
		final var nativeRow = warehouseRow();
		final boolean emptyAdena = _itemId == ADENA_ID && _count == 0 && _loc == ItemLocation.INVENTORY && after != null
			&& nativeRow.at(_ownerId, _loc, after.item().count()).equals(after);
		if (before == null ? after == null || !after.equals(nativeRow) && !emptyAdena
			: before.item().objectId() != getObjectId() || after != null
				&& !before.at(after.ownerId(), after.item().loc(), after.item().count()).equals(after))
		{
			throw new java.sql.SQLException("Clan warehouse change has an invalid native identity.");
		}
		if (!java.util.Objects.equals(before, readWarehouseRow(connection, getObjectId())))
		{
			throw new java.sql.SQLException("Native warehouse item preimage changed.");
		}
		if (before == null || after == null || before.item().count() != after.item().count())
		{
			if (!isPlainWarehouseStack()) { throw new java.sql.SQLException("Clan warehouse count changes require a plain stack."); }
			requirePlainStackRows(connection);
			if (before != null)
			{
				try (var usage = connection.prepareStatement("SELECT time_of_use FROM items WHERE object_id=?"))
				{
					usage.setInt(1, getObjectId());
					try (var row = usage.executeQuery())
					{
						if (!row.next() || row.getInt(1) != 0) { throw new java.sql.SQLException("Clan warehouse stack has durable usage metadata."); }
					}
				}
			}
		}
		if (before == null)
		{
			insertRow(connection, after.item().count());
			return;
		}
		final String change = after == null ? "DELETE FROM items WHERE object_id=?" : "UPDATE items SET owner_id=?,loc=?,loc_data=?,count=? WHERE object_id=?";
		try (var statement = connection.prepareStatement(change))
		{
			if (after == null) { statement.setInt(1, getObjectId()); }
			else
			{
				statement.setInt(1, after.ownerId());
				statement.setString(2, after.item().loc().name());
				statement.setInt(3, after.item().locData());
				statement.setLong(4, after.item().count());
				statement.setInt(5, getObjectId());
			}
			if (statement.executeUpdate() != 1) { throw new java.sql.SQLException("Clan warehouse did not update exactly one item."); }
		}
	}

	/** Change the existing object only after the caller verifies the warehouse commit. */
	public void publishWarehouseRow(WarehouseRow result)
	{
		if (result == null)
		{
			_count = 0;
			_existsInDb = false;
			_storedInDb = true;
			_committedInventoryRemoval = true;
			setLastChange(REMOVED);
			return;
		}
		final var row = result.item();
		if (_loc == ItemLocation.INVENTORY && row.loc() != _loc) { setItemLocation(row.loc(), row.locData()); }
		setOwnerId(result.ownerId());
		setItemLocation(row.loc(), row.locData());
		_count = row.count();
		setLastChange(_existsInDb ? MODIFIED : ADDED);
		_existsInDb = true;
		_storedInDb = true;
	}
	
	public static RestoreRow readRestoreRow(int ownerId, ResultSet rs)
	{
		int objectId;
		int itemId;
		int locData;
		int enchantLevel;
		int customType1;
		int customType2;
		int manaLeft;
		long time;
		long count;
		ItemLocation loc;
		try
		{
			objectId = rs.getInt(1);
			itemId = rs.getInt("item_id");
			count = rs.getLong("count");
			loc = ItemLocation.valueOf(rs.getString("loc"));
			locData = rs.getInt("loc_data");
			enchantLevel = rs.getInt("enchant_level");
			customType1 = rs.getInt("custom_type1");
			customType2 = rs.getInt("custom_type2");
			manaLeft = rs.getInt("mana_left");
			time = rs.getLong("time");
			return new RestoreRow(objectId, itemId, count, loc, locData, enchantLevel, customType1, customType2, manaLeft, time);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not restore an item owned by " + ownerId + " from DB:", e);
			return null;
		}
	}
	
	public static Item restoreFromDb(int ownerId, RestoreRow row)
	{
		return restoreFromDb(ownerId, row, null);
	}
	
	private static Item restoreFromDb(int ownerId, RestoreRow row, Connection con)
	{
		if (row == null)
		{
			return null;
		}
		final ItemTemplate item = ItemData.getInstance().getTemplate(row.itemId());
		if (item == null)
		{
			LOGGER.severe("Item item_id=" + row.itemId() + " not known, object_id=" + row.objectId());
			return null;
		}
		final Item inst = restoreRow(ownerId, row, item);
		
		// load augmentation and elemental enchant
		if (inst.isEquipable())
		{
			if (con == null)
			{
				inst.restoreAttributes();
			}
			else
			{
				try
				{
					inst.restoreAttributes(con);
				}
				catch (Exception e)
				{
					LOGGER.log(Level.SEVERE, "Could not restore augmentation and elemental data for item " + inst + " from DB: " + e.getMessage(), e);
				}
			}
		}
		
		return inst;
	}

	/** Restores the stock instance for a stats-only inventory. The caller owns the character and its SQL snapshot. */
	public static Item restoreForNativeStats(int ownerId, RestoreRow row, Connection connection) throws SQLException
	{
		final ItemTemplate template = ItemData.getInstance().getTemplate(row.itemId());
		if (template == null || template.getTime() != -1 || template.getDuration() > 0 || row.time() > 0 || row.manaLeft() > 0 || row.count() <= 0
			|| CursedWeaponsManager.getInstance().isCursed(row.itemId())
			|| World.getInstance().findObject(row.objectId()) != null)
		{
			throw new Player.NativeStatsUnsupported("item_lifetime_or_identity");
		}
		final var item = restoreRow(ownerId, row, template);
		if (row.loc() == ItemLocation.PAPERDOLL)
		{
			if (item.isHeroItem() || template.getUnequipSkill() != null || template.getSkills() != null
				|| (row.enchantLevel() >= 4 && template.getEnchant4Skill() != null)
				|| (template instanceof Weapon weapon && weapon.isRange()))
			{
				throw new Player.NativeStatsUnsupported("equipment_effects");
			}
			item.restoreAttributes(connection);
			if (item.isAugmented()) { throw new Player.NativeStatsUnsupported("equipment_augmentation"); }
		}
		return item;
	}

	private static Item restoreRow(int ownerId, RestoreRow row, ItemTemplate template)
	{
		final var item = new Item(row.objectId(), template);
		item._ownerId = ownerId;
		item.setCount(row.count());
		item._enchantLevel = row.enchantLevel();
		item._type1 = row.customType1();
		item._type2 = row.customType2();
		item._loc = row.loc();
		item._locData = row.locData();
		item._existsInDb = true;
		item._storedInDb = true;
		item._mana = row.manaLeft();
		item._time = row.time();
		return item;
	}
	
	/**
	 * Init a dropped Item and add it in the world as a visible object.<br>
	 * <br>
	 * <b><u>Actions</u>:</b><br>
	 * <li>Set the x,y,z position of the Item dropped and update its _worldregion</li>
	 * <li>Add the Item dropped to _visibleObjects of its WorldRegion</li>
	 * <li>Add the Item dropped in the world as a <b>visible</b> object</li><br>
	 * <font color=#FF0000><b><u>Caution</u>: This method DOESN'T ADD the object to _allObjects of World </b></font><br>
	 * <br>
	 * <b><u>Example of use</u>:</b><br>
	 * <li>Drop item</li>
	 * <li>Call Pet</li>
	 * @param dropper
	 * @param locX
	 * @param locY
	 * @param locZ
	 */
	public void dropMe(Creature dropper, int locX, int locY, int locZ)
	{
		int x = locX;
		int y = locY;
		int z = locZ;
		
		if (dropper != null)
		{
			final Location dropDest = GeoEngine.getInstance().getValidLocation(dropper.getX(), dropper.getY(), dropper.getZ(), x, y, z, dropper.getInstanceId());
			x = dropDest.getX();
			y = dropDest.getY();
			z = dropDest.getZ();
		}
		
		if (dropper != null)
		{
			setInstanceId(dropper.getInstanceId()); // Inherit instancezone when dropped in visible world
		}
		else
		{
			setInstanceId(0); // No dropper? Make it a global item...
		}
		
		// Set the x,y,z position of the Item dropped and update its world region
		setSpawned(true);
		setXYZ(x, y, z);
		
		setDropTime(System.currentTimeMillis());
		setDropperObjectId(dropper != null ? dropper.getObjectId() : 0); // Set the dropper Id for the knownlist packets in sendInfo
		
		// Add the Item dropped in the world as a visible object
		final WorldRegion region = getWorldRegion();
		region.addVisibleObject(this);
		World.getInstance().addVisibleObject(this, region);
		if (GeneralConfig.SAVE_DROPPED_ITEM)
		{
			ItemsOnGroundManager.getInstance().save(this);
		}
		
		setDropperObjectId(0); // Set the dropper Id back to 0 so it no longer shows the drop packet
		
		if ((dropper != null) && dropper.isPlayer())
		{
			_owner = null;
			
			// Notify to scripts
			if (EventDispatcher.getInstance().hasListener(EventType.ON_PLAYER_ITEM_DROP, getTemplate()))
			{
				EventDispatcher.getInstance().notifyEventAsync(new OnPlayerItemDrop(dropper.asPlayer(), this, new Location(x, y, z)), getTemplate());
			}
		}
	}
	
	/**
	 * Update the database with values of the item
	 */
	private void updateInDb()
	{
		if (!_existsInDb || _wear || _storedInDb)
		{
			return;
		}
		
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement("UPDATE items SET owner_id=?,count=?,loc=?,loc_data=?,enchant_level=?,custom_type1=?,custom_type2=?,mana_left=?,time=? WHERE object_id = ?"))
		{
			ps.setInt(1, _ownerId);
			ps.setLong(2, _count);
			ps.setString(3, _loc.name());
			ps.setInt(4, _locData);
			ps.setInt(5, _enchantLevel);
			ps.setInt(6, _type1);
			ps.setInt(7, _type2);
			ps.setInt(8, _mana);
			ps.setLong(9, _time);
			ps.setInt(10, getObjectId());
			ps.executeUpdate();
			_existsInDb = true;
			_storedInDb = true;
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not update item " + this + " in DB: Reason: " + e.getMessage(), e);
		}
	}
	
	/**
	 * Insert the item in database
	 */
	private void insertIntoDb()
	{
		if (_existsInDb || (getObjectId() == 0) || _wear)
		{
			return;
		}
		
		try (Connection con = DatabaseFactory.getConnection())
		{
			insertRow(con);
			_existsInDb = true;
			_storedInDb = true;
			
			if (_augmentation != null)
			{
				updateItemAttributes(con);
			}
			
			if (_elementals != null)
			{
				updateItemElements(con);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not insert item " + this + " into DB: Reason: " + e.getMessage(), e);
		}
	}

	private void insertRow(Connection connection) throws java.sql.SQLException
	{
		insertRow(connection, _count);
	}

	private void insertRow(Connection connection, long count) throws java.sql.SQLException
	{
		try (var row = connection.prepareStatement("INSERT INTO items (owner_id,item_id,count,loc,loc_data,enchant_level,object_id,custom_type1,custom_type2,mana_left,time) VALUES (?,?,?,?,?,?,?,?,?,?,?)"))
		{
			row.setInt(1, _ownerId);
			row.setInt(2, _itemId);
			row.setLong(3, count);
			row.setString(4, _loc.name());
			row.setInt(5, _locData);
			row.setInt(6, _enchantLevel);
			row.setInt(7, getObjectId());
			row.setInt(8, _type1);
			row.setInt(9, _type2);
			row.setInt(10, _mana);
			row.setLong(11, _time);
			if (row.executeUpdate() != 1) { throw new java.sql.SQLException("Native item insertion did not write exactly one row."); }
		}
	}

	/** The product stays detached until the payer has confirmed the same durable receipt and product. */
	public void stagePlainInventoryCredit(Connection connection) throws java.sql.SQLException
	{
		if (_existsInDb || _ownerId <= 0 || getObjectId() <= 0 || _count <= 0 || _loc != ItemLocation.INVENTORY || _locData != 0
			|| !isStackable() || _itemTemplate.isEquipable() || _wear || _enchantLevel != 0 || _type1 != 0 || _type2 != 0
			|| _augmentation != null || _elementals != null || _mana != -1 || _time != -1)
		{
			throw new java.sql.SQLException("Native paid credit requires a detached plain inventory item.");
		}
		requirePlainStackRows(connection);
		insertRow(connection);
	}

	public void acknowledgePlainInventoryCredit()
	{
		_existsInDb = true;
		_storedInDb = true;
		setLastChange(ADDED);
	}
	
	/**
	 * Delete item from database
	 */
	private void removeFromDb()
	{
		if (!_existsInDb || _wear)
		{
			return;
		}
		
		try (Connection con = DatabaseFactory.getConnection())
		{
			try (PreparedStatement ps = con.prepareStatement("DELETE FROM items WHERE object_id = ?"))
			{
				ps.setInt(1, getObjectId());
				ps.executeUpdate();
				_existsInDb = false;
				_storedInDb = false;
			}
			
			try (PreparedStatement ps = con.prepareStatement("DELETE FROM item_attributes WHERE itemId = ?"))
			{
				ps.setInt(1, getObjectId());
				ps.executeUpdate();
			}
			
			try (PreparedStatement ps = con.prepareStatement("DELETE FROM item_elementals WHERE itemId = ?"))
			{
				ps.setInt(1, getObjectId());
				ps.executeUpdate();
			}
			
			try (PreparedStatement ps = con.prepareStatement("DELETE FROM item_variables WHERE id = ?"))
			{
				ps.setInt(1, getObjectId());
				ps.executeUpdate();
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.SEVERE, "Could not delete item " + this + " in DB: " + e.getMessage(), e);
		}
	}
	
	public void resetOwnerTimer()
	{
		if (_itemLootShedule != null)
		{
			_itemLootShedule.cancel(true);
			_itemLootShedule = null;
		}
	}
	
	public void setItemLootShedule(ScheduledFuture<?> sf)
	{
		_itemLootShedule = sf;
	}
	
	public ScheduledFuture<?> getItemLootShedule()
	{
		return _itemLootShedule;
	}
	
	public void setProtected(boolean isProtected)
	{
		_protected = isProtected;
	}
	
	public boolean isProtected()
	{
		return _protected;
	}
	
	public boolean isNightLure()
	{
		return (((_itemId >= 8505) && (_itemId <= 8513)) || (_itemId == 8485));
	}
	
	public void setCountDecrease(boolean decrease)
	{
		_decrease = decrease;
	}
	
	public boolean getCountDecrease()
	{
		return _decrease;
	}
	
	public void setInitCount(int initCount)
	{
		_initCount = initCount;
	}
	
	public long getInitCount()
	{
		return _initCount;
	}
	
	public void restoreInitCount()
	{
		if (_decrease)
		{
			setCount(_initCount);
		}
	}
	
	public boolean isTimeLimitedItem()
	{
		return _time > 0;
	}
	
	/**
	 * Returns (current system time + time) of this time limited item
	 * @return Time
	 */
	public long getTime()
	{
		return _time;
	}
	
	public long getRemainingTime()
	{
		return _time - System.currentTimeMillis();
	}
	
	public void endOfLife()
	{
		final Player player = asPlayer();
		if (player == null)
		{
			return;
		}
		
		if (isEquipped())
		{
			final InventoryUpdate iu = new InventoryUpdate();
			for (Item item : player.getInventory().unEquipItemInSlotAndRecord(getLocationSlot()))
			{
				item.unChargeAllShots();
				iu.addModifiedItem(item);
			}
			
			player.sendInventoryUpdate(iu);
			player.broadcastUserInfo();
		}
		
		if (_loc != ItemLocation.WAREHOUSE)
		{
			// Destroy.
			player.getInventory().destroyItem(ItemProcessType.DESTROY, this, player, null);
			
			// Send update.
			final InventoryUpdate iu = new InventoryUpdate();
			iu.addRemovedItem(this);
			player.sendInventoryUpdate(iu);
			
			final StatusUpdate su = new StatusUpdate(player);
			su.addAttribute(StatusUpdate.CUR_LOAD, player.getCurrentLoad());
			player.sendPacket(su);
		}
		else
		{
			player.getWarehouse().destroyItem(ItemProcessType.DESTROY, this, player, null);
		}
		
		player.sendPacket(SystemMessageId.THE_LIMITED_TIME_ITEM_HAS_DISAPPEARED_BECAUSE_THE_REMAINING_TIME_RAN_OUT);
		
		// Delete from world.
		World.getInstance().removeObject(this);
	}
	
	public void scheduleLifeTimeTask()
	{
		if (!isTimeLimitedItem())
		{
			return;
		}
		
		if (getRemainingTime() <= 0)
		{
			endOfLife();
		}
		else
		{
			ItemLifeTimeTaskManager.getInstance().add(this, getTime());
		}
	}
	
	public void updateElementAttrBonus(Player player)
	{
		if (_elementals == null)
		{
			return;
		}
		
		for (Elementals elm : _elementals)
		{
			elm.updateBonus(player, isArmor());
		}
	}
	
	public void removeElementAttrBonus(Player player)
	{
		if (_elementals == null)
		{
			return;
		}
		
		for (Elementals elm : _elementals)
		{
			elm.removeBonus(player);
		}
	}
	
	public void setDropperObjectId(int id)
	{
		_dropperObjectId = id;
	}
	
	@Override
	public void sendInfo(Player player)
	{
		if (_dropperObjectId != 0)
		{
			player.sendPacket(new DropItem(this, _dropperObjectId));
		}
		else
		{
			player.sendPacket(new SpawnItem(this));
		}
	}
	
	public DropProtection getDropProtection()
	{
		return _dropProtection;
	}
	
	public boolean isPublished()
	{
		return _published;
	}
	
	public void publish()
	{
		_published = true;
	}
	
	@Override
	public boolean decayMe()
	{
		if (GeneralConfig.SAVE_DROPPED_ITEM)
		{
			ItemsOnGroundManager.getInstance().removeObject(this);
		}
		
		return super.decayMe();
	}
	
	public boolean isQuestItem()
	{
		return _itemTemplate.isQuestItem();
	}
	
	public boolean isElementable()
	{
		return ((_loc == ItemLocation.INVENTORY) || (_loc == ItemLocation.PAPERDOLL)) && _itemTemplate.isElementable();
	}
	
	public boolean isFreightable()
	{
		return _itemTemplate.isFreightable();
	}
	
	public int useSkillDisTime()
	{
		return _itemTemplate.useSkillDisTime();
	}
	
	public int getOlyEnchantLevel()
	{
		final Player player = asPlayer();
		int enchant = _enchantLevel;
		
		if (player == null)
		{
			return enchant;
		}
		
		if (player.isInOlympiadMode() && (OlympiadConfig.OLYMPIAD_ENCHANT_LIMIT >= 0) && (enchant > OlympiadConfig.OLYMPIAD_ENCHANT_LIMIT))
		{
			enchant = OlympiadConfig.OLYMPIAD_ENCHANT_LIMIT;
		}
		
		return enchant;
	}
	
	public int getDefaultEnchantLevel()
	{
		return _itemTemplate.getDefaultEnchantLevel();
	}
	
	public boolean hasPassiveSkills()
	{
		return (_itemTemplate.getItemType() == EtcItemType.RUNE) && (_loc == ItemLocation.INVENTORY) && (_ownerId > 0) && _itemTemplate.hasSkills();
	}
	
	public void giveSkillsToOwner()
	{
		if (!_itemTemplate.hasSkills())
		{
			return;
		}
		
		if (!isEquipped() && !hasPassiveSkills())
		{
			return;
		}
		
		final Player player = asPlayer();
		if (player == null)
		{
			return;
		}
		
		for (SkillHolder holder : _itemTemplate.getSkills())
		{
			final Skill skill = holder.getSkill();
			if (skill.isPassive())
			{
				player.addSkill(skill, false);
			}
		}
	}
	
	public void removeSkillsFromOwner()
	{
		if (!hasPassiveSkills())
		{
			return;
		}
		
		final Player player = asPlayer();
		if (player != null)
		{
			for (SkillHolder holder : _itemTemplate.getSkills())
			{
				final Skill skill = holder.getSkill();
				if (skill.isPassive())
				{
					player.removeSkill(skill, false, true);
				}
			}
		}
	}
	
	@Override
	public boolean isItem()
	{
		return true;
	}
	
	@Override
	public Player asPlayer()
	{
		if ((_owner == null) && (_ownerId != 0))
		{
			_owner = World.getInstance().getPlayer(_ownerId);
		}
		
		return _owner;
	}
	
	public int getEquipReuseDelay()
	{
		return _itemTemplate.getEquipReuseDelay();
	}
	
	/**
	 * @param player
	 * @param command
	 */
	public void onBypassFeedback(Player player, String command)
	{
		if (!command.startsWith("Script"))
		{
			return;
		}
		
		final String questName = command.substring(6);
		String event = null;
		final int idx = questName.indexOf(' ');
		if (idx > 0)
		{
			event = questName.substring(idx).trim();
		}
		
		if (event != null)
		{
			if (EventDispatcher.getInstance().hasListener(EventType.ON_ITEM_BYPASS_EVENT, getTemplate()))
			{
				EventDispatcher.getInstance().notifyEventAsync(new OnItemBypassEvent(this, player, event), getTemplate());
			}
		}
		else if (EventDispatcher.getInstance().hasListener(EventType.ON_ITEM_TALK, getTemplate()))
		{
			EventDispatcher.getInstance().notifyEventAsync(new OnItemTalk(this, player), getTemplate());
		}
	}
	
	@Override
	public boolean isChargedShot(ShotType type)
	{
		return (_shotsMask & type.getMask()) == type.getMask();
	}
	
	@Override
	public void setChargedShot(ShotType type, boolean charged)
	{
		if (charged)
		{
			_shotsMask |= type.getMask();
		}
		else
		{
			_shotsMask &= ~type.getMask();
		}
	}
	
	public void unChargeAllShots()
	{
		_shotsMask = 0;
	}
	
	/**
	 * Returns enchant effect object for this item
	 * @return enchanteffect
	 */
	public int[] getEnchantOptions()
	{
		final EnchantOptions op = EnchantItemOptionsData.getInstance().getOptions(this);
		if (op != null)
		{
			return op.getOptions();
		}
		
		return DEFAULT_ENCHANT_OPTIONS;
	}
	
	/**
	 * Clears all the enchant bonuses if item is enchanted and containing bonuses for enchant value.
	 */
	public void clearEnchantStats()
	{
		clearEnchantStats(asPlayer());
	}

	/** The paperdoll listener already has the owner even when the actor is private. */
	public void clearEnchantStats(Player player)
	{
		if (player == null)
		{
			_enchantOptions.clear();
			return;
		}
		if (player.getObjectId() != _ownerId)
		{
			return;
		}
		
		for (Options op : _enchantOptions)
		{
			op.remove(player);
		}
		
		_enchantOptions.clear();
	}
	
	/**
	 * Clears and applies all the enchant bonuses if item is enchanted and containing bonuses for enchant value.
	 */
	public void applyEnchantStats()
	{
		applyEnchantStats(asPlayer());
	}

	/** Uses the inventory's actual owner for a paperdoll change. */
	public void applyEnchantStats(Player player)
	{
		if (!isEquipped() || (player == null) || (player.getObjectId() != _ownerId) || (getEnchantOptions() == DEFAULT_ENCHANT_OPTIONS))
		{
			return;
		}
		
		for (int id : getEnchantOptions())
		{
			final Options options = OptionData.getInstance().getOptions(id);
			if (options != null)
			{
				options.apply(player);
				_enchantOptions.add(options);
			}
			else if (id != 0)
			{
				LOGGER.info("Item applyEnchantStats could not find option " + id + " " + this + " " + player);
			}
		}
	}
	
	@Override
	public void setHeading(int heading)
	{
	}
	
	public void stopAllTasks()
	{
		ItemLifeTimeTaskManager.getInstance().remove(this);
	}
	
	public ItemVariables getVariables()
	{
		final ItemVariables vars = getScript(ItemVariables.class);
		return vars != null ? vars : addScript(new ItemVariables(getObjectId()));
	}
	
	public int getTransmogId()
	{
		if (!TransmogConfig.ENABLE_TRANSMOG)
		{
			return 0;
		}
		
		return getVariables().getInt(ItemVariables.TRANSMOG_ID, 0);
	}
	
	public void setTransmogId(int transmogId)
	{
		getVariables().set(ItemVariables.TRANSMOG_ID, transmogId);
		getVariables().storeMe();
	}
	
	public void removeTransmog()
	{
		getVariables().remove(ItemVariables.TRANSMOG_ID);
		getVariables().storeMe();
	}
	
	/**
	 * Returns the item in String format
	 * @return String
	 */
	@Override
	public String toString()
	{
		final StringBuilder sb = new StringBuilder();
		sb.append(_itemTemplate);
		sb.append("[");
		sb.append(getObjectId());
		sb.append("]");
		return sb.toString();
	}
}
