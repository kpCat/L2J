package org.l2jmobius.tests.phantoms;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;

import org.l2jmobius.tests.phantoms.PhantomTestDatabaseGuard.ValidatedSettings;
import org.l2jmobius.tests.phantoms.PhantomTestSchemaManifest.Snapshot;
import org.l2jmobius.tests.phantoms.StrictSqlScriptRunner.ScriptInfo;

/** Create once on the existing local MariaDB. No reset, account replacement or arbitrary target. */
public final class PhantomIsolatedTestDatabase
{
	static final String DATABASE = "l2jmobiush5_phantom_test_073j";
	static final String USER = "l2j_phantom_073j";
	private static final String SERVER = "jdbc:mysql://127.0.0.1:3308/";
	static final String BASE_URL = SERVER + DATABASE + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8";
	static final String URL = BASE_URL + "&queryInterceptors=" + PhantomTestSchemaFence.class.getName()
		+ "&connectionLifecycleInterceptors=" + PhantomTestSchemaFence.class.getName();
	private static final String ACCOUNT = "'" + USER + "'@'127.0.0.1'";
	// In MariaDB database-level grants underscores are wildcards even inside identifiers.
	private static final String SCOPE = "`" + DATABASE.replace("_", "\\_") + "`.*";

	private PhantomIsolatedTestDatabase() { }

