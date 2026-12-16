package org.l2jmobius.tests.phantoms;

import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import com.mysql.cj.MysqlConnection;
import com.mysql.cj.Query;
import com.mysql.cj.interceptors.QueryInterceptor;
import com.mysql.cj.jdbc.interceptors.ConnectionLifecycleInterceptor;
import com.mysql.cj.log.Log;
import com.mysql.cj.protocol.Resultset;
import com.mysql.cj.protocol.ServerSession;

/** Additional client boundary for the two inherited MariaDB PUBLIC test grants. */
public final class PhantomTestSchemaFence implements QueryInterceptor, ConnectionLifecycleInterceptor
{
	private static final Pattern COMMENTS = Pattern.compile("(?s)/\\*(?![!Mm]).*?\\*/|(?:--\\s|#)[^\\r\\n]*");
	private static final Pattern FOREIGN = Pattern.compile("(?is)\\btest(?:_[^`\\s.\"]*)?[`\"]?\\s*\\.|^\\s*(?:USE|CALL|PREPARE|EXECUTE|DO|GRANT|REVOKE)\\b|/\\*(?:M)?!");

	@Override public PhantomTestSchemaFence init(MysqlConnection connection, Properties properties, Log log)
	{
		if (!PhantomIsolatedTestDatabase.USER.equals(connection.getUser())) { throw new IllegalStateException("Wrong TEST account"); }
		return this;
	}

	@Override public boolean setDatabase(String database) throws SQLException
	{
		if (!PhantomIsolatedTestDatabase.DATABASE.equals(database)) { throw new SQLException("Foreign TEST catalog", "42000", 7301); }
		return true;
	}

	@Override public <T extends Resultset> T preProcess(Supplier<String> sql, Query query)
	{
		final String statement = sql.get();
		if (statement == null || FOREIGN.matcher(COMMENTS.matcher(statement).replaceAll(" ")).find())
		{
			throw new IllegalStateException("Foreign TEST statement");
		}
		return null;
	}

	@Override public <T extends Resultset> T postProcess(Supplier<String> sql, Query query, T result, ServerSession session) { return null; }
	@Override public boolean executeTopLevelOnly() { return false; }
	@Override public void destroy() { }
	@Override public void close() { }
	@Override public boolean commit() { return true; }
	@Override public boolean rollback() { return true; }
	@Override public boolean rollback(Savepoint savepoint) { return true; }
	@Override public boolean setAutoCommit(boolean value) { return true; }
	@Override public boolean transactionBegun() { return true; }
	@Override public boolean transactionCompleted() { return true; }
}
