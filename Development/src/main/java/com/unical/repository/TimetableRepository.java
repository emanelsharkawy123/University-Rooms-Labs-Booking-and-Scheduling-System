package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AccountStatus;
import com.unical.model.Admin;
import com.unical.model.Semester;
import com.unical.model.Timetable;
import com.unical.model.TimetableStatus;
import com.unical.model.UserRole;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists timetable versions and their publication lifecycle. */
public final class TimetableRepository extends JdbcRepositorySupport {
    private static final String SELECT_COLUMNS = "SELECT t.timetableId,t.semesterId,"
            + "t.createdByAdminId,t.versionNumber,t.status,t.createdAt,t.publishedAt,"
            + "s.semesterId AS relatedSemesterId,s.semesterName,s.startDate,s.endDate,"
            + "s.isActive AS semesterIsActive,"
            + "u.userId AS adminUserId,u.username,u.fullName,u.email,u.phone,u.userType,"
            + "u.accountStatus,u.createdAt AS adminCreatedAt,u.lastLoginAt "
            + "FROM Timetables t LEFT JOIN Semesters s ON s.semesterId=t.semesterId "
            + "LEFT JOIN Users u ON u.userId=t.createdByAdminId ";
    private static final String SELECT_COLUMNS_LOCKED = "SELECT t.timetableId,t.semesterId,"
            + "t.createdByAdminId,t.versionNumber,t.status,t.createdAt,t.publishedAt,"
            + "s.semesterId AS relatedSemesterId,s.semesterName,s.startDate,s.endDate,"
            + "s.isActive AS semesterIsActive,"
            + "u.userId AS adminUserId,u.username,u.fullName,u.email,u.phone,u.userType,"
            + "u.accountStatus,u.createdAt AS adminCreatedAt,u.lastLoginAt "
            + "FROM Timetables t WITH (UPDLOCK,HOLDLOCK) "
            + "LEFT JOIN Semesters s ON s.semesterId=t.semesterId "
            + "LEFT JOIN Users u ON u.userId=t.createdByAdminId ";

    public TimetableRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<Timetable> findById(int timetableId) {
        List<Timetable> rows = query(SELECT_COLUMNS + "WHERE t.timetableId=?", timetableId);
        return rows.stream().findFirst();
    }

    public List<Timetable> findBySemesterId(int semesterId) {
        return query(SELECT_COLUMNS + "WHERE t.semesterId=? ORDER BY t.versionNumber", semesterId);
    }

    public Optional<Timetable> findPublishedBySemesterId(int semesterId) {
        List<Timetable> rows = query(SELECT_COLUMNS
                + "WHERE t.semesterId=? AND t.status='Published'", semesterId);
        if (rows.size() > 1) {
            throw new IllegalStateException("More than one Published timetable exists for semester "
                    + semesterId);
        }
        return rows.stream().findFirst();
    }

    public List<Timetable> findAll() {
        return query(SELECT_COLUMNS + "ORDER BY t.semesterId,t.versionNumber");
    }

