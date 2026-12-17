package com.unical.config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Objects;

/** Creates a JDBC connection only when explicitly called by repository code. */
public final class JdbcConnectionFactory {
    private static final ThreadLocal<TransactionContext> CURRENT_TRANSACTION = new ThreadLocal<>();

    private JdbcConnectionFactory() {
    }

    public static Connection openConnection(DatabaseConfig config) throws SQLException {
        Objects.requireNonNull(config, "config");
        TransactionContext context = CURRENT_TRANSACTION.get();
        if (context != null) {
            if (!context.config().equals(config)) {
                throw new SQLException("A transaction cannot use a different database configuration");
            }
            return context.connectionView();
        }
        return DriverManager.getConnection(config.url());
    }

    static TransactionContext beginTransaction(DatabaseConfig config) throws SQLException {
        return beginTransaction(config, () -> DriverManager.getConnection(config.url()), null);
    }

    static TransactionContext beginTransaction(DatabaseConfig config, ConnectionOpener opener) throws SQLException {
        return beginTransaction(config, opener, null);
    }

    static TransactionContext beginTransaction(DatabaseConfig config, ConnectionOpener opener, Integer isolation)
            throws SQLException {
        if (CURRENT_TRANSACTION.get() != null) {
            throw new SQLException("Nested JDBC transactions are not supported");
        }
        Connection connection = opener.open();
        try {
            if (isolation != null) connection.setTransactionIsolation(isolation);
            connection.setAutoCommit(false);
            TransactionContext context = new TransactionContext(config, connection);
            CURRENT_TRANSACTION.set(context);
            return context;
        } catch (SQLException | RuntimeException e) {
            try { connection.close(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    public static boolean hasActiveTransaction() {
        return CURRENT_TRANSACTION.get() != null;
    }

    static void endTransaction(TransactionContext context) throws SQLException {
        if (CURRENT_TRANSACTION.get() != context) throw new SQLException("Transaction ownership was lost");
        CURRENT_TRANSACTION.remove();
        context.connection().close();
    }

    static final class TransactionContext {
        private final DatabaseConfig config;
        private final Connection connection;
        private final Connection view;
        TransactionContext(DatabaseConfig config, Connection connection) {
            this.config = config;
            this.connection = connection;
            this.view = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        if (method.getName().equals("close")) return null;
                        if (method.getName().equals("isClosed")) return connection.isClosed();
                        try { return method.invoke(connection, args); }
                        catch (InvocationTargetException e) { throw e.getCause(); }
                    });
        }
        DatabaseConfig config() { return config; }
        Connection connection() { return connection; }
        Connection connectionView() { return view; }
    }

    @FunctionalInterface
    interface ConnectionOpener { Connection open() throws SQLException; }
}
