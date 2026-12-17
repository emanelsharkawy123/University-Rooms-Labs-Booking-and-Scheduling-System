package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AccountStatus;
import com.unical.model.Admin;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.DayOfWeek;
import com.unical.model.Doctor;
import com.unical.model.Instructor;
import com.unical.model.LabSupervisor;
import com.unical.model.ProposedAvailabilitySlot;
import com.unical.model.RequestStatus;
import com.unical.model.UserRole;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Persists availability-change requests and their proposed slots. */
public final class AvailabilityChangeRequestRepository extends JdbcRepositorySupport {
    private static final String PARENT_SELECT =
            "SELECT r.requestId,r.submittedByInstructorId,r.reviewedByAdminId,r.submittedAt,"
                    + "r.status,r.reason,r.decisionNotes,r.reviewedAt,"
                    + "acr.requestId AS availabilityChangeRequestId,acr.availabilityId,acr.effectiveFromDate,"
                    + "su.userId AS submitterUserId,su.username AS submitterUsername,"
                    + "su.fullName AS submitterFullName,su.email AS submitterEmail,"
                    + "su.phone AS submitterPhone,su.userType AS submitterUserType,"
                    + "su.accountStatus AS submitterAccountStatus,su.createdAt AS submitterCreatedAt,"
                    + "su.lastLoginAt AS submitterLastLoginAt,"
                    + "ru.userId AS reviewerUserId,ru.username AS reviewerUsername,"
                    + "ru.fullName AS reviewerFullName,ru.email AS reviewerEmail,"
                    + "ru.phone AS reviewerPhone,ru.userType AS reviewerUserType,"
                    + "ru.accountStatus AS reviewerAccountStatus,ru.createdAt AS reviewerCreatedAt,"
                    + "ru.lastLoginAt AS reviewerLastLoginAt "
                    + "FROM Requests r LEFT JOIN AvailabilityChangeRequests acr "
                    + "ON acr.requestId=r.requestId "
                    + "LEFT JOIN Users su ON su.userId=r.submittedByInstructorId "
                    + "LEFT JOIN Users ru ON ru.userId=r.reviewedByAdminId ";
    private static final String SLOT_SELECT =
            "SELECT p.requestId,p.proposedSlotId,p.dayOfWeek,p.startTime,p.endTime "
                    + "FROM ProposedAvailabilitySlots p "
                    + "JOIN AvailabilityChangeRequests acr ON acr.requestId=p.requestId "
                    + "JOIN Requests r ON r.requestId=acr.requestId ";

    public AvailabilityChangeRequestRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<AvailabilityChangeRequest> findById(int requestId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginReadTransaction(c);
            try {
                List<RequestHeader> headers = loadHeaders(c, PARENT_SELECT
                                + "WHERE r.requestId=? AND acr.requestId IS NOT NULL",
                        p -> p.setInt(1, requestId));
                if (headers.isEmpty()) {
                    if (ownsTransaction) c.commit();
                    return Optional.empty();
                }
                if (headers.size() != 1) {
                    throw new SQLException("Availability change request " + requestId
                            + " returned more than one parent row");
                }
                Map<Integer, List<ProposedAvailabilitySlot>> slots = loadSlots(c,
                        "WHERE p.requestId=?", p -> p.setInt(1, requestId));
                AvailabilityChangeRequest result = restore(headers.get(0), slots);
                if (ownsTransaction) c.commit();
                return Optional.of(result);
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("find availability change request", e);
        }
    }

    public List<AvailabilityChangeRequest> findBySubmittedByInstructorId(int instructorId) {
        String condition = "WHERE r.submittedByInstructorId=? AND acr.requestId IS NOT NULL";
        return findMany("find availability change requests by instructor",
                PARENT_SELECT + condition, p -> p.setInt(1, instructorId),
                condition, p -> p.setInt(1, instructorId));
    }

    public List<AvailabilityChangeRequest> findByAvailabilityId(int availabilityId) {
        String condition = "WHERE acr.availabilityId=?";
        return findMany("find availability change requests by availability",
                PARENT_SELECT + condition, p -> p.setInt(1, availabilityId),
                condition, p -> p.setInt(1, availabilityId));
    }

    /** Lists all availability-change requests with their persisted proposed slots. */
    public List<AvailabilityChangeRequest> findAll() {
        String condition = "WHERE p.requestId IN (SELECT acr.requestId FROM AvailabilityChangeRequests acr)";
        return findMany("find all availability change requests",
                PARENT_SELECT + "WHERE acr.requestId IS NOT NULL ORDER BY r.submittedAt,r.requestId",
                p -> { }, condition, p -> { });
    }