    /**
     * Allocates the next version while holding the parent Semester row lock. Draft creation
     * calls this inside a SERIALIZABLE transaction so same-Semester creators serialize before
     * reading the existing versions.
     */
    public int nextVersionNumberForSemesterInTransaction(int semesterId) {
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Timetable version allocation requires an active transaction");
        }
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            if (c.getTransactionIsolation() != Connection.TRANSACTION_SERIALIZABLE) {
                throw new IllegalStateException("Timetable version allocation requires SERIALIZABLE isolation");
            }
            lockSemester(c, semesterId);
            try (PreparedStatement p = c.prepareStatement(
                    "SELECT COALESCE(MAX(versionNumber),0) AS maxVersion FROM Timetables WHERE semesterId=?")) {
                p.setInt(1, semesterId);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) throw new SQLException("Could not determine the next timetable version");
                    int currentVersion = r.getInt("maxVersion");
                    if (r.wasNull()) throw new SQLException("The current timetable version is NULL");
                    if (currentVersion == Integer.MAX_VALUE) {
                        throw new IllegalStateException("No further timetable version numbers are available for Semester "
                                + semesterId);
                    }
                    return currentVersion + 1;
                }
            }
        } catch (SQLException e) {
            throw failure("allocate timetable version", e);
        }
    }

    public int insert(Timetable timetable) {
        Objects.requireNonNull(timetable, "timetable");
        if (timetable.timetableId() != null) {
            throw new IllegalArgumentException("timetableId must be null for insert");
        }
        if (timetable.status() != TimetableStatus.Draft || timetable.publishedAt() != null) {
            throw new IllegalArgumentException("Only a new Draft timetable with null publishedAt may be inserted");
        }
        Integer semesterId = timetable.semester().semesterId();
        Integer adminId = timetable.createdBy().userId();
        if (semesterId == null) throw new IllegalArgumentException("semesterId is required for insert");
        if (adminId == null) throw new IllegalArgumentException("createdByAdminId is required for insert");

        String sql = "INSERT INTO Timetables (semesterId,createdByAdminId,versionNumber,status,createdAt,publishedAt) "
                + "VALUES (?,?,?,'Draft',?,?)";
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            requireAdmin(c, adminId);
            try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                p.setInt(1, semesterId);
                p.setInt(2, adminId);
                p.setInt(3, timetable.versionNumber());
                p.setObject(4, timetable.createdAt());
                p.setNull(5, Types.TIMESTAMP);
                if (p.executeUpdate() != 1) {
                    throw new SQLException("Timetable insert did not create exactly one row");
                }
                try (ResultSet keys = p.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Database did not return timetableId");
                    int id = keys.getInt(1);
                    if (keys.wasNull()) throw new SQLException("Database returned a null timetableId");
                    return id;
                }
            }
        } catch (SQLException e) {
            throw failure("insert timetable", e);
        }
    }

    public void publish(int timetableId, LocalDateTime publishedAt) {
        throw new IllegalStateException("Timetables must be published through the validated TimetableService workflow");
    }

    /** Shared semester lock used by validated schedule edits and publication. */
    public void lockSemesterForScheduleChange(int semesterId) {
        if (!JdbcConnectionFactory.hasActiveTransaction())
            throw new IllegalStateException("Schedule changes require an active transaction");
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            if (c.getTransactionIsolation() != Connection.TRANSACTION_SERIALIZABLE)
                throw new IllegalStateException("Schedule changes require SERIALIZABLE isolation");
            lockSemester(c, semesterId);
        } catch (SQLException e) {
            throw failure("lock semester for schedule change", e);
        }
    }

    /** Locks the semester and Draft, validates current state, then publishes in the caller's transaction. */
    public void publishValidatedInTransaction(int timetableId, LocalDateTime publishedAt, Runnable validation) {
        Objects.requireNonNull(publishedAt, "publishedAt");
        Objects.requireNonNull(validation, "validation");
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Validated publication requires an outer serializable transaction");
        }
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            if (c.getTransactionIsolation() != Connection.TRANSACTION_SERIALIZABLE) {
                throw new IllegalStateException("Validated publication requires SERIALIZABLE isolation");
            }
            int semesterId = findSemesterId(c, timetableId);
            lockSemester(c, semesterId);
            Timetable target = findForLifecycleUpdate(c, timetableId);
            if (!Objects.equals(target.semester().semesterId(), semesterId)) {
                throw new SQLException("Timetable semester changed during publication");
            }
            if (target.status() != TimetableStatus.Draft) {
                throw new IllegalStateException("Only a Draft timetable may be published; current status is "
                        + target.status());
            }
            validation.run();
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE Timetables SET status='Archived' "
                            + "WHERE semesterId=? AND status='Published' AND timetableId<>?")) {
                p.setInt(1, semesterId);
                p.setInt(2, timetableId);
                p.executeUpdate();
            }
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE Timetables SET status='Published',publishedAt=? "
                            + "WHERE timetableId=? AND semesterId=? AND status='Draft'")) {
                p.setObject(1, publishedAt);
                p.setInt(2, timetableId);
                p.setInt(3, semesterId);
                if (p.executeUpdate() != 1) throw new SQLException("Draft timetable was not found for publication");
            }
        } catch (SQLException e) {
            throw failure("validate and publish timetable", e);
        }
    }

    public void archive(int timetableId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            int semesterId = findSemesterId(c, timetableId);
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                lockSemester(c, semesterId);
                Timetable target = findForLifecycleUpdate(c, timetableId);
                if (!Objects.equals(target.semester().semesterId(), semesterId)) {
                    throw new SQLException("Timetable semester changed during archival");
                }
                if (target.status() != TimetableStatus.Published) {
                    throw new IllegalStateException("Only a Published timetable may be archived; current status is "
                            + target.status());
                }
                try (PreparedStatement p = c.prepareStatement(
                        "UPDATE Timetables SET status='Archived' WHERE timetableId=? AND status='Published'")) {
                    p.setInt(1, timetableId);
                    if (p.executeUpdate() != 1) {
                        throw new SQLException("Published timetable was not found for archival");
                    }
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("archive timetable", e);
        }
    }

    private List<Timetable> query(String sql, Integer parameter) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, parameter);
            try (ResultSet r = p.executeQuery()) {
                List<Timetable> rows = new ArrayList<>();
                while (r.next()) rows.add(mapTimetable(r));
                return List.copyOf(rows);
            }
        } catch (SQLException e) {
            throw failure("read timetables", e);
        }
    }

    private List<Timetable> query(String sql) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql);
             ResultSet r = p.executeQuery()) {
            List<Timetable> rows = new ArrayList<>();
            while (r.next()) rows.add(mapTimetable(r));
            return List.copyOf(rows);
        } catch (SQLException e) {
            throw failure("read timetables", e);
        }
    }

    private Timetable findForLifecycleUpdate(Connection c, int timetableId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                SELECT_COLUMNS_LOCKED + "WHERE t.timetableId=?")) {
            p.setInt(1, timetableId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Timetable " + timetableId + " does not exist");
                Timetable timetable = mapTimetable(r);
                if (r.next()) throw new SQLException("Timetable ID returned more than one row");
                return timetable;
            }
        }
    }

    private static Timetable mapTimetable(ResultSet r) throws SQLException {
        int timetableId = r.getInt("timetableId");
        int semesterId = r.getInt("semesterId");
        int adminId = r.getInt("createdByAdminId");
        int relatedSemesterId = r.getInt("relatedSemesterId");
        if (r.wasNull()) {
            throw new SQLException("Timetable " + timetableId + " references missing Semester "
                    + semesterId);
        }
        int relatedAdminId = r.getInt("adminUserId");
        if (r.wasNull()) {
            throw new SQLException("Timetable " + timetableId + " references missing creator User "
                    + adminId);
        }
        java.sql.Date startDate = r.getDate("startDate");
        java.sql.Date endDate = r.getDate("endDate");
        if (startDate == null || endDate == null) {
            throw new SQLException("Timetable semester dates must not be NULL");
        }

        LocalDateTime createdAt = r.getObject("createdAt", LocalDateTime.class);
        LocalDateTime publishedAt = r.getObject("publishedAt", LocalDateTime.class);
        Timestamp adminCreated = r.getTimestamp("adminCreatedAt");
        Timestamp lastLogin = r.getTimestamp("lastLoginAt");
        if (createdAt == null || adminCreated == null) {
            throw new SQLException("Timetable and Admin creation timestamps must not be NULL");
        }

        TimetableStatus status;
        try {
            status = TimetableStatus.valueOf(r.getString("status"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Unexpected Timetables.status value", e);
        }

        UserRole role;
        AccountStatus accountStatus;
        try {
            role = UserRole.fromDatabase(r.getString("userType"));
            accountStatus = AccountStatus.fromDatabase(r.getString("accountStatus"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Unexpected Users role or accountStatus for timetable creator", e);
        }
        if (role != UserRole.ADMIN) {
            throw new SQLException("Timetables.createdByAdminId " + adminId
                    + " refers to a user whose role is not Admin");
        }

        Semester semester = new Semester(semesterId, r.getString("semesterName"),
                startDate.toLocalDate(), endDate.toLocalDate(), r.getBoolean("semesterIsActive"));
        Admin admin = new Admin(r.getInt("adminUserId"), r.getString("username"),
                r.getString("fullName"), r.getString("email"), r.getString("phone"),
                accountStatus, adminCreated.toLocalDateTime(),
                lastLogin == null ? null : lastLogin.toLocalDateTime());
        return Timetable.restore(timetableId, semester, admin, r.getInt("versionNumber"),
                createdAt, status, publishedAt);
    }

    private static int findSemesterId(Connection c, int timetableId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT semesterId FROM Timetables WHERE timetableId=?")) {
            p.setInt(1, timetableId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Timetable " + timetableId + " does not exist");
                int semesterId = r.getInt("semesterId");
                if (r.wasNull()) throw new SQLException("Timetable semesterId is NULL");
                return semesterId;
            }
        }
    }

    private static void lockSemester(Connection c, int semesterId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT semesterId FROM Semesters WITH (UPDLOCK,HOLDLOCK) WHERE semesterId=?")) {
            p.setInt(1, semesterId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Semester " + semesterId + " does not exist");
            }
        }
    }

    private static void requireAdmin(Connection c, int adminId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT userType FROM Users WHERE userId=?")) {
            p.setInt(1, adminId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Admin user " + adminId + " does not exist");
                if (!"Admin".equals(r.getString("userType"))) {
                    throw new SQLException("User " + adminId + " is not an Admin");
                }
            }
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
