package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.DayOfWeek;
import com.unical.model.RecurrenceType;
import com.unical.model.Session;
import com.unical.model.SessionChangeHistory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists timetable sessions and explicitly requested session change history. */
public final class SessionRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "sessionId,timetableId,assignmentGroupId,recurrenceType,dayOfWeek,weeklyStartTime";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM Sessions ";
    private static final String UPDATE = "UPDATE Sessions SET timetableId=?,assignmentGroupId=?,"
            + "recurrenceType=?,dayOfWeek=?,weeklyStartTime=? WHERE sessionId=?";

    public SessionRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<Session> findById(int sessionId) {
        return find(SELECT + "WHERE sessionId=?", sessionId, SessionRepository::map);
    }

    public List<Session> findByTimetableId(int timetableId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(
                     SELECT + "WHERE timetableId=? ORDER BY sessionId")) {
            p.setInt(1, timetableId);
            try (ResultSet r = p.executeQuery()) {
                List<Session> sessions = new ArrayList<>();
                while (r.next()) sessions.add(map(r));
                return List.copyOf(sessions);
            }
        } catch (SQLException e) {
            throw failure("find sessions by timetable", e);
        }
    }

    public int insert(Session session) {
        requireNew(session);
        return insert("INSERT INTO Sessions "
                        + "(timetableId,assignmentGroupId,recurrenceType,dayOfWeek,weeklyStartTime) "
                        + "VALUES (?,?,?,?,?)",
                p -> bindSession(p, session, false));
    }

    public void update(Session session) {
        requirePersisted(session);
        execute("update session", UPDATE, p -> bindSession(p, session, true));
    }

    public void updateWithHistory(Session session, SessionChangeHistory changeHistory) {
        requirePersisted(session);
        Objects.requireNonNull(changeHistory, "changeHistory");

        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) c.setAutoCommit(false);
            try {
                try (PreparedStatement update = c.prepareStatement(UPDATE)) {
                    bindSession(update, session, true);
                    if (update.executeUpdate() != 1) {
                        throw new SQLException("Session " + session.sessionId() + " does not exist");
                    }
                }

                insertHistory(c, changeHistory);
                if (ownsTransaction) c.commit();
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("update session with history", e);
        }
    }

    /** Persists occurrence history using the caller's active approval transaction. */
    public void insertOccurrenceHistory(SessionChangeHistory history) {
        Objects.requireNonNull(history, "history");
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Occurrence history requires an active outer transaction");
        }
        if (history.occurrenceId() == null || history.changeHistoryId() != null) {
            throw new IllegalArgumentException("New occurrence history requires an occurrenceId and no history ID");
        }
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            insertHistory(c, history);
        } catch (SQLException e) {
            throw failure("insert occurrence change history", e);
        }
    }

    private static Session map(ResultSet r) {
        try {
            String recurrenceValue = r.getString("recurrenceType");
            RecurrenceType recurrenceType;
            try {
                recurrenceType = RecurrenceType.valueOf(recurrenceValue);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new SQLException("Unexpected Sessions.recurrenceType value: " + recurrenceValue, e);
            }

            String dayValue = r.getString("dayOfWeek");
            DayOfWeek dayOfWeek = null;
            if (dayValue != null) {
                try {
                    dayOfWeek = DayOfWeek.fromDatabase(dayValue);
                } catch (IllegalArgumentException e) {
                    throw new SQLException("Unexpected Sessions.dayOfWeek value: " + dayValue, e);
                }
            }

            return new Session(r.getInt("sessionId"), r.getInt("timetableId"),
                    r.getInt("assignmentGroupId"), recurrenceType, dayOfWeek,
                    r.getObject("weeklyStartTime", LocalTime.class));
        } catch (SQLException e) {
            throw failure("map session", e);
        }
    }

    private static void bindSession(PreparedStatement p, Session session, boolean includeId)
            throws SQLException {
        p.setInt(1, session.timetableId());
        p.setInt(2, session.assignmentGroupId());
        p.setString(3, session.recurrenceType().name());
        if (session.dayOfWeek() == null) {
            p.setNull(4, Types.VARCHAR);
        } else {
            p.setString(4, session.dayOfWeek().databaseValue());
        }
        if (session.weeklyStartTime() == null) {
            p.setNull(5, Types.TIME);
        } else {
            p.setObject(5, session.weeklyStartTime());
        }
        if (includeId) p.setInt(6, session.sessionId());
    }

    private static void insertHistory(Connection c, SessionChangeHistory history) throws SQLException {
        String sql = "INSERT INTO SessionChangeHistory "
                + "(sessionId,occurrenceId,requestId,changedByAdminId,changeType,changeScope,"
                + "previousValues,newValues,changedAt) VALUES (?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            nullableInt(p, 1, history.sessionId());
            nullableInt(p, 2, history.occurrenceId());
            nullableInt(p, 3, history.requestId());
            p.setInt(4, history.changedByAdminId());
            p.setString(5, history.changeType());
            p.setString(6, history.changeScope().name());
            nullableString(p, 7, history.previousValues());
            nullableString(p, 8, history.newValues());
            p.setObject(9, history.changedAt());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Session change history insert did not create exactly one row");
            }
        }
    }

    private static void requireNew(Session session) {
        Objects.requireNonNull(session, "session");
        if (session.sessionId() != null) {
            throw new IllegalArgumentException("sessionId must be null for insert");
        }
    }

    private static void requirePersisted(Session session) {
        Objects.requireNonNull(session, "session");
        if (session.sessionId() == null) {
            throw new IllegalArgumentException("sessionId is required for update");
        }
    }

    private static void rollback(Connection c, Throwable failure) {
        try {
            c.rollback();
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }
}
