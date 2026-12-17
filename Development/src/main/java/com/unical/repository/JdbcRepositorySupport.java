package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Shared JDBC mechanics. Repositories own their SQL and row mapping. */
abstract class JdbcRepositorySupport {
    final DatabaseConfig config;
    JdbcRepositorySupport(DatabaseConfig config) { this.config = config; }

    public final DatabaseConfig databaseConfig() { return config; }

    final <T> Optional<T> find(String sql, int id, Function<ResultSet, T> mapper) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, id);
            try (ResultSet r = p.executeQuery()) { return r.next() ? Optional.of(mapper.apply(r)) : Optional.empty(); }
        } catch (SQLException e) { throw failure("find row", e); }
    }
    final <T> List<T> all(String sql, Function<ResultSet, T> mapper) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql); ResultSet r = p.executeQuery()) {
            List<T> rows = new ArrayList<>();
            while (r.next()) rows.add(mapper.apply(r));
            return List.copyOf(rows);
        } catch (SQLException e) { throw failure("read rows", e); }
    }
    final int insert(String sql, Binder binder) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            binder.bind(p);
            if (p.executeUpdate() != 1) throw new SQLException("Insert did not create exactly one row");
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Database did not return a generated id");
                return keys.getInt(1);
            }
        } catch (SQLException e) { throw failure("insert row", e); }
    }
    final void execute(String operation, String sql, Binder binder) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            if (p.executeUpdate() != 1) throw new SQLException("Expected exactly one affected row");
        } catch (SQLException e) { throw failure(operation, e); }
    }
    static void nullableInt(PreparedStatement p, int index, Integer value) throws SQLException {
        if (value == null) p.setNull(index, java.sql.Types.INTEGER); else p.setInt(index, value);
    }
    static void nullableString(PreparedStatement p, int index, String value) throws SQLException {
        if (value == null) p.setNull(index, java.sql.Types.NVARCHAR); else p.setString(index, value);
    }
    static RuntimeException failure(String operation, SQLException e) {
        return new IllegalStateException("Database error while attempting to " + operation + ": " + e.getMessage(), e);
    }
    @FunctionalInterface interface Binder { void bind(PreparedStatement p) throws SQLException; }
}
