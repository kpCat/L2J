/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.tests.phantoms;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Properties;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.config.DatabaseConfig;
import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.FeatureConfig;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.GeoEngineConfig;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.PvpConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.data.xml.InitialEquipmentData;
import org.l2jmobius.gameserver.data.xml.InitialShortcutData;
import org.l2jmobius.gameserver.data.xml.MapRegionData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.TeleporterData;
import org.l2jmobius.gameserver.managers.DimensionalRiftManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.managers.ScriptManager;
import org.l2jmobius.gameserver.model.Location;
import org.l2jmobius.gameserver.model.actor.Npc;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.model.actor.instance.DungeonGatekeeper;
import org.l2jmobius.gameserver.model.groups.Party;
import org.l2jmobius.gameserver.model.groups.PartyDistributionType;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.qol.PersonalInstanceAdmissionService.EntryGroup;
import org.l2jmobius.gameserver.qol.PersonalInstanceAdmissionService.ManagedKamaloka;
import org.l2jmobius.gameserver.scripting.ScriptEngine;

/** Stock native entry, room and settlement controls on the marked TEST33332 lane. */
public final class PhantomDungeonExpedition026Native
{
	private static final String SCHEMA = "l2jmobiush5_phantom_test_026dungeon";
	private static final String URL = "jdbc:mysql://127.0.0.1:33332/" + SCHEMA + "?sslMode=DISABLED";
	private static final String ACCOUNT = "dungeon026fixture";

	public static void main(String[] args) throws Exception
	{
		check(args.length == 2 && !DatabaseFactory.isInitialized(), "Expected scratch and stock datapack.");
		final Path scratch = Path.of(args[0]).toRealPath();
		final Path datapack = Path.of(args[1]).toRealPath();
		final Path marker = scratch.resolve(".codex-owned.json");
		check(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && Files.size(marker) <= 4096, "Owned scratch marker missing.");
		final String ownership = Files.readString(marker);
		check(ownership.contains("\"task\":\"PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026\"")
			&& ownership.contains("\"run\":\"" + scratch.getFileName() + "\"")
			&& ownership.contains("\"absolute_root\":\"" + scratch.toString().replace("\\", "\\\\") + "\""), "Scratch marker drift.");
		check(Path.of("").toRealPath().equals(datapack) && Path.of(System.getProperty("java.io.tmpdir")).toRealPath().startsWith(scratch),
			"Expected stock datapack reads and owned temporary output.");
		final Path config = scratch.resolve("Database.test.ini");
		final Properties properties = new Properties();
		try (var reader = Files.newBufferedReader(config)) { properties.load(reader); }
		final String password = properties.getProperty("Password", "");
		check(URL.equals(properties.getProperty("URL")) && "dungeon026".equals(properties.getProperty("Login"))
			&& password.matches("[a-f0-9]{32}"), "Unexpected TEST connection settings.");
		try (var connection = DriverManager.getConnection(URL, "dungeon026", password);
			var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT DATABASE(), @@port, @@datadir"))
		{
			check(rows.next() && SCHEMA.equals(rows.getString(1)) && rows.getInt(2) == 33332
				&& Path.of(rows.getString(3)).toRealPath().equals(scratch.resolve("data").toRealPath()), "TEST socket/datadir mismatch.");
		}
		Player leader = null;
		Player peer = null;
		try
		{
			initialize(config, datapack);
			try (var connection = DatabaseFactory.getConnection(); var statement = connection.createStatement())
			{
				try (var rows = statement.executeQuery("SELECT (SELECT COUNT(*) FROM characters), (SELECT COUNT(*) FROM accounts)"))
				{
					check(rows.next() && rows.getInt(1) == 0 && rows.getInt(2) == 0, "Expected the stock fresh fixture schema.");
				}
				check(statement.executeUpdate("INSERT INTO accounts(login,password,accessLevel,lastServer) VALUES('" + ACCOUNT + "','DISABLED_TEST_ONLY',-1,1)") == 1,
					"Fixture account was not allocated.");
			}
			leader = player("Dungeon026Lead");
			peer = player("Dungeon026Peer");
			final Party party = new Party(leader, PartyDistributionType.FINDERS_KEEPERS);
			leader.setParty(party);
			peer.joinParty(party);
			check(leader.getParty() == party && peer.getParty() == party && party.getMemberCount() == 2, "Native Party2 not formed.");
			ssq(leader, 31114, 31120, "cata", new Location(42608, 143952, -5379), new Location(-52832, -250272, -7905));
			ssq(leader, 31095, 31103, "necro", new Location(-41568, 209344, -5085), new Location(-41568, 210128, -5088));
			for (var actor : List.of(leader, peer)) { actor.teleToLocation(new Location(-13915, 123822, -3112), false); }
			ack(leader, peer);
			kamaloka(datapack, party, leader, peer);
			rift(party, leader, peer);
			System.out.println("NATIVE_DUNGEON_026_ENTRY_AND_SETTLEMENT_PASS");
		}
		finally
		{
			try
			{
				if (leader != null && leader.getParty() != null)
				{
					final Party party = leader.getParty();
					if (party.isInDimensionalRift()) { party.getDimensionalRift().killRift(); }
					party.disbandParty();
				}
				for (Player actor : new Player[] { leader, peer })
				{
					if (actor != null) { actor.stopAllTasks(); actor.deleteMe(); }
				}
			}
			finally { ThreadPool.shutdown(); DatabaseFactory.close(); }
		}
	}

	private static void initialize(Path config, Path datapack) throws Exception
	{
		ServerConfig.load();
		ServerConfig.DATAPACK_ROOT = datapack.toFile();
		ServerConfig.SCRIPT_ROOT = datapack.resolve("data/scripts").toFile();
		PlayerConfig.load();
		PvpConfig.load();
		FeatureConfig.load();
		NpcConfig.load();
		RatesConfig.load();
		GeneralConfig.load();
		GeoEngineConfig.load();
		GeoEngineConfig.GEODATA_PATH = config.getParent().resolve("geo");
		DatabaseConfig.load(config.toString());
		check(URL.equals(DatabaseConfig.DATABASE_URL), "Native pool endpoint drift.");
		DatabaseFactory.initFromConfig(config.toString());
		PhantomHeadlessPlayerTestEnvironment.initializeOwnedPlayerInfrastructure();
		InitialEquipmentData.getInstance();
		InitialShortcutData.getInstance();
		MapRegionData.getInstance();
		ScriptEngine.getInstance().executeScript(ScriptEngine.MASTER_HANDLER_FILE);
	}

	private static Player player(String name)
	{
		final var template = PlayerTemplateData.getInstance().getTemplate(0);
		final Player actor = Player.create(template, ACCOUNT, name, new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, false));
		check(actor != null, "Fixture Player.create failed.");
		actor.getStat().setExp(actor.getStat().getExpForLevel(28));
		actor.getStat().setLevel((byte) 28);
		actor.setOnlineStatus(true, false);
		actor.spawnMe(-13915, 123822, -3112);
		actor.stopAllTasks();
		actor.setCurrentHp(actor.getMaxHp());
		actor.setCurrentMp(actor.getMaxMp());
		actor.getInventory().addItem(ItemProcessType.REWARD, 7079, 100, null, actor);
		return actor;
	}

