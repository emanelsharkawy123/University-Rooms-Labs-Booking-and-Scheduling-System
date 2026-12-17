package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.OccurrenceInstructorAssignment;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists current and historical instructor assignments for occurrences. */
public final class OccurrenceInstructorAssignmentRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "occurrenceInstructorId,occurrenceId,instructorId,isCurrent,assignedAt";
    private static final String SELECT =
            "SELECT " + COLUMNS + " FROM OccurrenceInstructorAssignments ";

    public OccurrenceInstructorAssignmentRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<OccurrenceInstructorAssignment> findById(int assignmentId) {
        return find(SELECT + "WHERE occurrenceInstructorId=?", assignmentId,
                OccurrenceInstructorAssignmentRepository::map);
    }

    public List<OccurrenceInstructorAssignment> findByOccurrenceId(int occurrenceId) {
        return query("find instructor assignments by occurrence",
                SELECT + "WHERE occurrenceId=? ORDER BY assignedAt,occurrenceInstructorId", occurrenceId);
    }

    public Optional<OccurrenceInstructorAssignment> findCurrentByOccurrenceId(int occurrenceId) {
        List<OccurrenceInstructorAssignment> current = query(
                "find current instructor assignment by occurrence",
                SELECT + "WHERE occurrenceId=? AND isCurrent=1 ORDER BY assignedAt,occurrenceInstructorId",
                occurrenceId);
        if (current.size() > 1) {
            throw new IllegalStateException("Multiple current instructor assignments exist for occurrence "
                    + occurrenceId);
        }
        return current.stream().findFirst();
    }

    public List<OccurrenceInstructorAssignment> findByInstructorId(int instructorId) {
        return query("find instructor assignments by instructor",
                SELECT + "WHERE instructorId=? ORDER BY assignedAt,occurrenceInstructorId", instructorId);
    }

    /** Reads all current occurrence-specific instructor overrides for one timetable. */
    public List<OccurrenceInstructorAssignment> findCurrentByTimetableId(int timetableId) {
        String sql = "SELECT oia.occurrenceInstructorId,oia.occurrenceId,oia.instructorId,"
                + "oia.isCurrent,oia.assignedAt FROM OccurrenceInstructorAssignments oia "
                + "JOIN SessionOccurrences so ON so.occurrenceId=oia.occurrenceId "
                + "JOIN Sessions s ON s.sessionId=so.sessionId "
                + "WHERE s.timetableId=? AND oia.isCurrent=1 "
                + "ORDER BY oia.occurrenceId,oia.occurrenceInstructorId";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, timetableId);
            try (ResultSet r = p.executeQuery()) {
                List<OccurrenceInstructorAssignment> result = new ArrayList<>();
                while (r.next()) result.add(map(r));
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw failure("find current occurrence instructor assignments by timetable", e);
        }
    }

    public int insert(OccurrenceInstructorAssignment assignment) {
        requireNew(assignment);
        return insert("INSERT INTO OccurrenceInstructorAssignments "
                        + "(occurrenceId,instructorId,isCurrent,assignedAt) VALUES (?,?,?,?)",
                p -> {
                    p.setInt(1, assignment.occurrenceId());
                    p.setInt(2, assignment.instructorId());
                    p.setBoolean(3, assignment.isCurrent());
                    p.setObject(4, assignment.assignedAt());
                });
    }

    public void endCurrentAssignment(int assignmentId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(
                     "UPDATE OccurrenceInstructorAssignments SET isCurrent=0 "
                             + "WHERE occurrenceInstructorId=? AND isCurrent=1")) {
            p.setInt(1, assignmentId);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Current instructor assignment " + assignmentId
                        + " does not exist or is already historical");
            }
        } catch (SQLException e) {
            throw failure("end current instructor assignment", e);
        }
    }

    public void replaceCurrentAssignment(int occurrenceId, int newInstructorId,
                                         LocalDateTime assignedAt) {
        Objects.requireNonNull(assignedAt, "assignedAt");
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                lockOccurrence(c, occurrenceId);
                Integer existingId = findCurrentId(c, occurrenceId);
                if (existingId != null) {
                    endCurrentAssignment(c, existingId);
                }
                insertCurrentAssignment(c, occurrenceId, newInstructorId, assignedAt);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("replace current instructor assignment", e);
        }
    }

    private List<OccurrenceInstructorAssignment> query(String operation, String sql, int id) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, id);
            try (ResultSet r = p.executeQuery()) {
                List<OccurrenceInstructorAssignment> assignments = new ArrayList<>();
                while (r.next()) assignments.add(map(r));
                return List.copyOf(assignments);
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static OccurrenceInstructorAssignment map(ResultSet r) {
        try {
            return new OccurrenceInstructorAssignment(r.getInt("occurrenceInstructorId"),
                    r.getInt("occurrenceId"), r.getInt("instructorId"),
                    r.getBoolean("isCurrent"), r.getObject("assignedAt", LocalDateTime.class));
        } catch (SQLException e) {
            throw failure("map occurrence instructor assignment", e);
        }
    }

    private static void lockOccurrence(Connection c, int occurrenceId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT occurrenceId FROM SessionOccurrences WITH (UPDLOCK,HOLDLOCK) "
                        + "WHERE occurrenceId=?")) {
            p.setInt(1, occurrenceId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) {
                    throw new SQLException("Session occurrence " + occurrenceId + " does not exist");
                }
            }
        }
    }

    private static Integer findCurrentId(Connection c, int occurrenceId) throws SQLException {
        String sql = "SELECT occurrenceInstructorId FROM OccurrenceInstructorAssignments "
                + "WITH (UPDLOCK,HOLDLOCK) WHERE occurrenceId=? AND isCurrent=1";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, occurrenceId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return null;
                int assignmentId = r.getInt("occurrenceInstructorId");
                if (r.next()) {
                    throw new SQLException("Multiple current instructor assignments exist for occurrence "
                            + occurrenceId);
                }
                return assignmentId;
            }
        }
    }

    private static void endCurrentAssignment(Connection c, int assignmentId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE OccurrenceInstructorAssignments SET isCurrent=0 "
                        + "WHERE occurrenceInstructorId=? AND isCurrent=1")) {
            p.setInt(1, assignmentId);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Current instructor assignment " + assignmentId
                        + " does not exist or is already historical");
            }
        }
    }

    private static void insertCurrentAssignment(Connection c, int occurrenceId, int instructorId,
                                                LocalDateTime assignedAt) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO OccurrenceInstructorAssignments "
                        + "(occurrenceId,instructorId,isCurrent,assignedAt) VALUES (?,?,1,?)")) {
            p.setInt(1, occurrenceId);
            p.setInt(2, instructorId);
            p.setObject(3, assignedAt);
            if (p.executeUpdate() != 1) {
                throw new SQLException("New instructor assignment was not inserted");
            }
        }
    }

    private static void requireNew(OccurrenceInstructorAssignment assignment) {
        Objects.requireNonNull(assignment, "assignment");
        if (assignment.occurrenceInstructorId() != null) {
            throw new IllegalArgumentException("occurrenceInstructorId must be null for insert");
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
