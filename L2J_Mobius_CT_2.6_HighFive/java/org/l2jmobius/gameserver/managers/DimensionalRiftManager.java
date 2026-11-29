/*
 * This file is part of the L2J Mobius project.
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package org.l2jmobius.gameserver.managers;

import java.io.File;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.SpawnTable;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.sevensigns.DimensionalRift;
import org.l2jmobius.gameserver.model.sevensigns.DimensionalRiftRoom;
import org.l2jmobius.gameserver.model.spawns.Spawn;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;
import org.l2jmobius.gameserver.qol.PersonalCharacterQoLService;

/**
 * Dimensional Rift manager.
 * @author kombat
 */
public class DimensionalRiftManager
{
	private static final Logger LOGGER = Logger.getLogger(DimensionalRiftManager.class.getName());
	private final Map<Byte, Map<Byte, DimensionalRiftRoom>> _rooms = new HashMap<>(7);
	private static final int DIMENSIONAL_FRAGMENT_ITEM_ID = 7079;
	
	public static DimensionalRiftManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	protected DimensionalRiftManager()
	{
		loadRooms();
		loadSpawns();
	}
	
	public DimensionalRiftRoom getRoom(byte type, byte room)
	{
		return _rooms.get(type) == null ? null : _rooms.get(type).get(room);
	}
	
	private void loadRooms()
	{
		try (Connection con = DatabaseFactory.getConnection();
			Statement s = con.createStatement();
			ResultSet rs = s.executeQuery("SELECT * FROM dimensional_rift"))
		{
			while (rs.next())
			{
				// 0 waiting room, 1 recruit, 2 soldier, 3 officer, 4 captain , 5 commander, 6 hero
				final byte type = rs.getByte("type");
				final byte room_id = rs.getByte("room_id");
				
				// coords related
				final int xMin = rs.getInt("xMin");
				final int xMax = rs.getInt("xMax");
				final int yMin = rs.getInt("yMin");
				final int yMax = rs.getInt("yMax");
				final int z1 = rs.getInt("zMin");
				final int z2 = rs.getInt("zMax");
				final int xT = rs.getInt("xT");
				final int yT = rs.getInt("yT");
				final int zT = rs.getInt("zT");
				final boolean isBossRoom = rs.getByte("boss") > 0;
				if (!_rooms.containsKey(type))
				{
					_rooms.put(type, new HashMap<>(9));
				}
				
				_rooms.get(type).put(room_id, new DimensionalRiftRoom(type, room_id, xMin, xMax, yMin, yMax, z1, z2, xT, yT, zT, isBossRoom));
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "Can't load Dimension Rift zones. " + e.getMessage(), e);
		}
		
		final int typeSize = _rooms.keySet().size();
		int roomSize = 0;
		for (Map<Byte, DimensionalRiftRoom> room : _rooms.values())
		{
			roomSize += room.keySet().size();
		}
		
		LOGGER.info(getClass().getSimpleName() + ": Loaded " + typeSize + " room types with " + roomSize + " rooms.");
	}
	