	private static void kamaloka(Path datapack, Party party, Player leader, Player peer) throws Exception
	{
		ScriptEngine.getInstance().executeScript(datapack.resolve("data/scripts/instances/Kamaloka/Kamaloka.java"));
		final var script = ScriptManager.getInstance().getScript("Kamaloka");
		check(script instanceof ManagedKamaloka, "Exact native Kamaloka script absent.");
		final var nativeEntry = (ManagedKamaloka) script;
		final Npc captain = new Npc(NpcData.getInstance().getTemplate(30332));
		captain.spawnMe(-13900, 123822, -3112);
		try
		{
			final var roster = new EntryGroup(party, List.of(leader, peer));
			check(nativeEntry.enterKamaloka57(captain, peer, roster, () -> true) == null, "Nonleader admitted the roster.");
			check(nativeEntry.enterKamaloka57(captain, leader, roster, () -> false) == null, "Stale execution was admitted.");
			final var world = nativeEntry.enterKamaloka57(captain, leader, roster, () -> true);
			check(world != null && world.getTemplateId() == 57, "Native template57 was not admitted.");
			ack(leader, peer);
			check(leader.getInstanceId() == world.getInstanceId() && peer.getInstanceId() == world.getInstanceId()
				&& world.isAllowed(leader) && world.isAllowed(peer), "Both actors must physically enter the same exact Instance.");
			check(nativeEntry.enterKamaloka57(captain, leader, roster, () -> true) == null, "Managed re-entry was submitted.");
			check(!world.getParameters().getBoolean("KAMALOKA_BOSS_DEFEATED", false), "Entry was counted as victory.");
			world.destroy();
			await(() -> InstanceManager.getInstance().getWorld(world.getInstanceId()) == null, "Stock Kamaloka settlement.");
			ack(leader, peer);
			check(leader.getInstanceId() == 0 && peer.getInstanceId() == 0 && leader.getParty() == party && peer.getParty() == party,
				"Stock exit did not preserve the exact Party.");
			check(InstanceManager.getInstance().getInstanceTime(leader.getObjectId(), 57) <= System.currentTimeMillis(),
				"An aborted encounter created a victory reuse.");
			System.out.println("KAMALOKA57_NATIVE Party2/admission/actual_world/abort_exit=PASS boss=NOT_OBSERVED");
		}
		finally { captain.deleteMe(); }
	}

