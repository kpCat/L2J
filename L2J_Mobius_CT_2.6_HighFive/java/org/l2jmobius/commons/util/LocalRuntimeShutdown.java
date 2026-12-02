/* Copyright (c) 2013 L2jMobius */
package org.l2jmobius.commons.util;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import org.l2jmobius.commons.threads.ThreadPool;

/** Opt-in local operator transport to the stock shutdown; no gameplay or Attach authority. */
public final class LocalRuntimeShutdown
{
	private static final Logger LOGGER = Logger.getLogger(LocalRuntimeShutdown.class.getName());
	private static final long DOTNET_EPOCH_TICKS = 621355968000000000L;
	private static final String BARTZ_OWNER = "PHANTOM-OWNER-PLAY-002";
	private static final Path BARTZ_DIST = Path.of("D:/Codex/repos/L2J-phantom-world/L2J_Mobius_CT_2.6_HighFive/dist");
	private static volatile BartzControl _bartzControl;

	private LocalRuntimeShutdown() { }

	private static String controlOwner()
	{
		if (Boolean.getBoolean("phantom.task074.control"))
		{
			for (String key : System.getProperties().stringPropertyNames())
			{
				if (key.startsWith("phantom.task") && key.endsWith(".control") && !key.equals("phantom.task074.control") && Boolean.getBoolean(key)) { throw new IllegalArgumentException("Mixed local runtime authority is forbidden."); }
			}
			return "TASK074_LIVING_SYSTEMS";
		}
		if (Boolean.getBoolean("phantom.task073.control"))
		{
			for (String key : System.getProperties().stringPropertyNames())
			{
				if (key.startsWith("phantom.task") && key.endsWith(".control") && !key.equals("phantom.task073.control") && Boolean.getBoolean(key)) { throw new IllegalArgumentException("Mixed local runtime authority is forbidden."); }
			}
			return "TASK073_EARNED_LIFE";
		}
		if (Boolean.getBoolean("phantom.task072.control"))
		{
			for (String key : System.getProperties().stringPropertyNames())
			{
				if (key.startsWith("phantom.task") && key.endsWith(".control") && !key.equals("phantom.task072.control") && Boolean.getBoolean(key)) { throw new IllegalArgumentException("Mixed local runtime authority is forbidden."); }
			}
			return "TASK072_SUSTAINABLE_LIFE";
		}
		if ((Boolean.getBoolean("phantom.task064.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task065.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task066.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task066r2.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task067.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task068.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task069.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task070.control") ? 1 : 0) + (Boolean.getBoolean("phantom.task071.control") ? 1 : 0) > 1) { throw new IllegalArgumentException("Mixed local runtime authority is forbidden."); }
		if (Boolean.getBoolean("phantom.task071.control")) { return "TASK071_LIVING_COMBAT"; }
		if (Boolean.getBoolean("phantom.task070.control")) { return "TASK070_ECONOMY_QOL"; }
		if (Boolean.getBoolean("phantom.task069.control")) { return "TASK069_PLAYABLE_RELEASE"; }
		if (Boolean.getBoolean("phantom.task068.control")) { return "TASK068_LIVING_ECONOMY"; }
		if (Boolean.getBoolean("phantom.task067.control")) { return "TASK067_PERSONAL_ADVENTURE"; }
		if (Boolean.getBoolean("phantom.task066r2.control")) { return "TASK066R2_FARM_ECONOMY"; }
		if (Boolean.getBoolean("phantom.task066.control")) { return "TASK066_FARM_ECONOMY"; }
		return Boolean.getBoolean("phantom.task065.control") ? "TASK065_LIVING_PRESENCE" : "TASK064_CAMPAIGN";
	}