	public static void main(String[] args) throws Exception
	{
		final Path module = Path.of(System.getProperty("phantom.module.root")).toRealPath();
		final Path local = module.resolve(PhantomTestDatabaseGuard.LOCAL_CONFIG_DIRECTORY);
		final Path config = local.resolve(PhantomTestDatabaseGuard.LOCAL_CONFIG_FILE);
		final Path manifest = PhantomTestSchemaManifest.localPath(module);
		final var scripts = PhantomTestSchemaManifest.inventory(module);
		final var snapshot = PhantomTestSchemaManifest.fromScripts(scripts);
		if (List.of(args).equals(List.of("--check")))
		{
			PhantomTestSchemaManifest.requireExact(snapshot, PhantomTestSchemaManifest.read(manifest));
			verify(PhantomTestDatabaseGuard.validate(module, config), snapshot);
			System.out.println("Isolated TEST verified " + snapshot);
			return;
		}
		if (!List.of(args).equals(List.of("--create-only")) || !SERVER.equals(System.getenv("PHANTOM_DB_ADMIN_URL")))
		{
			throw new IllegalArgumentException("Require --create-only and the fixed loopback administrative endpoint.");
		}
		Files.createDirectories(local);
		if (!local.toRealPath().equals(local) || Files.isSymbolicLink(local)) { throw new IllegalStateException("Unsafe local path"); }
		final Path lockFile = local.resolve("test-db.lock");
		for (var file : List.of(config, manifest, lockFile, local.resolve("schema-manifest.properties.tmp")))
		{
			if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) { throw new IllegalStateException("Existing local TEST inputs or lock"); }
		}
		try (var lock = PhantomProvisioningLock.acquire(lockFile))
		{
			create(config, scripts, snapshot);
			PhantomTestSchemaManifest.writeAtomic(manifest, snapshot);
			verify(PhantomTestDatabaseGuard.validate(module, config), snapshot);
		}
		System.out.println("Created " + DATABASE + " " + snapshot);
	}

	private static void create(Path config, List<ScriptInfo> scripts, Snapshot snapshot) throws Exception
	{
		try (var admin = DriverManager.getConnection(SERVER, System.getenv("PHANTOM_DB_ADMIN_USER"), System.getenv("PHANTOM_DB_ADMIN_PASSWORD"));
			var ddl = admin.createStatement())
		{
			try (var row = ddl.executeQuery("SELECT @@port, DATABASE(), (SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='" + DATABASE
				+ "'), (SELECT COUNT(*) FROM mysql.user WHERE User='" + USER + "'), (SELECT COUNT(*) FROM mysql.db WHERE User='" + USER
				+ "' OR REPLACE(Db,CHAR(92),'')='" + DATABASE + "'), (SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE USER='" + USER + "' OR DB='" + DATABASE + "')"))
			{
				if (!row.next() || row.getInt(1) != 3308 || row.getString(2) != null || row.getLong(3) + row.getLong(4) + row.getLong(5) + row.getLong(6) != 0)
				{ throw new SQLException("Existing TEST schema, account, grant or connection. Nothing replaced."); }
			}
			final byte[] secret = new byte[32];
			new SecureRandom().nextBytes(secret);
			final String password = HexFormat.of().formatHex(secret);
			Files.writeString(config, "Driver = com.mysql.cj.jdbc.Driver\nURL = " + URL + "\nLogin = " + USER + "\nPassword = " + password
				+ "\nMaximumDatabaseConnections = 4\nTestDatabaseConnections = false\nBackupDatabase = false\nMySqlBinLocation =\nBackupPath =\nBackupDays = 0\n", StandardOpenOption.CREATE_NEW);
			ddl.execute("CREATE DATABASE `" + DATABASE + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
			try
			{
				ddl.execute("CREATE USER " + ACCOUNT + " IDENTIFIED BY '" + password + "'");
			}
			catch (SQLException failure) { throw new SQLException("Failed to create isolated user", failure.getSQLState(), failure.getErrorCode()); }
			ddl.execute("GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, INDEX ON " + SCOPE + " TO " + ACCOUNT);
			try (var test = DriverManager.getConnection(URL, USER, password); var statement = test.createStatement())
			{
				identity(test);
				for (var script : scripts)
				{
					StrictSqlScriptRunner.executeStatements(script, sql ->
					{
						// The database was just created. The installer needs no DROP privilege.
						if (!sql.matches("(?is)^\\s*DROP TABLE IF EXISTS [`a-z0-9_]+\\s*$")) { statement.execute(sql); }
					});
				}
				PhantomTestSchemaManifest.writeDatabaseMetadata(test, snapshot);
				PhantomTestSchemaManifest.requireExactDatabaseMetadata(test, snapshot);
			}
			finally { ddl.execute("REVOKE CREATE, INDEX ON " + SCOPE + " FROM " + ACCOUNT); }
		}
	}

	private static void identity(Connection connection) throws SQLException
	{
		try (var query = connection.createStatement(); var row = query.executeQuery("SELECT DATABASE(), @@port, CURRENT_USER()"))
		{
			if (!row.next() || !DATABASE.equals(row.getString(1)) || row.getInt(2) != 3308 || !(USER + "@127.0.0.1").equals(row.getString(3)))
			{ throw new SQLException("Unexpected TEST database identity"); }
		}
	}

	static void verify(ValidatedSettings settings, Snapshot snapshot) throws Exception
	{
		if (!USER.equals(settings.login()) || !URL.equals(settings.url())) { throw new SQLException("Unexpected TEST settings"); }
		try (var connection = DriverManager.getConnection(URL, USER, settings.password()); var statement = connection.createStatement())
		{
			identity(connection);
			PhantomTestSchemaManifest.requireExactDatabaseMetadata(connection, snapshot);
			boolean scoped = false;
			try (var rows = statement.executeQuery("SHOW GRANTS"))
			{
				while (rows.next())
				{
					final String grant = rows.getString(1);
					if (grant.startsWith("GRANT USAGE ON *.* TO ")) { continue; }
					if (grant.endsWith(" ON `test`.* TO PUBLIC") || grant.endsWith(" ON `test\\_%`.* TO PUBLIC")) { continue; }
					if (!grant.startsWith("GRANT SELECT, INSERT, UPDATE, DELETE ON " + SCOPE + " TO ") || grant.contains("WITH GRANT OPTION"))
					{ throw new SQLException("Unexpected TEST privilege"); }
					scoped = true;
				}
			}
			if (!scoped) { throw new SQLException("Missing TEST grant"); }
			try
			{
				connection.setCatalog("test_unavailable_073j");
				throw new SQLException("Missing TEST catalog guard");
			}
			catch (SQLException expected) { if (expected.getErrorCode() != 7301) { throw expected; } }
			// Probe the query interceptor with a local alias. Even an absent interceptor touches no external table.
			try
			{
				statement.executeQuery("SELECT test_other_073j.value FROM (SELECT 1 AS value) test_other_073j");
				throw new SQLException("Missing TEST statement guard");
			}
			catch (SQLException expected)
			{
				if (!(expected.getCause() instanceof IllegalStateException cause) || !"Foreign TEST statement".equals(cause.getMessage())) { throw expected; }
			}
			identity(connection);
			try (var rows = statement.executeQuery("SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE ID<>CONNECTION_ID() AND USER='" + USER + "'"))
			{
				if (!rows.next() || rows.getInt(1) != 0) { throw new SQLException("Concurrent TEST connection"); }
			}
		}
	}
}
