package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.ReplacementLink;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists links between original and replacement session occurrences. */
public final class ReplacementLinkRepository extends JdbcRepositorySupport {
    private static final String ACQUIRE_OCCURRENCE_LOCK = "DECLARE @lockResult int; "
            + "EXEC @lockResult = sys.sp_getapplock @Resource=?, @LockMode=?, @LockOwner=?, "
            + "@LockTimeout=?, @DbPrincipal=?; SELECT @lockResult AS lockResult";
    private static final String COLUMNS =
            "replacementLinkId,originalOccurrenceId,replacementOccurrenceId,createdAt";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM ReplacementLinks ";

    public ReplacementLinkRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<ReplacementLink> findById(int replacementLinkId) {
        return find(SELECT + "WHERE replacementLinkId=?", replacementLinkId,
                ReplacementLinkRepository::map);
    }

    public Optional<ReplacementLink> findByOriginalOccurrenceId(int originalOccurrenceId) {
        return find(SELECT + "WHERE originalOccurrenceId=?", originalOccurrenceId,
                ReplacementLinkRepository::map);
    }

    public Optional<ReplacementLink> findByReplacementOccurrenceId(int replacementOccurrenceId) {
        return find(SELECT + "WHERE replacementOccurrenceId=?", replacementOccurrenceId,
                ReplacementLinkRepository::map);
    }

    public List<ReplacementLink> findAll() {
        return all(SELECT + "ORDER BY replacementLinkId", ReplacementLinkRepository::map);
    }

    /** Acquires the migration-002 occurrence locks in the trigger's global ascending-ID order. */
    public void acquireOccurrenceLocks(int... occurrenceIds) {
        Objects.requireNonNull(occurrenceIds, "occurrenceIds");
        int[] ordered = java.util.Arrays.stream(occurrenceIds).distinct().sorted().toArray();
        try (Connection connection = JdbcConnectionFactory.openConnection(databaseConfig())) {
            for (int occurrenceId : ordered) {
                if (occurrenceId <= 0) throw new IllegalArgumentException("occurrenceId must be positive");
                try (PreparedStatement statement = connection.prepareStatement(ACQUIRE_OCCURRENCE_LOCK)) {
                    statement.setString(1, "UniCal.ReplacementOccurrence." + occurrenceId);
                    statement.setString(2, "Exclusive");
                    statement.setString(3, "Transaction");
                    statement.setInt(4, 15000);
                    statement.setString(5, "public");
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next() || result.getInt("lockResult") < 0) {
                            throw new SQLException("Could not acquire replacement occurrence lock; retry the transaction");
                        }
                    }
                }
            }
        } catch (SQLException e) {
            throw failure("acquire replacement occurrence application lock", e);
        }
    }

    public int insert(ReplacementLink replacementLink) {
        Objects.requireNonNull(replacementLink, "replacementLink");
        if (replacementLink.replacementLinkId() != null) {
            throw new IllegalArgumentException(
                    "replacementLinkId must be null for a new replacement link");
        }
        return insert("INSERT INTO ReplacementLinks "
                        + "(originalOccurrenceId,replacementOccurrenceId,createdAt) VALUES (?,?,?)",
                p -> {
                    p.setInt(1, replacementLink.originalOccurrenceId());
                    p.setInt(2, replacementLink.replacementOccurrenceId());
                    p.setObject(3, replacementLink.createdAt());
                });
    }

    private static ReplacementLink map(ResultSet r) {
        try {
            int replacementLinkId = requiredInt(r, "replacementLinkId");
            int originalOccurrenceId = requiredInt(r, "originalOccurrenceId");
            int replacementOccurrenceId = requiredInt(r, "replacementOccurrenceId");
            LocalDateTime createdAt = r.getObject("createdAt", LocalDateTime.class);
            if (createdAt == null) throw new SQLException("ReplacementLinks.createdAt is NULL");
            return new ReplacementLink(replacementLinkId, originalOccurrenceId,
                    replacementOccurrenceId, createdAt);
        } catch (SQLException e) {
            throw failure("map replacement link", e);
        }
    }

    private static int requiredInt(ResultSet r, String column) throws SQLException {
        int value = r.getInt(column);
        if (r.wasNull()) throw new SQLException("ReplacementLinks." + column + " is NULL");
        return value;
    }
}