	private static void ssq(Player actor, int entryId, int exitId, String command, Location entrance, Location innerGate)
	{
		final var inbound = TeleporterData.getInstance().getHolder(entryId, "OTHER").getLocation(0);
		final var outbound = TeleporterData.getInstance().getHolder(exitId, "OTHER").getLocation(0);
		final var entry = new DungeonGatekeeper(NpcData.getInstance().getTemplate(entryId));
		final var exit = new DungeonGatekeeper(NpcData.getInstance().getTemplate(exitId));
		entry.spawnMe(entrance.getX(), entrance.getY(), entrance.getZ());
		exit.spawnMe(innerGate.getX(), innerGate.getY(), innerGate.getZ());
		try
		{
			actor.teleToLocation(entrance, false);
			ack(actor);
			check(entry.canInteract(actor) && DungeonGatekeeper.mayEnter(actor, actor.getObjectId(), "necro".equals(command)), "Native SSQ entry preflight.");
			entry.onBypassFeedback(actor, command + " 0");
			ack(actor);
			check(actor.isIn7sDungeon() && actor.calculateDistance3D(inbound.getX(), inbound.getY(), inbound.getZ()) < 128,
				"SSQ native landing not observed.");
			actor.teleToLocation(innerGate, false);
			ack(actor);
			check(exit.canInteract(actor), "Native SSQ exit is out of reach.");
			exit.onBypassFeedback(actor, "exit 0");
			ack(actor);
			check(!actor.isIn7sDungeon() && actor.calculateDistance3D(outbound.getX(), outbound.getY(), outbound.getZ()) < 128,
				"Paired SSQ native exit not observed.");
			System.out.println("SSQ_NATIVE " + command + " admission/actual_landing/paired_exit=PASS intervening_walk=NOT_OBSERVED");
		}
		finally { entry.deleteMe(); exit.deleteMe(); }
	}

	private static void rift(Party party, Player leader, Player peer) throws Exception
	{
		final var manager = DimensionalRiftManager.getInstance();
		final var roster = List.of(leader, peer);
		final Location postPoint = new Location(-114224, -181504, -6752);
		for (var actor : roster) { actor.teleToLocation(postPoint, false); }
		ack(leader, peer);
		final Npc post = new Npc(NpcData.getInstance().getTemplate(31488));
		post.spawnMe(postPoint.getX() + 10, postPoint.getY(), postPoint.getZ());
		try
		{
			final long leadBefore = fragments(leader);
			final long peerBefore = fragments(peer);
			check(manager.startManaged(peer, (byte) 1, post, roster, () -> true) == null, "Nonleader accepted.");
			check(manager.startManaged(leader, (byte) 1, post, roster, () -> false) == null, "Stale Rift offer accepted.");
			check(fragments(leader) == leadBefore && fragments(peer) == peerBefore, "Refused entry modified fragments.");
			final var entry = manager.startManaged(leader, (byte) 1, post, roster, () -> true);
			check(entry != null && entry.party() == party && entry.session() == party.getDimensionalRift(), "Native Rift session was not admitted.");
			ack(leader, peer);
			final var session = entry.session();
			final var room = session.currentMemberRoom(leader);
			check(room != null && room.equals(session.currentMemberRoom(peer)), "Rift Party did not physically enter one room.");
			check(!session.managedRoomAction(party, roster, leader, post, room, false),
				"A waiting-room entry post cannot exit the combat room.");
			check(leadBefore - fragments(leader) == entry.fragmentsPerMember() && peerBefore - fragments(peer) == entry.fragmentsPerMember(),
				"Exact native fee not charged to both actors.");
			check(manager.startManaged(leader, (byte) 1, post, roster, () -> true) == null, "Duplicate Rift admission accepted.");
			session.getSpawnTimerTask().run();
			final var original = manager.getRoom(room.tier(), room.room());
			final var resident = original.getSpawns().stream().map(spawn -> spawn.getLastSpawn()).filter(npc -> npc != null).findFirst().orElseThrow();
			check(room.equals(session.currentCombatRoom(leader, resident)), "Actual room spawn missing from the combat frame.");
			session.getTeleportTimerTask().run();
			ack(leader, peer);
			final var next = session.currentMemberRoom(leader);
			check(next != null && next.generation() > room.generation() && next.equals(session.currentMemberRoom(peer))
				&& session.currentCombatRoom(leader, resident) == null && !original.isOwnedBy(session), "Native transition retained old authority.");
			check(session.settleManaged(party, roster), "Exact native Rift settlement failed.");
			ack(leader, peer);
			check(!party.isInDimensionalRift() && roster.stream().allMatch(actor -> manager.checkIfInPeaceZone(actor.getX(), actor.getY(), actor.getZ())),
				"Native exit did not place both actors in the waiting room.");
			System.out.println("RIFT_NATIVE Party2/preflight/fees/actual_room/spawn/timer_transition/owner_exit=PASS");
		}
		finally { post.deleteMe(); }
	}

	private static long fragments(Player actor) { return actor.getInventory().getInventoryItemCount(7079, -1); }

	private static void ack(Player... actors)
	{
		for (Player actor : actors) { if (actor.isTeleporting()) { actor.onTeleported(); } }
	}

	private static void await(BooleanSupplier until, String reason) throws InterruptedException
	{
		final long deadline = System.nanoTime() + 15_000_000_000L;
		while (!until.getAsBoolean() && System.nanoTime() < deadline) { Thread.sleep(50); }
		check(until.getAsBoolean(), reason);
	}

	private static void check(boolean value, String message)
	{
		if (!value) { throw new AssertionError(message); }
	}
}
