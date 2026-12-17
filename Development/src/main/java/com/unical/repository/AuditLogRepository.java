package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AuditLog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists append-only audit log records. */
public final class AuditLogRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "auditLogId,userId,action,entityType,entityId,previousValues,newValues,performedAt";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM AuditLogs ";

    public AuditLogRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<AuditLog> findById(int auditLogId) {
        return find(SELECT + "WHERE auditLogId=?", auditLogId, AuditLogRepository::map);
    }

    public List<AuditLog> findAll() {
        return all(SELECT + "ORDER BY performedAt,auditLogId", AuditLogRepository::map);
    }

    public List<AuditLog> findByUserId(int userId) {
        String sql = SELECT + "WHERE userId=? ORDER BY performedAt,auditLogId";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, userId);
            try (ResultSet r = p.executeQuery()) {
                List<AuditLog> rows = new ArrayList<>();
                while (r.next()) rows.add(map(r));
                return List.copyOf(rows);
            }
        } catch (SQLException e) {
            throw failure("find audit logs by user", e);
        }
    }

    public int insert(AuditLog auditLog) {
        Objects.requireNonNull(auditLog, "auditLog");
        if (auditLog.auditLogId() != null) {
            throw new IllegalArgumentException("auditLogId must be null for a new audit log");
        }

        String sql = "INSERT INTO AuditLogs "
                + "(userId,action,entityType,entityId,previousValues,newValues,performedAt) "
                + "VALUES (?,?,?,?,?,?,?)";
        return insert(sql, p -> {
            p.setInt(1, auditLog.userId());
            p.setString(2, auditLog.action());
            p.setString(3, auditLog.entityType());
            nullableInt(p, 4, auditLog.entityId());
            nullableString(p, 5, AuditValueJsonSerializer.serialize(auditLog.previousValues()));
            nullableString(p, 6, AuditValueJsonSerializer.serialize(auditLog.newValues()));
            p.setObject(7, auditLog.performedAt());
        });
    }

    private static AuditLog map(ResultSet r) {
        try {
            int auditLogId = requiredInt(r, "auditLogId");
            int userId = requiredInt(r, "userId");
            int entityIdValue = r.getInt("entityId");
            Integer entityId = r.wasNull() ? null : entityIdValue;
            return new AuditLog(auditLogId, userId, r.getString("action"),
                    r.getString("entityType"), entityId, r.getString("previousValues"),
                    r.getString("newValues"), r.getObject("performedAt", java.time.LocalDateTime.class));
        } catch (SQLException e) {
            throw failure("map audit log", e);
        }
    }

    private static int requiredInt(ResultSet r, String column) throws SQLException {
        int value = r.getInt(column);
        if (r.wasNull()) throw new SQLException("AuditLogs." + column + " is NULL");
        return value;
    }
}
