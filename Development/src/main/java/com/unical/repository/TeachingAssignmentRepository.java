package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AssignmentStatus;
import com.unical.model.SessionType;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Persists an assignment and its many-to-many group links atomically. */
public final class TeachingAssignmentRepository extends JdbcRepositorySupport {
    private static final String SELECT = "SELECT assignmentId,instructorId,courseId,academicLevelId,semesterId,sessionType,status,submittedAt,reviewedByAdminId,reviewedAt,decisionNotes FROM TeachingAssignments";
    public TeachingAssignmentRepository(DatabaseConfig config) { super(config); }

    public Optional<TeachingAssignment> findById(int id) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(SELECT + " WHERE assignmentId=?")) {
            p.setInt(1, id);
            TeachingAssignment row;
            try (ResultSet r = p.executeQuery()) { row = r.next() ? mapWithoutGroups(r) : null; }
            return row == null ? Optional.empty() : Optional.of(withGroups(c, row));
        } catch (SQLException e) { throw failure("find teaching assignment", e); }
    }

    /** Locks one assignment decision row inside the caller's Admin transaction. */
    public Optional<TeachingAssignment> findByIdForUpdate(int id) {
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Assignment review requires an active transaction");
        }
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(SELECT
                     + " WITH (UPDLOCK,HOLDLOCK,ROWLOCK) WHERE assignmentId=?")) {
            p.setInt(1, id);
            TeachingAssignment row;
            try (ResultSet r = p.executeQuery()) { row = r.next() ? mapWithoutGroups(r) : null; }
            return row == null ? Optional.empty() : Optional.of(withGroups(c, row));
        } catch (SQLException e) { throw failure("lock teaching assignment for review", e); }
    }

    /** Conditional Pending decision; caller owns the transaction and accompanying audit/notification. */
    public void decidePending(int assignmentId, int adminId, AssignmentStatus status,
                              java.time.LocalDateTime reviewedAt, String decisionNotes) {
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Assignment decision requires an active transaction");
        }
        if (status != AssignmentStatus.Approved && status != AssignmentStatus.Rejected) {
            throw new IllegalArgumentException("A reviewed assignment must be Approved or Rejected");
        }
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("UPDATE TeachingAssignments "
                     + "SET status=?,reviewedByAdminId=?,reviewedAt=?,decisionNotes=? "
                     + "WHERE assignmentId=? AND status='Pending'")) {
            p.setString(1, status.name());
            p.setInt(2, adminId);
            p.setTimestamp(3, Timestamp.valueOf(reviewedAt));
            nullableString(p, 4, decisionNotes);
            p.setInt(5, assignmentId);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Pending teaching assignment was not updated exactly once");
            }
        } catch (SQLException e) { throw failure("decide teaching assignment", e); }
    }

    public List<TeachingAssignment> findAll() {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(SELECT)) {
            List<TeachingAssignment> values = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) { while (r.next()) values.add(mapWithoutGroups(r)); }
            List<TeachingAssignment> withGroups = new ArrayList<>();
            for (TeachingAssignment value : values) withGroups.add(withGroups(c, value));
            return List.copyOf(withGroups);
        } catch (SQLException e) { throw failure("read teaching assignments", e); }
    }

    private TeachingAssignment mapWithoutGroups(ResultSet r) throws SQLException {
        int id = r.getInt("assignmentId");
        Timestamp submitted = r.getTimestamp("submittedAt"), reviewed = r.getTimestamp("reviewedAt");
        int admin = r.getInt("reviewedByAdminId"); Integer adminId = r.wasNull() ? null : admin;
        return new TeachingAssignment(id,r.getInt("instructorId"),r.getInt("courseId"),r.getInt("academicLevelId"),
                r.getInt("semesterId"),sessionTypeFromDatabase(r.getString("sessionType")),
                assignmentStatusFromDatabase(r.getString("status")),
                submitted == null ? null : submitted.toLocalDateTime(),adminId,
                reviewed == null ? null : reviewed.toLocalDateTime(),r.getString("decisionNotes"),List.of());
    }

    private static SessionType sessionTypeFromDatabase(String value) throws SQLException {
        if (value == null) throw new SQLException("TeachingAssignments.sessionType is NULL");
        try {
            return SessionType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("Unexpected TeachingAssignments.sessionType value: " + value, e);
        }
    }

    private static AssignmentStatus assignmentStatusFromDatabase(String value) throws SQLException {
        if (value == null) throw new SQLException("TeachingAssignments.status is NULL");
        try {
            return AssignmentStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("Unexpected TeachingAssignments.status value: " + value, e);
        }
    }

    private TeachingAssignment withGroups(Connection c, TeachingAssignment a) throws SQLException {
        List<TeachingAssignmentGroup> groups = new ArrayList<>();
        // Query the join table; a group is not inferred from course or department ownership.
        try (PreparedStatement p = c.prepareStatement("SELECT assignmentGroupId,assignmentId,groupId,assignedAt FROM TeachingAssignmentGroups WHERE assignmentId=? ORDER BY groupId")) {
            p.setInt(1, a.assignmentId());
            try (ResultSet gr = p.executeQuery()) {
                while (gr.next()) {
                    Timestamp assignedAt = gr.getTimestamp("assignedAt");
                    groups.add(new TeachingAssignmentGroup(gr.getInt("assignmentGroupId"),
                            gr.getInt("assignmentId"), gr.getInt("groupId"),
                            assignedAt == null ? null : assignedAt.toLocalDateTime()));
                }
            }
        }
        return new TeachingAssignment(a.assignmentId(),a.instructorId(),a.courseId(),a.academicLevelId(),a.semesterId(),a.sessionType(),a.status(),a.submittedAt(),a.reviewedByAdminId(),a.reviewedAt(),a.decisionNotes(),groups);
    }

    public int insert(TeachingAssignment a) {
        String sql = a.submittedAt() == null
                ? "INSERT INTO TeachingAssignments (instructorId,courseId,academicLevelId,semesterId,sessionType,status,reviewedByAdminId,reviewedAt,decisionNotes) VALUES (?,?,?,?,?,?,?,?,?)"
                : "INSERT INTO TeachingAssignments (instructorId,courseId,academicLevelId,semesterId,sessionType,status,submittedAt,reviewedByAdminId,reviewedAt,decisionNotes) VALUES (?,?,?,?,?,?,?,?,?,?)";
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) c.setAutoCommit(false);
            try {
                int id;
                try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    bind(p,a);
                    if (a.submittedAt() == null) {
                        nullableInt(p,7,a.reviewedByAdminId());
                        p.setTimestamp(8,a.reviewedAt()==null?null:Timestamp.valueOf(a.reviewedAt()));
                        nullableString(p,9,a.decisionNotes());
                    } else {
                        p.setTimestamp(7,Timestamp.valueOf(a.submittedAt())); nullableInt(p,8,a.reviewedByAdminId());
                        p.setTimestamp(9,a.reviewedAt()==null?null:Timestamp.valueOf(a.reviewedAt())); nullableString(p,10,a.decisionNotes());
                    }
                    if (p.executeUpdate()!=1) throw new SQLException("Assignment insert did not create exactly one row");
                    try (ResultSet k=p.getGeneratedKeys()) { if(!k.next()) throw new SQLException("Database did not return assignmentId"); id=k.getInt(1); }
                }
                replaceGroups(c,id,a.groups());
                if (ownsTransaction) c.commit();
                return id;
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c,e);
                throw e;
            }
        } catch (SQLException e) { throw failure("insert teaching assignment and groups",e); }
    }

    public void update(TeachingAssignment a) {
        if(a.assignmentId()==null) throw new IllegalArgumentException("assignmentId is required for update");
        // submittedAt is NOT NULL: if omitted from the model during an update, preserve its existing value.
        String sql = a.submittedAt() == null
                ? "UPDATE TeachingAssignments SET instructorId=?,courseId=?,academicLevelId=?,semesterId=?,sessionType=?,status=?,reviewedByAdminId=?,reviewedAt=?,decisionNotes=? WHERE assignmentId=?"
                : "UPDATE TeachingAssignments SET instructorId=?,courseId=?,academicLevelId=?,semesterId=?,sessionType=?,status=?,submittedAt=?,reviewedByAdminId=?,reviewedAt=?,decisionNotes=? WHERE assignmentId=?";
        try(Connection c=JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) c.setAutoCommit(false);
            try(PreparedStatement p=c.prepareStatement(sql)) {
                bind(p,a);
                int next = 7;
                if (a.submittedAt() != null) p.setTimestamp(next++,Timestamp.valueOf(a.submittedAt()));
                nullableInt(p,next++,a.reviewedByAdminId());
                p.setTimestamp(next++,a.reviewedAt()==null?null:Timestamp.valueOf(a.reviewedAt()));
                nullableString(p,next++,a.decisionNotes()); p.setInt(next,a.assignmentId());
                if(p.executeUpdate()!=1) throw new SQLException("Teaching assignment was not found");
                replaceGroups(c,a.assignmentId(),a.groups());
                if (ownsTransaction) c.commit();
            } catch(SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c,e);
                throw e;
            }
        } catch(SQLException e) { throw failure("update teaching assignment and groups",e); }
    }

    private static void bind(PreparedStatement p, TeachingAssignment a) throws SQLException {
        p.setInt(1,a.instructorId()); p.setInt(2,a.courseId()); p.setInt(3,a.academicLevelId()); p.setInt(4,a.semesterId());
        p.setString(5,a.sessionType() == null ? null : a.sessionType().name());
        p.setString(6,a.status() == null ? null : a.status().name());
        // Slots 7-10 are set by the caller so null database values remain SQL NULL.
    }
    private static void replaceGroups(Connection c,int assignmentId,List<TeachingAssignmentGroup> groups) throws SQLException {
        Map<Integer, Integer> existingAssignmentGroupIds = new HashMap<>();
        try (PreparedStatement select = c.prepareStatement(
                "SELECT assignmentGroupId,groupId FROM TeachingAssignmentGroups WHERE assignmentId=?")) {
            select.setInt(1, assignmentId);
            try (ResultSet r = select.executeQuery()) {
                while (r.next()) {
                    existingAssignmentGroupIds.put(r.getInt("groupId"), r.getInt("assignmentGroupId"));
                }
            }
        }

        Set<Integer> requestedGroupIds = new HashSet<>();
        for (TeachingAssignmentGroup group : groups) requestedGroupIds.add(group.groupId());

        // Check all removals before changing any group links. The Sessions foreign key remains
        // the final guard if a concurrent session references a link after this check.
        try (PreparedStatement referencesSession = c.prepareStatement(
                    "SELECT TOP 1 1 FROM Sessions WHERE assignmentGroupId=?")) {
            for (Map.Entry<Integer, Integer> existing : existingAssignmentGroupIds.entrySet()) {
                if (requestedGroupIds.contains(existing.getKey())) continue;
                referencesSession.setInt(1, existing.getValue());
                try (ResultSet r = referencesSession.executeQuery()) {
                    if (r.next()) {
                        throw new SQLException("Cannot remove assignment group " + existing.getKey()
                                + " because it is referenced by a Session");
                    }
                }
            }
        }

        try (PreparedStatement delete = c.prepareStatement(
                    "DELETE FROM TeachingAssignmentGroups WHERE assignmentGroupId=? AND assignmentId=?")) {
            for (Map.Entry<Integer, Integer> existing : existingAssignmentGroupIds.entrySet()) {
                if (requestedGroupIds.contains(existing.getKey())) continue;
                delete.setInt(1, existing.getValue());
                delete.setInt(2, assignmentId);
                if (delete.executeUpdate() != 1) {
                    throw new SQLException("Assignment group link was not found during removal");
                }
            }
        }

        Set<Integer> insertedGroupIds = new HashSet<>();
        try (PreparedStatement insertDefault = c.prepareStatement(
                    "INSERT INTO TeachingAssignmentGroups (assignmentId,groupId) VALUES (?,?)");
             PreparedStatement insertAssignedAt = c.prepareStatement(
                    "INSERT INTO TeachingAssignmentGroups (assignmentId,groupId,assignedAt) VALUES (?,?,?)")) {
            for (TeachingAssignmentGroup group : groups) {
                if (existingAssignmentGroupIds.containsKey(group.groupId())
                        || !insertedGroupIds.add(group.groupId())) continue;
                if (group.assignedAt() == null) {
                    insertDefault.setInt(1, assignmentId);
                    insertDefault.setInt(2, group.groupId());
                    insertDefault.executeUpdate();
                } else {
                    insertAssignedAt.setInt(1, assignmentId);
                    insertAssignedAt.setInt(2, group.groupId());
                    insertAssignedAt.setTimestamp(3, Timestamp.valueOf(group.assignedAt()));
                    insertAssignedAt.executeUpdate();
                }
            }
        }
    }
    private static void rollback(Connection c,Throwable e) { try { c.rollback(); } catch(SQLException rollback) { e.addSuppressed(rollback); } }
}