	public void loadSpawns()
	{
		int countGood = 0;
		int countBad = 0;
		try
		{
			final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setValidating(false);
			factory.setIgnoringComments(true);
			
			final File file = new File(ServerConfig.DATAPACK_ROOT, "data/DimensionalRift.xml");
			if (!file.exists())
			{
				LOGGER.log(Level.WARNING, getClass().getSimpleName() + ": Couldn't find data/" + file.getName());
				return;
			}
			
			final Document document = factory.newDocumentBuilder().parse(file);
			NamedNodeMap attrs;
			byte type;
			byte roomId;
			int mobId;
			int x;
			int y;
			int z;
			int delay;
			int count;
			for (Node rift = document.getFirstChild(); rift != null; rift = rift.getNextSibling())
			{
				if ("rift".equalsIgnoreCase(rift.getNodeName()))
				{
					for (Node area = rift.getFirstChild(); area != null; area = area.getNextSibling())
					{
						if ("area".equalsIgnoreCase(area.getNodeName()))
						{
							attrs = area.getAttributes();
							type = Byte.parseByte(attrs.getNamedItem("type").getNodeValue());
							for (Node room = area.getFirstChild(); room != null; room = room.getNextSibling())
							{
								if ("room".equalsIgnoreCase(room.getNodeName()))
								{
									attrs = room.getAttributes();
									roomId = Byte.parseByte(attrs.getNamedItem("id").getNodeValue());
									for (Node spawn = room.getFirstChild(); spawn != null; spawn = spawn.getNextSibling())
									{
										if ("spawn".equalsIgnoreCase(spawn.getNodeName()))
										{
											attrs = spawn.getAttributes();
											mobId = Integer.parseInt(attrs.getNamedItem("mobId").getNodeValue());
											delay = Integer.parseInt(attrs.getNamedItem("delay").getNodeValue());
											count = Integer.parseInt(attrs.getNamedItem("count").getNodeValue());
											if (!_rooms.containsKey(type))
											{
												LOGGER.warning("Type " + type + " not found!");
											}
											else if (!_rooms.get(type).containsKey(roomId))
											{
												LOGGER.warning("Room " + roomId + " in Type " + type + " not found!");
											}
											
											for (int i = 0; i < count; i++)
											{
												final DimensionalRiftRoom riftRoom = _rooms.get(type).get(roomId);
												x = riftRoom.getRandomX();
												y = riftRoom.getRandomY();
												z = riftRoom.getTeleportCoorinates().getZ();
												if (_rooms.containsKey(type) && _rooms.get(type).containsKey(roomId))
												{
													final Spawn spawnDat = riftRoom.createSpawn(mobId);
													spawnDat.setAmount(1);
													spawnDat.setXYZ(x, y, z);
													spawnDat.setHeading(-1);
													spawnDat.setRespawnDelay(delay);
													SpawnTable.getInstance().addSpawn(spawnDat);
													_rooms.get(type).get(roomId).getSpawns().add(spawnDat);
													countGood++;
												}
												else
												{
													countBad++;
												}
											}
										}
									}
								}
							}
						}
					}
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "Error on loading dimensional rift spawns: " + e.getMessage(), e);
		}
		
		LOGGER.info(getClass().getSimpleName() + ": Loaded " + countGood + " dimensional rift spawns, " + countBad + " errors.");
	}
	
	public void reload()
	{
		for (Map<Byte, DimensionalRiftRoom> rooms : _rooms.values())
		{
			for (DimensionalRiftRoom room : rooms.values())
			{
				room.getSpawns().clear();
			}
			
			rooms.clear();
		}
		
		_rooms.clear();
		loadRooms();
		loadSpawns();
	}
	
	public boolean checkIfInRiftZone(int x, int y, int z, boolean ignorePeaceZone)
	{
		if (ignorePeaceZone)
		{
			return _rooms.get((byte) 0).get((byte) 1).checkIfInZone(x, y, z);
		}
		
		return _rooms.get((byte) 0).get((byte) 1).checkIfInZone(x, y, z) && !_rooms.get((byte) 0).get((byte) 0).checkIfInZone(x, y, z);
	}
	
	public boolean checkIfInPeaceZone(int x, int y, int z)
	{
		return _rooms.get((byte) 0).get((byte) 0).checkIfInZone(x, y, z);
	}
	
	public void teleportToWaitingRoom(Player player)
	{
		player.teleToLocation(getRoom((byte) 0, (byte) 0).getTeleportCoorinates());
	}
	
	public void start(Player player, byte type, Npc npc)
	{
		synchronized (DimensionalRift.LIFECYCLE_LOCK) { startLocked(player, type, npc); }
	}

	public record ManagedEntry(Party party, DimensionalRift session, int fragmentsPerMember) { }

	/** The normal fee and room owner, with an exact autonomous roster at admission. */
	public ManagedEntry startManaged(Player leader, byte type, Npc post, List<Player> expected, java.util.function.BooleanSupplier admissionCurrent)
	{
		synchronized (DimensionalRift.LIFECYCLE_LOCK)
		{
			if (leader == null || post == null || expected == null || admissionCurrent == null
				|| type < 1 || type > 6 || post.getId() != 31487 + type || !post.isSpawned()
				|| post.getInstanceId() != 0 || !post.canInteract(leader) || expected.size() < 2 || !admissionCurrent.getAsBoolean()) { return null; }
			final Party party = leader.getParty();
			if (party == null || party.getLeader() != leader || party.isInDimensionalRift() || party.getPendingInvitation()
				|| party.getMemberCount() != expected.size() || !expected.containsAll(party.getMembers())
				|| !expected.stream().allMatch(member -> member.getParty() == party && party.getMembers().contains(member)
					&& !member.isTeleporting() && member.getInstanceId() == 0
					&& checkIfInPeaceZone(member.getX(), member.getY(), member.getZ())))
			{
				return null;
			}
			startLocked(leader, type, post);
			final var session = party.getDimensionalRift();
			return session == null ? null : new ManagedEntry(party, session, getNeededItems(type));
		}
	}

	private void startLocked(Player player, byte type, Npc npc)
	{
		if ((player == null) || (npc == null) || (type < 1) || (type > 6) || !entryReadiness(type).supported()) { return; }
		final Party originalParty = player.getParty();
		final boolean personalSolo = ((originalParty == null) || (originalParty.getMemberCount() == 1)) && PersonalCharacterQoLService.getInstance().isSoloRiftEnabled(player);
		if ((originalParty == null) && !personalSolo)
		{
			showHtmlFile(player, "data/html/seven_signs/rift/NoParty.htm", npc);
			return;
		}
		
		if ((originalParty != null) && (originalParty.getLeader() != player))
		{
			showHtmlFile(player, "data/html/seven_signs/rift/NotPartyLeader.htm", npc);
			return;
		}
		
		if ((originalParty != null) && originalParty.isInDimensionalRift())
		{
			handleCheat(player, npc);
			return;
		}
		
		final List<Player> members = originalParty == null ? List.of(player) : List.copyOf(originalParty.getMembers());
		if (!personalSolo && (members.size() < GeneralConfig.RIFT_MIN_PARTY_SIZE))
		{
			final NpcHtmlMessage html = new NpcHtmlMessage(npc.getObjectId());
			html.setFile(player, "data/html/seven_signs/rift/SmallParty.htm");
			html.replace("%npc_name%", npc.getName());
			html.replace("%count%", Integer.toString(GeneralConfig.RIFT_MIN_PARTY_SIZE));
			player.sendPacket(html);
			return;
		}
		
		// max parties inside is rooms count - 1
		if (!isAllowedEnter(type))
		{
			player.sendMessage("Rift is full. Try later.");
			return;
		}
		
		for (Player p : members)
		{
			if (!checkIfInPeaceZone(p.getX(), p.getY(), p.getZ()) || (p.getInstanceId() != 0))
			{
				showHtmlFile(player, "data/html/seven_signs/rift/NotInWaitingRoom.htm", npc);
				return;
			}
			if (!p.isOnline() || !p.isSpawned() || p.isAlikeDead() || p.isProcessingTransaction() || ((originalParty != null) && (p.getParty() != originalParty))) { return; }
		}

		if ((player.getParty() != originalParty) || ((originalParty != null) && (originalParty.getPendingInvitation() || originalParty.getMemberCount() != members.size() || originalParty.getLeader() != player))) { return; }
		final int count = getNeededItems(type);
		for (Player p : members)
		{
			final Item item = p.getInventory().getItemByItemId(DIMENSIONAL_FRAGMENT_ITEM_ID);
			if ((item == null) || (item.getCount() < count))
			{
				showNoFragments(player, npc, count);
				return;
			}
		}

		final List<Byte> free = getFreeRooms(type);
		if (free.isEmpty()) { return; }
		final byte room = free.get(Rnd.get(free.size()));
		final List<Player> charged = new ArrayList<>();
		Party party = originalParty;
		boolean opened = false;
		try
		{
			// All invitation admission/acceptance and native Party mutations share this monitor.
			if (personalSolo && !PersonalCharacterQoLService.getInstance().isSoloRiftEnabled(player)) { return; }
			for (Player p : members)
			{
				if (!p.destroyItemByItemId(ItemProcessType.FEE, DIMENSIONAL_FRAGMENT_ITEM_ID, count, null, false))
				{
					showNoFragments(player, npc, count);
					return;
				}
				charged.add(p);
			}
			if (party == null)
			{
				party = new Party(player, PartyDistributionType.FINDERS_KEEPERS);
				player.setParty(party);
			}
			new DimensionalRift(party, type, room, originalParty == null ? player : null, personalSolo);
			opened = true;
		}
		catch (RuntimeException e)
		{
			LOGGER.log(Level.WARNING, "Dimensional Rift admission failed; refunding only successfully charged members.", e);
		}
		finally
		{
			if (!opened)
			{
				for (Player p : charged) { p.addItem(ItemProcessType.REFUND, DIMENSIONAL_FRAGMENT_ITEM_ID, count, null, false); }
				if ((originalParty == null) && (party != null) && !party.isInDimensionalRift() && (party.getMemberCount() == 1) && (party.getLeader() == player) && (player.getParty() == party)) { party.disbandParty(); }
			}
		}
	}

	private void showNoFragments(Player player, Npc npc, int count)
	{
		final NpcHtmlMessage html = new NpcHtmlMessage(npc.getObjectId());
		html.setFile(player, "data/html/seven_signs/rift/NoFragments.htm");
		html.replace("%npc_name%", npc.getName());
		html.replace("%count%", Integer.toString(count));
		player.sendPacket(html);
	}
	
	public void killRift(DimensionalRift d)
	{
		if (d != null) { d.killRift(); }
	}
	
	private int getNeededItems(byte type)
	{
		switch (type)
		{
			case 1:
			{
				return GeneralConfig.RIFT_ENTER_COST_RECRUIT;
			}
			case 2:
			{
				return GeneralConfig.RIFT_ENTER_COST_SOLDIER;
			}
			case 3:
			{
				return GeneralConfig.RIFT_ENTER_COST_OFFICER;
			}
			case 4:
			{
				return GeneralConfig.RIFT_ENTER_COST_CAPTAIN;
			}
			case 5:
			{
				return GeneralConfig.RIFT_ENTER_COST_COMMANDER;
			}
			case 6:
			{
				return GeneralConfig.RIFT_ENTER_COST_HERO;
			}
			default:
			{
				throw new IndexOutOfBoundsException();
			}
		}
	}

	/**
	 * Side-effect-free entry authority used by readiness observers.
	 * @param type the canonical Rift type, 1..6
	 * @return immutable current entry facts, or an unsupported snapshot
	 */
	public EntryReadinessSnapshot entryReadiness(byte type)
	{
		if ((type < 1) || (type > 6))
		{
			return EntryReadinessSnapshot.unsupported(type);
		}
		final DimensionalRiftRoom waitingRoom = getRoom((byte) 0, (byte) 0);
		final Map<Byte, DimensionalRiftRoom> rooms = _rooms.get(type);
		if ((waitingRoom == null) || (rooms == null) || rooms.isEmpty())
		{
			return EntryReadinessSnapshot.unsupported(type);
		}
		final Location destination = waitingRoom.getTeleportCoorinates();
		final List<Byte> bossRooms = rooms.values().stream().filter(DimensionalRiftRoom::isBossRoom).map(DimensionalRiftRoom::getRoom).sorted().toList();
		final int occupiedRooms = (int) rooms.values().stream().filter(DimensionalRiftRoom::isPartyInside).count();
		final int capacity = Math.max(0, rooms.size() - 1);
		return new EntryReadinessSnapshot(type, true, DIMENSIONAL_FRAGMENT_ITEM_ID, getNeededItems(type), GeneralConfig.RIFT_MIN_PARTY_SIZE, destination.getX(), destination.getY(), destination.getZ(), 0, bossRooms, occupiedRooms, capacity, occupiedRooms < capacity);
	}

	public record EntryReadinessSnapshot(byte type, boolean supported, int entryItemId, int entryItemCount, int minimumPartySize, int destinationX, int destinationY, int destinationZ, int destinationInstanceId, List<Byte> bossRoomIds, int occupiedRooms, int capacity, boolean entryCapacityAvailable)
	{
		public EntryReadinessSnapshot
		{
			bossRoomIds = List.copyOf(bossRoomIds);
		}

		private static EntryReadinessSnapshot unsupported(byte type)
		{
			return new EntryReadinessSnapshot(type, false, 0, 0, 0, 0, 0, 0, 0, List.of(), 0, 0, false);
		}
	}
	
	public void showHtmlFile(Player player, String file, Npc npc)
	{
		final NpcHtmlMessage html = new NpcHtmlMessage(npc.getObjectId());
		html.setFile(player, file);
		html.replace("%npc_name%", npc.getName());
		player.sendPacket(html);
	}
	
	public void handleCheat(Player player, Npc npc)
	{
		showHtmlFile(player, "data/html/seven_signs/rift/Cheater.htm", npc);
		if (!player.isGM())
		{
			LOGGER.warning(player + " was cheating in dimension rift area!");
			PunishmentManager.handleIllegalPlayerAction(player, "Warning!! Character " + player.getName() + " tried to cheat in dimensional rift.", GeneralConfig.DEFAULT_PUNISH);
		}
	}
	
	public boolean isAllowedEnter(byte type)
	{
		int count = 0;
		for (DimensionalRiftRoom room : _rooms.get(type).values())
		{
			if (room.isPartyInside())
			{
				count++;
			}
		}
		
		return (count < (_rooms.get(type).size() - 1));
	}
	
	public List<Byte> getFreeRooms(byte type)
	{
		final List<Byte> list = new ArrayList<>();
		for (DimensionalRiftRoom room : _rooms.get(type).values())
		{
			if (!room.isPartyInside())
			{
				list.add(room.getRoom());
			}
		}
		
		return list;
	}
	
	private static class SingletonHolder
	{
		protected static final DimensionalRiftManager INSTANCE = new DimensionalRiftManager();
	}
}