	private static boolean enabled()
	{
		controlOwner();
		if (Boolean.getBoolean("phantom.task074.control")) { return true; }
		if (Boolean.getBoolean("phantom.task073.control")) { return true; }
		if (Boolean.getBoolean("phantom.task072.control")) { return true; }
		return Boolean.getBoolean("phantom.task064.control") || Boolean.getBoolean("phantom.task065.control") || Boolean.getBoolean("phantom.task066.control") || Boolean.getBoolean("phantom.task066r2.control") || Boolean.getBoolean("phantom.task067.control") || Boolean.getBoolean("phantom.task068.control") || Boolean.getBoolean("phantom.task069.control") || Boolean.getBoolean("phantom.task070.control") || Boolean.getBoolean("phantom.task071.control");
	}

	private static String taskNumber() { return "TASK074_LIVING_SYSTEMS".equals(controlOwner()) ? "074" : "TASK073_EARNED_LIFE".equals(controlOwner()) ? "073" : "TASK072_SUSTAINABLE_LIFE".equals(controlOwner()) ? "072" : "TASK071_LIVING_COMBAT".equals(controlOwner()) ? "071" : "TASK070_ECONOMY_QOL".equals(controlOwner()) ? "070" : "TASK069_PLAYABLE_RELEASE".equals(controlOwner()) ? "069" : "TASK068_LIVING_ECONOMY".equals(controlOwner()) ? "068" : "TASK067_PERSONAL_ADVENTURE".equals(controlOwner()) ? "067" : "TASK066R2_FARM_ECONOMY".equals(controlOwner()) ? "066r2" : "TASK066_FARM_ECONOMY".equals(controlOwner()) ? "066" : "TASK065_LIVING_PRESENCE".equals(controlOwner()) ? "065" : "064"; }
	private static boolean ownSchema(String schema) { return taskNumber().equals("074") ? schema.matches("l2jmobiush5_phantom_(test|release)_074") : taskNumber().equals("073") ? schema.matches("l2jmobiush5_phantom_(test|release)_073") : taskNumber().equals("072") ? schema.matches("l2jmobiush5_phantom_(test|release)_072") : taskNumber().equals("071") ? schema.matches("l2jmobiush5_phantom_(test|release)_071") : taskNumber().equals("070") ? schema.matches("l2jmobiush5_phantom_(test|release)_070") : taskNumber().equals("069") ? schema.matches("l2jmobiush5_phantom_(test|release)_069") : taskNumber().equals("068") ? schema.matches("l2jmobiush5_phantom_(test|release)_068") : taskNumber().equals("067") ? schema.matches("l2jmobiush5_personal_(test|release)_067") : taskNumber().equals("066r2") ? schema.matches("l2jmobiush5_phantom_(test|release)_066r2") : schema.matches("l2jmobiush5_phantom_(test_" + taskNumber() + "|release_" + taskNumber() + "a)"); }

	static boolean validTask065Root(Path root, Path module, boolean fixture)
	{
		return root.equals(fixture ? module.resolve(".phantom-local/task065/runtime") : module.getRoot().resolve("PhantomWorld/Living-Presence-065-candidate"));
	}

	static boolean validTask066Root(Path root, Path module, boolean fixture)
	{
		return root.equals(fixture ? module.getParent().resolve(".phantom-local/task066/runtime") : module.getRoot().resolve("PhantomWorld/Farm-Economy-066-candidate"));
	}

	static boolean validTask068Root(Path root, Path module, boolean fixture)
	{
		return module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") && root.equals(fixture ? module.getParent().resolve(".phantom-local/task068/runtime-test") : module.getRoot().resolve("PhantomWorld/Living-Economy-068-candidate"));
	}