    public int insert(AvailabilityChangeRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.requestId() != null) {
            throw new IllegalArgumentException("requestId must be null for a new availability change request");
        }
        if (request.status() != RequestStatus.Pending) {
            throw new IllegalArgumentException("A new availability change request must have Pending status");
        }
        if (request.effectiveFromDate() == null) {
            throw new IllegalArgumentException("A new availability change request must have an effective date");
        }
        if (request.reviewedBy() != null) {
            throw new IllegalArgumentException("A new availability change request must not have reviewedBy");
        }
        if (request.decisionNotes() != null) {
            throw new IllegalArgumentException("A new availability change request must not have decisionNotes");
        }
        if (request.reviewedAt() != null) {
            throw new IllegalArgumentException("A new availability change request must not have reviewedAt");
        }
        Integer submittedById = request.submittedBy().userId();
        if (submittedById == null) {
            throw new IllegalArgumentException("submittedBy userId is required for persistence");
        }
        Integer reviewedById = request.reviewedBy() == null ? null : request.reviewedBy().userId();
        if (request.reviewedBy() != null && reviewedById == null) {
            throw new IllegalArgumentException("reviewedBy userId is required when a reviewer is supplied");
        }

        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginWriteTransaction(c);
            try {
                int requestId = insertRequest(c, request, submittedById, reviewedById);
                insertAvailabilityChange(c, requestId, request.availabilityId(),
                        request.effectiveFromDate());
                insertProposedSlots(c, requestId, request.proposedSlots());
                if (ownsTransaction) c.commit();
                return requestId;
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("insert availability change request and proposed slots", e);
        }
    }

    private List<AvailabilityChangeRequest> findMany(String operation, String parentSql,
                                                      Binder parentBinder, String condition,
                                                      Binder slotBinder) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginReadTransaction(c);
            try {
                List<RequestHeader> headers = loadHeaders(c, parentSql, parentBinder);
                if (headers.isEmpty()) {
                    if (ownsTransaction) c.commit();
                    return List.of();
                }
                Map<Integer, List<ProposedAvailabilitySlot>> slots = loadSlots(c, condition, slotBinder);
                List<AvailabilityChangeRequest> result = new ArrayList<>(headers.size());
                for (RequestHeader header : headers) result.add(restore(header, slots));
                if (ownsTransaction) c.commit();
                return List.copyOf(result);
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static List<RequestHeader> loadHeaders(Connection c, String sql, Binder binder)
            throws SQLException {
        List<RequestHeader> headers = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) headers.add(mapHeader(r));
            }
        }
        return headers;
    }

    private static Map<Integer, List<ProposedAvailabilitySlot>> loadSlots(
            Connection c, String condition, Binder binder) throws SQLException {
        Map<Integer, List<ProposedAvailabilitySlot>> slotsByRequest = new HashMap<>();
        try (PreparedStatement p = c.prepareStatement(SLOT_SELECT + condition)) {
            binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    int requestId = r.getInt("requestId");
                    if (r.wasNull()) throw new SQLException("ProposedAvailabilitySlots.requestId is NULL");
                    slotsByRequest.computeIfAbsent(requestId, ignored -> new ArrayList<>())
                            .add(mapSlot(r));
                }
            }
        }
        return slotsByRequest;
    }

    private static RequestHeader mapHeader(ResultSet r) throws SQLException {
        int requestId = r.getInt("requestId");
        if (r.wasNull()) throw new SQLException("Requests.requestId is NULL");
        int availabilityRequestId = r.getInt("availabilityChangeRequestId");
        if (r.wasNull()) {
            throw new SQLException("Request " + requestId
                    + " is missing its AvailabilityChangeRequests subtype row");
        }
        if (availabilityRequestId != requestId) {
            throw new SQLException("AvailabilityChangeRequests requestId does not match Requests requestId "
                    + requestId);
        }
        int submittedById = r.getInt("submittedByInstructorId");
        if (r.wasNull()) throw new SQLException("Requests.submittedByInstructorId is NULL");
        int reviewerIdValue = r.getInt("reviewedByAdminId");
        Integer reviewerId = r.wasNull() ? null : reviewerIdValue;
        LocalDateTime submittedAt = r.getObject("submittedAt", LocalDateTime.class);
        if (submittedAt == null) throw new SQLException("Requests.submittedAt is NULL");
        String statusValue = r.getString("status");
        RequestStatus status;
        try {
            status = RequestStatus.valueOf(statusValue);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Unexpected Requests.status value: " + statusValue, e);
        }

        int availabilityIdValue = r.getInt("availabilityId");
        Integer availabilityId = r.wasNull() ? null : availabilityIdValue;
        LocalDate effectiveFromDate = r.getObject("effectiveFromDate", LocalDate.class);
        Instructor submitter = mapSubmitter(r, requestId, submittedById);
        Admin reviewer = reviewerId == null ? null : mapReviewer(r, reviewerId);
        LocalDateTime reviewedAt = r.getObject("reviewedAt", LocalDateTime.class);
        return new RequestHeader(requestId, submitter, submittedAt, status,
                reviewer, r.getString("decisionNotes"), reviewedAt,
                r.getString("reason"), availabilityId, effectiveFromDate);
    }

    private static Instructor mapSubmitter(ResultSet r, int requestId, int expectedUserId)
            throws SQLException {
        int joinedUserId = r.getInt("submitterUserId");
        if (r.wasNull()) {
            throw new SQLException("Request " + requestId + " references missing submitter User "
                    + expectedUserId);
        }
        if (joinedUserId != expectedUserId) {
            throw new SQLException("Request submitter user ID did not match its joined Users row");
        }
        UserRole role = readRole(r, "submitterUserType", expectedUserId);
        AccountStatus accountStatus = readAccountStatus(r, "submitterAccountStatus", expectedUserId);
        LocalDateTime createdAt = r.getObject("submitterCreatedAt", LocalDateTime.class);
        LocalDateTime lastLoginAt = r.getObject("submitterLastLoginAt", LocalDateTime.class);
        String username = r.getString("submitterUsername");
        String fullName = r.getString("submitterFullName");
        String email = r.getString("submitterEmail");
        String phone = r.getString("submitterPhone");
        return switch (role) {
            case DOCTOR -> new Doctor(joinedUserId, username, fullName, email, phone,
                    accountStatus, createdAt, lastLoginAt);
            case LAB_SUPERVISOR -> new LabSupervisor(joinedUserId, username, fullName, email,
                    phone, accountStatus, createdAt, lastLoginAt);
            default -> throw new SQLException("Request submitter user " + expectedUserId
                    + " has incompatible role " + role);
        };
    }

    private static Admin mapReviewer(ResultSet r, int expectedUserId) throws SQLException {
        int joinedUserId = r.getInt("reviewerUserId");
        if (r.wasNull()) {
            throw new SQLException("Request reviewer user " + expectedUserId + " is missing");
        }
        if (joinedUserId != expectedUserId) {
            throw new SQLException("Request reviewer user ID did not match its joined Users row");
        }
        UserRole role = readRole(r, "reviewerUserType", expectedUserId);
        if (role != UserRole.ADMIN) {
            throw new SQLException("Request reviewer user " + expectedUserId
                    + " has incompatible role " + role + "; expected Admin");
        }
        AccountStatus accountStatus = readAccountStatus(r, "reviewerAccountStatus", expectedUserId);
        return new Admin(joinedUserId, r.getString("reviewerUsername"),
                r.getString("reviewerFullName"), r.getString("reviewerEmail"),
                r.getString("reviewerPhone"), accountStatus,
                r.getObject("reviewerCreatedAt", LocalDateTime.class),
                r.getObject("reviewerLastLoginAt", LocalDateTime.class));
    }

    private static UserRole readRole(ResultSet r, String column, int userId) throws SQLException {
        String value = r.getString(column);
        try {
            return UserRole.fromDatabase(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("User " + userId + " has an unexpected userType: " + value, e);
        }
    }

    private static AccountStatus readAccountStatus(ResultSet r, String column, int userId)
            throws SQLException {
        String value = r.getString(column);
        try {
            return AccountStatus.fromDatabase(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("User " + userId + " has an unexpected accountStatus: " + value, e);
        }
    }

    private static ProposedAvailabilitySlot mapSlot(ResultSet r) throws SQLException {
        int proposedSlotId = r.getInt("proposedSlotId");
        if (r.wasNull()) throw new SQLException("ProposedAvailabilitySlots.proposedSlotId is NULL");
        String dayValue = r.getString("dayOfWeek");
        DayOfWeek day;
        try {
            day = DayOfWeek.fromDatabase(dayValue);
        } catch (IllegalArgumentException e) {
            throw new SQLException("Unexpected ProposedAvailabilitySlots.dayOfWeek value: "
                    + dayValue, e);
        }
        LocalTime startTime = r.getObject("startTime", LocalTime.class);
        LocalTime endTime = r.getObject("endTime", LocalTime.class);
        if (startTime == null) throw new SQLException("ProposedAvailabilitySlots.startTime is NULL");
        if (endTime == null) throw new SQLException("ProposedAvailabilitySlots.endTime is NULL");
        try {
            return new ProposedAvailabilitySlot(proposedSlotId, day,
                    normalizeSqlTime(startTime), normalizeSqlTime(endTime));
        } catch (IllegalArgumentException e) {
            throw new SQLException("Invalid proposed availability slot " + proposedSlotId, e);
        }
    }

    private static AvailabilityChangeRequest restore(
            RequestHeader header, Map<Integer, List<ProposedAvailabilitySlot>> slotsByRequest) {
        return AvailabilityChangeRequest.restore(header.requestId(), header.submittedBy(),
                header.submittedAt(), header.status(), header.reviewedBy(),
                header.decisionNotes(), header.reviewedAt(), header.reason(),
                header.availabilityId(), header.effectiveFromDate(),
                slotsByRequest.getOrDefault(header.requestId(), List.of()));
    }

    private static int insertRequest(Connection c, AvailabilityChangeRequest request,
                                     int submittedById, Integer reviewedById) throws SQLException {
        String sql = "INSERT INTO Requests "
                + "(submittedByInstructorId,reviewedByAdminId,submittedAt,status,reason,decisionNotes,reviewedAt) "
                + "VALUES (?,?,?,?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            p.setInt(1, submittedById);
            setNullableInt(p, 2, reviewedById);
            p.setObject(3, request.submittedAt());
            p.setString(4, request.status().name());
            setNullableString(p, 5, request.reason());
            setNullableString(p, 6, request.decisionNotes());
            setNullableDateTime(p, 7, request.reviewedAt());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Request insert did not create exactly one row");
            }
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Database did not return requestId");
                int requestId = keys.getInt(1);
                if (keys.wasNull()) throw new SQLException("Database returned a null requestId");
                return requestId;
            }
        }
    }

    private static void insertAvailabilityChange(Connection c, int requestId,
                                                 Integer availabilityId,
                                                 LocalDate effectiveFromDate) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO AvailabilityChangeRequests (requestId,availabilityId,effectiveFromDate) "
                        + "VALUES (?,?,?)")) {
            p.setInt(1, requestId);
            setNullableInt(p, 2, availabilityId);
            p.setObject(3, effectiveFromDate);
            if (p.executeUpdate() != 1) {
                throw new SQLException("AvailabilityChangeRequests insert did not create exactly one row");
            }
        }
    }

    private static void insertProposedSlots(Connection c, int requestId,
                                            List<ProposedAvailabilitySlot> slots) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO ProposedAvailabilitySlots (requestId,dayOfWeek,startTime,endTime) "
                        + "VALUES (?,?,?,?)")) {
            for (ProposedAvailabilitySlot slot : slots) {
                p.setInt(1, requestId);
                p.setString(2, slot.day().databaseValue());
                p.setObject(3, normalizeSqlTime(slot.startTime()));
                p.setObject(4, normalizeSqlTime(slot.endTime()));
                if (p.executeUpdate() != 1) {
                    throw new SQLException("Proposed availability slot insert did not create exactly one row");
                }
            }
        }
    }

    private static void setNullableInt(PreparedStatement p, int index, Integer value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.INTEGER);
        else p.setInt(index, value);
    }

    private static void setNullableString(PreparedStatement p, int index, String value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.NVARCHAR);
        else p.setString(index, value);
    }

    private static void setNullableDateTime(PreparedStatement p, int index, LocalDateTime value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.TIMESTAMP);
        else p.setObject(index, value);
    }

    /** Rounds LocalTime to SQL Server TIME(7)'s nearest 100 ns. */
    private static LocalTime normalizeSqlTime(LocalTime time) {
        int roundedNanos = ((time.getNano() + 50) / 100) * 100;
        if (roundedNanos == 1_000_000_000) return time.withNano(0).plusSeconds(1);
        return time.withNano(roundedNanos);
    }

    private static void beginReadTransaction(Connection c) throws SQLException {
        c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        c.setAutoCommit(false);
    }

    private static void beginWriteTransaction(Connection c) throws SQLException {
        c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        c.setAutoCommit(false);
    }

    private static void rollback(Connection c, Throwable failure) {
        try {
            c.rollback();
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement p) throws SQLException;
    }

    private record RequestHeader(Integer requestId, Instructor submittedBy,
                                 LocalDateTime submittedAt, RequestStatus status,
                                 Admin reviewedBy, String decisionNotes,
                                 LocalDateTime reviewedAt, String reason,
                                 Integer availabilityId, LocalDate effectiveFromDate) { }
}
