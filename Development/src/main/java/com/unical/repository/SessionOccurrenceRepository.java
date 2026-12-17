package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.OccurrenceStatus;
import com.unical.model.SessionOccurrence;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists dated occurrences belonging to timetable sessions. */
public final class SessionOccurrenceRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "occurrenceId,sessionId,occurrenceDate,startTime,status,createdAt";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM SessionOccurrences ";

    public SessionOccurrenceRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<SessionOccurrence> findById(int occurrenceId) {
        return find(SELECT + "WHERE occurrenceId=?", occurrenceId,
                SessionOccurrenceRepository::map);
    }

    public List<SessionOccurrence> findBySessionId(int sessionId) {
        return query("find occurrences by session",
                SELECT + "WHERE sessionId=? ORDER BY occurrenceDate,occurrenceId", sessionId);
    }

    public List<SessionOccurrence> findByTimetableId(int timetableId) {
        String sql = "SELECT so.occurrenceId,so.sessionId,so.occurrenceDate,so.startTime,"
                + "so.status,so.createdAt FROM SessionOccurrences so "
                + "INNER JOIN Sessions s ON s.sessionId=so.sessionId "
                + "WHERE s.timetableId=? ORDER BY so.occurrenceDate,so.occurrenceId";
        return query("find occurrences by timetable", sql, timetableId);
    }

    public int insert(SessionOccurrence occurrence) {
        requireNew(occurrence);
        return insert("INSERT INTO SessionOccurrences "
                        + "(sessionId,occurrenceDate,startTime,status,createdAt) VALUES (?,?,?,?,?)",
                p -> bind(p, occurrence, false));
    }

    public void update(SessionOccurrence occurrence) {
        requirePersisted(occurrence);
        String sql = "UPDATE SessionOccurrences SET sessionId=?,occurrenceDate=?,startTime=?,status=? "
                + "WHERE occurrenceId=?";
        execute("update session occurrence", sql, p -> bind(p, occurrence, true));
    }

    private List<SessionOccurrence> query(String operation, String sql, int id) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, id);
            try (ResultSet r = p.executeQuery()) {
                List<SessionOccurrence> occurrences = new ArrayList<>();
                while (r.next()) occurrences.add(map(r));
                return List.copyOf(occurrences);
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static SessionOccurrence map(ResultSet r) {
        try {
            String statusValue = r.getString("status");
            OccurrenceStatus status;
            try {
                status = OccurrenceStatus.valueOf(statusValue);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new SQLException("Unexpected SessionOccurrences.status value: " + statusValue, e);
            }
            return new SessionOccurrence(r.getInt("occurrenceId"), r.getInt("sessionId"),
                    r.getObject("occurrenceDate", LocalDate.class),
                    r.getObject("startTime", LocalTime.class), status,
                    r.getObject("createdAt", LocalDateTime.class));
        } catch (SQLException e) {
            throw failure("map session occurrence", e);
        }
    }

    private static void bind(PreparedStatement p, SessionOccurrence occurrence, boolean includeId)
            throws SQLException {
        p.setInt(1, occurrence.sessionId());
        p.setObject(2, occurrence.occurrenceDate());
        p.setObject(3, occurrence.startTime());
        p.setString(4, occurrence.status().name());
        if (includeId) {
            p.setInt(5, occurrence.occurrenceId());
        } else {
            p.setObject(5, occurrence.createdAt());
        }
    }

    private static void requireNew(SessionOccurrence occurrence) {
        Objects.requireNonNull(occurrence, "occurrence");
        if (occurrence.occurrenceId() != null) {
            throw new IllegalArgumentException("occurrenceId must be null for insert");
        }
    }

    private static void requirePersisted(SessionOccurrence occurrence) {
        Objects.requireNonNull(occurrence, "occurrence");
        if (occurrence.occurrenceId() == null) {
            throw new IllegalArgumentException("occurrenceId is required for update");
        }
    }
}