	/** Validate before ordinary Main can open a database or listener. Other runtimes remain disabled. */
	public static void validateLaunch(String role) throws Exception
	{
		if (bartzLaunch(role))
		{
			if (enabled()) { throw new IllegalArgumentException("Mixed Bartz shutdown authority."); }
			final Path root = runtimeRoot(role);
			final Path jar = root.resolve("libs/GameServer.jar");
			final Path loaded = Path.of(LocalRuntimeShutdown.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
			if (!jar.equals(loaded) || !validBartzJdbc(read(root.resolve("game/config/Database.ini")).getProperty("URL", "")))
			{
				throw new IllegalArgumentException("Bartz GameServer JAR or JDBC identity mismatch.");
			}
			return;
		}
		if (!enabled()) { return; }
		final Path root = runtimeRoot(role);
		final Properties owner = read(root.resolve("ownership" + taskNumber() + ".properties"));
		final String schema = owner.getProperty("schema", "");
		if (!"1".equals(owner.getProperty("version")) || !controlOwner().equals(owner.getProperty("owner"))
			|| !ownSchema(schema)
			|| !(schema.endsWith("test_" + taskNumber()) ? "MUTABLE_FIXTURE" : "RELEASE_CANDIDATE").equals(owner.getProperty("role"))
			|| !root.equals(Path.of(owner.getProperty("runtimeRoot", "")).toAbsolutePath().normalize()))
		{
			throw new IllegalArgumentException("TASK064 runtime root/schema/owner mismatch.");
		}
		if (taskNumber().equals("065") && !validTask065Root(root, Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize(), schema.endsWith("test_065"))) { throw new IllegalArgumentException("TASK065 exact fixture/candidate root required."); }
		if (taskNumber().equals("066") && !validTask066Root(root, Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize(), schema.endsWith("test_066"))) { throw new IllegalArgumentException("TASK066 exact fixture/candidate root required."); }
		if (taskNumber().equals("066r2"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_066r2") ? module.getParent().resolve(".phantom-local/task066r2/runtime") : module.getRoot().resolve("PhantomWorld/Farm-Economy-066-R2-candidate");
			if (!root.equals(expected)) { throw new IllegalArgumentException("TASK066R2 exact fixture/candidate root required."); }
		}
		if (taskNumber().equals("067"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_067") ? module.getParent().resolve(".phantom-local/task067/native-test") : module.getRoot().resolve("PhantomWorld/Personal-Adventure-067-candidate");
			if (!root.equals(expected)) { throw new IllegalArgumentException("TASK067 exact fixture/candidate root required."); }
		}
		if (taskNumber().equals("068"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			if (!validTask068Root(root, module, schema.endsWith("test_068"))) { throw new IllegalArgumentException("TASK068 exact fixture/candidate root required."); }
		}
		if (taskNumber().equals("069"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_069") ? module.getParent().resolve(".phantom-local/task069/runtime-test") : module.getRoot().resolve("PhantomWorld/Playable-069-candidate");
			if (!module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") || !root.equals(expected)) { throw new IllegalArgumentException("TASK069 exact fixture/candidate root required."); }
		}
		if (taskNumber().equals("070"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_070") ? module.getParent().resolve(".phantom-local/task070/runtime-test") : module.getRoot().resolve("PhantomWorld/Economy-QoL-070-candidate");
			if (!module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") || !root.equals(expected)) { throw new IllegalArgumentException("TASK070 exact fixture/candidate root required."); }
		}
		if (taskNumber().equals("071"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_071") ? module.getParent().resolve(".phantom-local/task071/runtime-test") : module.getRoot().resolve("PhantomWorld/Living-Combat-071-candidate");
			if (!module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") || !root.equals(expected)
				|| !schema.equals(System.getProperty("phantom.economy.schema"))
				|| !owner.getProperty("installationId", "").matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
				|| !owner.getProperty("installationId").equals(System.getProperty("phantom.economy.installation")))
			{ throw new IllegalArgumentException("TASK071 exact root/schema/installation required."); }
		}
		if (taskNumber().equals("072"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_072") ? module.getParent().resolve(".phantom-local/task072/runtime-test") : module.getRoot().resolve("PhantomWorld/Sustainable-Life-072-candidate");
			if (!module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") || !root.equals(expected)
				|| !schema.equals(System.getProperty("phantom.economy.schema"))
				|| !owner.getProperty("installationId", "").matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
				|| !owner.getProperty("installationId").equals(System.getProperty("phantom.economy.installation")))
			{ throw new IllegalArgumentException("TASK072 exact root/schema/installation required."); }
		}
		if (taskNumber().equals("073"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_073") ? module.getParent().resolve(".phantom-local/task073/runtime-test") : module.getRoot().resolve("PhantomWorld/Earned-Life-073-candidate");
			if (!module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") || !root.equals(expected)
				|| !schema.equals(System.getProperty("phantom.economy.schema"))
				|| !owner.getProperty("installationId", "").matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
				|| !owner.getProperty("installationId").equals(System.getProperty("phantom.economy.installation")))
			{ throw new IllegalArgumentException("TASK073 exact root/schema/installation required."); }
		}
		if (taskNumber().equals("074"))
		{
			final Path module = Path.of(owner.getProperty("sourceModuleRoot", "")).toAbsolutePath().normalize();
			final Path expected = schema.endsWith("test_074") ? module.getParent().resolve(".phantom-local/task074/runtime-test") : module.getRoot().resolve("PhantomWorld/Living-Systems-074-candidate");
			if (!module.getFileName().toString().equals("L2J_Mobius_CT_2.6_HighFive") || !root.equals(expected)
				|| !schema.equals(System.getProperty("phantom.economy.schema"))
				|| !owner.getProperty("installationId", "").matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
				|| !owner.getProperty("installationId").equals(System.getProperty("phantom.economy.installation")))
			{ throw new IllegalArgumentException("TASK074 exact root/schema/installation required."); }
		}
		final Properties database = read(Path.of("config/Database.ini").toAbsolutePath());
		if (!validJdbc(database.getProperty("URL", ""), schema))
		{
			throw new IllegalArgumentException("TASK064 JDBC endpoint mismatch.");
		}
		final Path jar = root.resolve("libs/" + role + ".jar");
		final Path loaded = Path.of(LocalRuntimeShutdown.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
		if (!jar.equals(loaded) || !sha256(jar).equalsIgnoreCase(owner.getProperty(role.equals("GameServer") ? "gameJarSha256" : "loginJarSha256", "")))
		{
			throw new IllegalArgumentException("TASK064 whole JAR provenance mismatch.");
		}
	}

	public static void start(String role, Runnable stockShutdown) throws Exception
	{
		start(role, () -> true, stockShutdown);
	}

	/** Keep a valid operator request pending while its accepted native writers drain. */
	public static void start(String role, java.util.function.BooleanSupplier drained, Runnable stockShutdown) throws Exception
	{
		final boolean bartz = bartzLaunch(role);
		if (!bartz && !enabled()) { return; }
		validateLaunch(role);
		final Path root = runtimeRoot(role);
		final String runtime = System.getProperty("phantom.localplay.runtime");
		final long pid = ProcessHandle.current().pid();
		final Path operator = bartz ? root.getParent().getParent().resolve(".phantom-local/owner-play-002/operator") : null;
		final Path recordPath = bartz ? operator.resolve("GameServer.json") : root.resolve("local-play/pids/" + role + ".json");
		if (!Files.isRegularFile(recordPath, LinkOption.NOFOLLOW_LINKS) || !recordPath.equals(recordPath.toRealPath()) || Files.size(recordPath) > 4096) { throw new IllegalArgumentException("TASK064 bounded own PID record required."); }
		final String record = Files.readString(recordPath, StandardCharsets.UTF_8).replace("\ufeff", "").strip();
		final var identity = Pattern.compile("\\{\"format\":2,\"role\":\"" + role + "\",\"pid\":" + pid + ",\"startTimeUtcTicks\":([0-9]+),\"jar\":\"" + role + "\\.jar\",\"runtime\":\"" + runtime + "\"\\}").matcher(record);
		if (!identity.matches()) { throw new IllegalArgumentException("TASK064 PID record mismatch."); }
		final long ticks = Long.parseLong(identity.group(1));
		if (((ticks - DOTNET_EPOCH_TICKS) / 10000L) != ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli()) { throw new IllegalArgumentException("TASK064 PID incarnation mismatch."); }
		final Path directory = bartz ? operator : root.resolve("local-play/control");
		if (!directory.equals(directory.toRealPath())) { throw new IllegalArgumentException("TASK064 control alias forbidden."); }
		final AtomicBoolean requested = new AtomicBoolean();
		final AtomicBoolean dispatched = new AtomicBoolean();
		final BartzControl control = bartz ? new BartzControl(directory, runtime, pid, ticks, requested, dispatched) : null;
		// One operator poll uses the existing shared pool, independently of Phantom population.
		ThreadPool.scheduleAtFixedRate(() ->
		{
			if (dispatched.get()) { return; }
			final Path file = directory.resolve("stop-" + role + ".properties");
			try
			{
				// Authorization is accepted once for this exact running incarnation. Its deadline
				// governs admission, not the duration of already accepted native work.
				if (requested.get())
				{
					if (drained.getAsBoolean() && dispatched.compareAndSet(false, true)) { ThreadPool.execute(stockShutdown); }
					return;
				}
				if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) { return; }
				final long now = System.currentTimeMillis();
				final boolean accepted;
				if (bartz)
				{
					final Path claimed = directory.resolve("claimed-GameServer-" + control.nonce + ".properties");
					Files.move(file, claimed, StandardCopyOption.ATOMIC_MOVE);
					try { accepted = validBartzRequest(read(claimed), runtime, pid, ticks, control.nonce, now); }
					finally { Files.deleteIfExists(claimed); }
				}
				else
				{
					accepted = validRequest(read(file), runtime, role, pid, ticks, now);
					Files.move(file, directory.resolve((accepted ? "accepted-" : "rejected-") + role + "-" + System.nanoTime() + ".properties"), StandardCopyOption.ATOMIC_MOVE);
				}
				if (accepted && requested.compareAndSet(false, true))
				{
					LOGGER.info((bartz ? "Bartz" : "TASK064") + " identity-verified stock shutdown requested for " + role + ".");
				}
			}
			catch (Exception exception) { LOGGER.fine("TASK064 shutdown request rejected: " + exception.getClass().getSimpleName()); }
		}, 500, 500);
		if (bartz)
		{
			_bartzControl = control;
			control.publish("ready", false);
		}
	}

	private static boolean bartzLaunch(String role)
	{
		return role.equals("GameServer") && role.equals(System.getProperty("phantom.localplay.role"))
			&& BARTZ_DIST.isAbsolute() && BARTZ_DIST.resolve("game").equals(Path.of("").toAbsolutePath().normalize());
	}

	static boolean validBartzJdbc(String url)
	{
		return url.matches("jdbc:(?:mysql|mariadb)://127\\.0\\.0\\.1:33331/l2jmobiush5_phantom_test_131\\?useSSL=false(?:&allowPublicKeyRetrieval=true)?(?:&serverTimezone=UTC)?(?:&connectTimeout=10000)?");
	}

	static boolean validBartzRequest(Properties request, String runtime, long pid, long ticks, String nonce, long now)
	{
		return nonce.equals(request.getProperty("nonce")) && validRequest(request, BARTZ_OWNER, runtime, "GameServer", pid, ticks, now);
	}

	/** Invoked by the stock shutdown after STORE, knowledge flushes and final saves. */
	public static void stockShutdownCompleted()
	{
		final BartzControl control = _bartzControl;
		if (control == null || !control.dispatched.get()) { return; }
		try { control.publish("done", !control.knowledgeFailure.get()); }
		catch (Exception failure) { LOGGER.warning("Bartz shutdown receipt could not be published."); }
	}

	/** An incomplete stock drain leaves the process and its writers available for a retry. */
	public static void stockShutdownDeferred()
	{
		final BartzControl control = _bartzControl;
		if (control == null) { return; }
		control.requested.set(false);
		control.dispatched.set(false);
	}

	public static void finalKnowledgeSaveFailed()
	{
		final BartzControl control = _bartzControl;
		if (control != null) { control.knowledgeFailure.set(true); }
	}

	private static final class BartzControl
	{
		private final Path directory;
		private final String runtime;
		private final long pid;
		private final long ticks;
		private final String nonce = UUID.randomUUID().toString().replace("-", "");
		private final AtomicBoolean requested;
		private final AtomicBoolean dispatched;
		private final AtomicBoolean knowledgeFailure = new AtomicBoolean();

		private BartzControl(Path directory, String runtime, long pid, long ticks, AtomicBoolean requested, AtomicBoolean dispatched)
		{
			this.directory = directory;
			this.runtime = runtime;
			this.pid = pid;
			this.ticks = ticks;
			this.requested = requested;
			this.dispatched = dispatched;
		}

		private void publish(String phase, boolean knowledgeSaved) throws Exception
		{
			final Path destination = directory.resolve(phase + "-GameServer.properties");
			final Path temporary = Files.createTempFile(directory, "bartz-gameserver-", ".tmp");
			try
			{
				Files.writeString(temporary, "version=1\nowner=" + BARTZ_OWNER + "\nrole=GameServer\nruntime=" + runtime
					+ "\npid=" + pid + "\nstartTimeUtcTicks=" + ticks + "\nnonce=" + nonce + "\nknowledgeSaved=" + knowledgeSaved + "\n", StandardCharsets.US_ASCII);
				Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			}
			finally { Files.deleteIfExists(temporary); }
		}
	}

	static boolean validJdbc(String url, String schema)
	{
		return ownSchema(schema)
			&& url.matches("jdbc:(?:mysql|mariadb)://127\\.0\\.0\\.1:3308/" + schema + "\\?useSSL=false(?:&allowPublicKeyRetrieval=true)?(?:&serverTimezone=UTC)?(?:&characterEncoding=UTF-8)?");
	}

	static boolean validRequest(Properties request, String runtime, String role, long pid, long ticks, long now)
	{
		return validRequest(request, controlOwner(), runtime, role, pid, ticks, now);
	}

	private static boolean validRequest(Properties request, String owner, String runtime, String role, long pid, long ticks, long now)
	{
		try
		{
			final long deadline = Long.parseLong(request.getProperty("deadlineUtcMillis", ""));
			return "1".equals(request.getProperty("version")) && owner.equals(request.getProperty("owner"))
				&& runtime.equals(request.getProperty("runtime")) && role.equals(request.getProperty("role"))
				&& Long.toString(pid).equals(request.getProperty("pid")) && Long.toString(ticks).equals(request.getProperty("startTimeUtcTicks"))
				&& (deadline >= now) && (deadline <= now + 120000);
		}
		catch (NumberFormatException exception) { return false; }
	}

	private static Path runtimeRoot(String role) throws Exception
	{
		if (!role.equals(System.getProperty("phantom.localplay.role")) || !(role.equals("GameServer") || role.equals("LoginServer"))) { throw new IllegalArgumentException("TASK064 role mismatch."); }
		final Path cwd = Path.of("").toAbsolutePath().normalize();
		if (!cwd.equals(cwd.toRealPath()) || !cwd.getFileName().toString().equals(role.equals("GameServer") ? "game" : "login")) { throw new IllegalArgumentException("TASK064 working root mismatch."); }
		final Path root = cwd.getParent();
		final String normalized = root.toString().replace('/', '\\').replaceAll("\\\\+$", "").toLowerCase(Locale.ROOT);
		final String id = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8)));
		if (!id.equals(System.getProperty("phantom.localplay.runtime"))) { throw new IllegalArgumentException("TASK064 runtime marker mismatch."); }
		return root;
	}

	private static Properties read(Path file) throws Exception
	{
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !file.toAbsolutePath().normalize().equals(file.toRealPath()) || Files.size(file) > 8192) { throw new IllegalArgumentException("TASK064 bounded regular control/config file required."); }
		final Properties result = new Properties();
		try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { result.load(reader); }
		return result;
	}

	private static String sha256(Path file) throws Exception
	{
		try (var input = Files.newInputStream(file))
		{
			final var digest = MessageDigest.getInstance("SHA-256");
			final byte[] buffer = new byte[8192];
			for (int count; (count = input.read(buffer)) >= 0;) { digest.update(buffer, 0, count); }
			return HexFormat.of().formatHex(digest.digest());
		}
	}
}
