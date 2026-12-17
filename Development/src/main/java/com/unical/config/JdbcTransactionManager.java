package com.unical.config;

import java.sql.SQLException;
import java.util.Objects;

/** Owns a JDBC transaction; repositories invoked by the callback share its connection. */
public final class JdbcTransactionManager {
    private final DatabaseConfig config;
    private final JdbcConnectionFactory.ConnectionOpener opener;

    public JdbcTransactionManager(DatabaseConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        this.opener = null;
    }

    JdbcTransactionManager(DatabaseConfig config, JdbcConnectionFactory.ConnectionOpener opener) {
        this.config = Objects.requireNonNull(config, "config");
        this.opener = Objects.requireNonNull(opener, "opener");
    }

    public <T> T execute(TransactionWork<T> work) {
        return execute(work, null);
    }

    /** Executes a serializable transaction for operations whose validation and write must share locks. */
    public <T> T executeSerializable(TransactionWork<T> work) {
        return execute(work, java.sql.Connection.TRANSACTION_SERIALIZABLE);
    }

    private <T> T execute(TransactionWork<T> work, Integer isolation) {
        Objects.requireNonNull(work, "work");
        JdbcConnectionFactory.TransactionContext context;
        try {
            context = opener == null
                    ? (isolation == null ? JdbcConnectionFactory.beginTransaction(config)
                            : JdbcConnectionFactory.beginTransaction(config,
                                    () -> java.sql.DriverManager.getConnection(config.url()), isolation))
                    : (isolation == null ? JdbcConnectionFactory.beginTransaction(config, opener)
                            : JdbcConnectionFactory.beginTransaction(config, opener, isolation));
        } catch (SQLException e) {
            throw databaseFailure("begin transaction", e);
        }

        Throwable failure = null;
        boolean committed = false;
        try {
            T result = work.run();
            context.connection().commit();
            committed = true;
            return result;
        } catch (SQLException e) {
            failure = e;
            try {
                context.connection().rollback();
            } catch (SQLException rollback) {
                e.addSuppressed(rollback);
            }
            throw databaseFailure("execute transaction", e);
        } catch (RuntimeException | Error e) {
            failure = e;
            try {
                context.connection().rollback();
            } catch (SQLException rollback) {
                e.addSuppressed(rollback);
            }
            throw e;
        } finally {
            try {
                JdbcConnectionFactory.endTransaction(context);
            } catch (SQLException close) {
                if (failure != null) failure.addSuppressed(close);
                else if (committed) throw new PostCommitCleanupException(close);
                else throw databaseFailure("close transaction before commit", close);
            }
        }
    }

    private static IllegalStateException databaseFailure(String operation, SQLException e) {
        return new IllegalStateException("Database error while attempting to " + operation + ": "
                + e.getMessage(), e);
    }

    /** Signals that commit succeeded but JDBC connection cleanup failed afterward. */
    public static final class PostCommitCleanupException extends RuntimeException {
        public PostCommitCleanupException(SQLException cause) {
            super("The transaction committed, but the database connection could not be closed cleanly", cause);
        }
    }

    @FunctionalInterface
    public interface TransactionWork<T> {
        T run() throws SQLException;
    }
}
