package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AccountStatus;
import com.unical.model.AdditionalSessionRequest;
import com.unical.model.Admin;
import com.unical.model.ChangeScope;
import com.unical.model.DayOfWeek;
import com.unical.model.Doctor;
import com.unical.model.Instructor;
import com.unical.model.LabSupervisor;
import com.unical.model.OccurrenceCancellationRequest;
import com.unical.model.Request;
import com.unical.model.RequestStatus;
import com.unical.model.ReplacementSessionRequest;
import com.unical.model.ResourceChangeRequest;
import com.unical.model.SessionModificationRequest;
import com.unical.model.SessionRequest;
import com.unical.model.SessionRequestType;
import com.unical.model.UserRole;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Persists the SessionRequests hierarchy and its five concrete subtypes. */
public final class SessionRequestRepository extends JdbcRepositorySupport {
    private static final String SELECT =
            "SELECT r.requestId,r.submittedByInstructorId,r.reviewedByAdminId,r.submittedAt,"
                    + "r.status,r.reason,r.decisionNotes,r.reviewedAt,"
                    + "sr.requestId AS sessionRequestId,sr.sessionId,sr.occurrenceId,"
                    + "sr.proposedResourceId,sr.requestType,sr.changeScope,sr.effectiveFromDate,"
                    + "asr.requestId AS additionalRequestId,asr.assignmentGroupId,"
                    + "asr.proposedDate AS additionalProposedDate,"
                    + "asr.proposedStartTime AS additionalProposedStartTime,"
                    + "smr.requestId AS modificationRequestId,"
                    + "smr.proposedDate AS modificationProposedDate,"
                    + "smr.proposedDayOfWeek,smr.proposedStartTime AS modificationProposedStartTime,"
                    + "rcr.requestId AS resourceChangeRequestId,"
                    + "ocr.requestId AS cancellationRequestId,"
                    + "rsr.requestId AS replacementRequestId,rsr.originalOccurrenceId,"
                    + "rsr.proposedDate AS replacementProposedDate,"
                    + "rsr.proposedStartTime AS replacementProposedStartTime,"
                    + "acr.requestId AS availabilityChangeRequestId,"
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
                    + "FROM Requests r "
                    + "LEFT JOIN SessionRequests sr ON sr.requestId=r.requestId "
                    + "LEFT JOIN AdditionalSessionRequests asr ON asr.requestId=sr.requestId "
                    + "LEFT JOIN SessionModificationRequests smr ON smr.requestId=sr.requestId "
                    + "LEFT JOIN ResourceChangeRequests rcr ON rcr.requestId=sr.requestId "
                    + "LEFT JOIN OccurrenceCancellationRequests ocr ON ocr.requestId=sr.requestId "
                    + "LEFT JOIN ReplacementSessionRequests rsr ON rsr.requestId=sr.requestId "
                    + "LEFT JOIN AvailabilityChangeRequests acr ON acr.requestId=r.requestId "
                    + "LEFT JOIN Users su ON su.userId=r.submittedByInstructorId "
                    + "LEFT JOIN Users ru ON ru.userId=r.reviewedByAdminId ";

    public SessionRequestRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<SessionRequest> findById(int requestId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginReadTransaction(c);
            try {
                List<SessionRequest> rows = query(c, SELECT + "WHERE r.requestId=?",
                        p -> p.setInt(1, requestId), true);
                if (ownsTransaction) c.commit();
                return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("find session request", e);
        }
    }

    public List<SessionRequest> findBySubmittedByInstructorId(int instructorId) {
        return findMany("find session requests by instructor",
                "WHERE r.submittedByInstructorId=? AND sr.requestId IS NOT NULL",
                p -> p.setInt(1, instructorId));
    }

    public List<SessionRequest> findBySessionId(int sessionId) {
        return findMany("find session requests by session", "WHERE sr.sessionId=?",
                p -> p.setInt(1, sessionId));
    }

    public List<SessionRequest> findByOccurrenceId(int occurrenceId) {
        return findMany("find session requests by occurrence",
                "WHERE sr.occurrenceId=? OR EXISTS (SELECT 1 "
                        + "FROM ResourceChangeRequestOccurrences rco "
                        + "WHERE rco.requestId=sr.requestId AND rco.occurrenceId=?)",
                p -> { p.setInt(1, occurrenceId); p.setInt(2, occurrenceId); });
    }

    public List<SessionRequest> findByProposedResourceId(int resourceId) {
        return findMany("find session requests by proposed resource",
                "WHERE sr.proposedResourceId=?", p -> p.setInt(1, resourceId));
    }

    public List<SessionRequest> findByType(SessionRequestType requestType) {
        Objects.requireNonNull(requestType, "requestType");
        return findMany("find session requests by type", "WHERE sr.requestType=?",
                p -> p.setString(1, requestType.name()));
    }

    public int insert(AdditionalSessionRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.proposedResourceId() == null || request.proposedResourceId() <= 0) {
            throw new IllegalArgumentException(
                    "An Additional Session cannot be persisted without a selected resource");
        }
        return insertRequest(request, SessionRequestType.AdditionalSession,
                (c, id, value) -> insertAdditional(c, id, (AdditionalSessionRequest) value));
    }

    public int insert(SessionModificationRequest request) {
        return insertRequest(request, SessionRequestType.SessionModification,
                (c, id, value) -> insertModification(c, id, (SessionModificationRequest) value));
    }

    public int insert(ResourceChangeRequest request) {
        return insertRequest(request, SessionRequestType.ResourceChange,
                (c, id, value) -> insertResourceChange(c, id, (ResourceChangeRequest) value));
    }

    public int insert(OccurrenceCancellationRequest request) {
        return insertRequest(request, SessionRequestType.OccurrenceCancellation,
                (c, id, value) -> insertRequestIdOnly(c, "OccurrenceCancellationRequests", id));
    }

    public int insert(ReplacementSessionRequest request) {
        return insertRequest(request, SessionRequestType.ReplacementSession,
                (c, id, value) -> insertReplacement(c, id, (ReplacementSessionRequest) value));
    }

    private List<SessionRequest> findMany(String operation, String condition, Binder binder) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginReadTransaction(c);
            try {
                List<SessionRequest> result = query(c,
                        SELECT + condition + " ORDER BY r.submittedAt,r.requestId", binder, false);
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

    private static List<SessionRequest> query(Connection c, String sql, Binder binder,
                                               boolean allowOtherRequestSubtype)
            throws SQLException {
        List<SessionRequest> result = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    int requestId = requiredInt(r, "requestId", "Requests.requestId");
                    Integer sessionRequestId = nullableIntObject(r, "sessionRequestId");
                    if (sessionRequestId == null) {
                        if (allowOtherRequestSubtype
                                && nullableIntObject(r, "availabilityChangeRequestId") != null) {
                            continue;
                        }
                        throw new SQLException("Request " + requestId
                                + " is missing its SessionRequests shared row");
                    }
                    if (sessionRequestId != requestId) {
                        throw new SQLException("Request " + requestId
                                + " has a mismatched SessionRequests row");
                    }
                    result.add(mapSessionRequest(c, r, requestId));
                }
            }
        }
        return result;
    }

    private static SessionRequest mapSessionRequest(Connection c, ResultSet r, int requestId)
            throws SQLException {
        int submittedById = requiredInt(r, "submittedByInstructorId",
                "Requests.submittedByInstructorId");
        int reviewerIdValue = r.getInt("reviewedByAdminId");
        Integer reviewerId = r.wasNull() ? null : reviewerIdValue;
        LocalDateTime submittedAt = requiredDateTime(r, "submittedAt", "Requests.submittedAt");
        RequestStatus status = readRequestStatus(r.getString("status"), requestId);
        LocalDateTime reviewedAt = r.getObject("reviewedAt", LocalDateTime.class);

        Instructor submitter = mapSubmitter(r, requestId, submittedById);
        Admin reviewer = reviewerId == null ? null : mapReviewer(r, requestId, reviewerId);
        String reason = r.getString("reason");
        String decisionNotes = r.getString("decisionNotes");

        int sessionIdValue = r.getInt("sessionId");
        Integer sessionId = r.wasNull() ? null : sessionIdValue;
        int occurrenceIdValue = r.getInt("occurrenceId");
        Integer occurrenceId = r.wasNull() ? null : occurrenceIdValue;
        int resourceIdValue = r.getInt("proposedResourceId");
        Integer proposedResourceId = r.wasNull() ? null : resourceIdValue;
        SessionRequestType type = readRequestType(r.getString("requestType"), requestId);
        ChangeScope scope = readChangeScope(r.getString("changeScope"), requestId);
        LocalDate effectiveFromDate = r.getObject("effectiveFromDate", LocalDate.class);

        boolean additional = subtypeExists(r, "additionalRequestId", requestId);
        boolean modification = subtypeExists(r, "modificationRequestId", requestId);
        boolean resourceChange = subtypeExists(r, "resourceChangeRequestId", requestId);
        boolean cancellation = subtypeExists(r, "cancellationRequestId", requestId);
        boolean replacement = subtypeExists(r, "replacementRequestId", requestId);
        int subtypeCount = (additional ? 1 : 0) + (modification ? 1 : 0)
                + (resourceChange ? 1 : 0) + (cancellation ? 1 : 0) + (replacement ? 1 : 0);
        if (subtypeCount != 1) {
            throw new SQLException("Session request " + requestId + " with type " + type
                    + " has " + subtypeCount + " subtype rows; expected exactly one");
        }

        try {
            if (type == SessionRequestType.AdditionalSession && additional) {
                Integer groupId = nullableIntObject(r, "assignmentGroupId");
                LocalDate date = r.getObject("additionalProposedDate", LocalDate.class);
                LocalTime time = r.getObject("additionalProposedStartTime", LocalTime.class);
                return AdditionalSessionRequest.restore(requestId, submitter, submittedAt,
                        status, reviewer, decisionNotes, reviewedAt, reason,
                        sessionId, occurrenceId, proposedResourceId, type, scope,
                        effectiveFromDate, groupId, date, time);
            }
            if (type == SessionRequestType.SessionModification && modification) {
                LocalDate date = r.getObject("modificationProposedDate", LocalDate.class);
                DayOfWeek day = readDay(r.getString("proposedDayOfWeek"), requestId);
                LocalTime time = r.getObject("modificationProposedStartTime", LocalTime.class);
                return SessionModificationRequest.restore(requestId, submitter, submittedAt,
                        status, reviewer, decisionNotes, reviewedAt, reason,
                        sessionId, occurrenceId, proposedResourceId, type, scope,
                        effectiveFromDate, date, day, time);
            }
            if (type == SessionRequestType.ResourceChange && resourceChange) {
                Set<Integer> selectedOccurrenceIds = findSelectedOccurrenceIds(c, requestId);
                if (scope != ChangeScope.SelectedOccurrences && !selectedOccurrenceIds.isEmpty()) {
                    throw new SQLException("Resource Change request " + requestId
                            + " has selected occurrence rows for scope " + scope);
                }
                return ResourceChangeRequest.restore(requestId, submitter, submittedAt,
                        status, reviewer, decisionNotes, reviewedAt, reason,
                        sessionId, occurrenceId, proposedResourceId, type, scope,
                        effectiveFromDate, selectedOccurrenceIds);
            }
            if (type == SessionRequestType.OccurrenceCancellation && cancellation) {
                return OccurrenceCancellationRequest.restore(requestId, submitter, submittedAt,
                        status, reviewer, decisionNotes, reviewedAt, reason,
                        sessionId, occurrenceId, proposedResourceId, type, scope,
                        effectiveFromDate);
            }
            if (type == SessionRequestType.ReplacementSession && replacement) {
                Integer originalOccurrenceId = nullableIntObject(r, "originalOccurrenceId");
                LocalDate date = r.getObject("replacementProposedDate", LocalDate.class);
                LocalTime time = r.getObject("replacementProposedStartTime", LocalTime.class);
                return ReplacementSessionRequest.restore(requestId, submitter, submittedAt,
                        status, reviewer, decisionNotes, reviewedAt, reason,
                        sessionId, occurrenceId, proposedResourceId, type, scope,
                        effectiveFromDate, date, time, originalOccurrenceId);
            }
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Invalid persisted session request " + requestId
                    + " for discriminator " + type + ": " + e.getMessage(), e);
        }
        throw new SQLException("Session request " + requestId + " discriminator " + type
                + " does not match its subtype row");
    }

    private static Set<Integer> findSelectedOccurrenceIds(Connection c, int requestId)
            throws SQLException {
        Set<Integer> occurrenceIds = new LinkedHashSet<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT occurrenceId FROM ResourceChangeRequestOccurrences "
                        + "WHERE requestId=? ORDER BY occurrenceId")) {
            p.setInt(1, requestId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    int occurrenceId = r.getInt("occurrenceId");
                    if (r.wasNull() || occurrenceId <= 0 || !occurrenceIds.add(occurrenceId)) {
                        throw new SQLException("Resource Change request " + requestId
                                + " has an invalid or duplicate selected occurrence ID");
                    }
                }
            }
        }
        return Set.copyOf(occurrenceIds);
    }

    private static Instructor mapSubmitter(ResultSet r, int requestId, int expectedUserId)
            throws SQLException {
        int userId = requiredInt(r, "submitterUserId", "Request " + requestId + " submitter User");
        if (userId != expectedUserId) {
            throw new SQLException("Request " + requestId + " submitter user ID does not match Users");
        }
        UserRole role = readRole(r.getString("submitterUserType"), expectedUserId);
        AccountStatus accountStatus = readAccountStatus(r.getString("submitterAccountStatus"), expectedUserId);
        LocalDateTime createdAt = r.getObject("submitterCreatedAt", LocalDateTime.class);
        LocalDateTime lastLoginAt = r.getObject("submitterLastLoginAt", LocalDateTime.class);
        String username = r.getString("submitterUsername");
        String fullName = r.getString("submitterFullName");
        String email = r.getString("submitterEmail");
        String phone = r.getString("submitterPhone");
        return switch (role) {
            case DOCTOR -> new Doctor(userId, username, fullName, email, phone,
                    accountStatus, createdAt, lastLoginAt);
            case LAB_SUPERVISOR -> new LabSupervisor(userId, username, fullName, email,
                    phone, accountStatus, createdAt, lastLoginAt);
            default -> throw new SQLException("Request " + requestId + " submitter User "
                    + expectedUserId + " has incompatible role " + role);
        };
    }

    private static Admin mapReviewer(ResultSet r, int requestId, int expectedUserId)
            throws SQLException {
        int userId = requiredInt(r, "reviewerUserId", "Request " + requestId + " reviewer User");
        if (userId != expectedUserId) {
            throw new SQLException("Request " + requestId + " reviewer user ID does not match Users");
        }
        UserRole role = readRole(r.getString("reviewerUserType"), expectedUserId);
        if (role != UserRole.ADMIN) {
            throw new SQLException("Request " + requestId + " reviewer User " + expectedUserId
                    + " has incompatible role " + role + "; expected Admin");
        }
        AccountStatus accountStatus = readAccountStatus(r.getString("reviewerAccountStatus"), expectedUserId);
        return new Admin(userId, r.getString("reviewerUsername"),
                r.getString("reviewerFullName"), r.getString("reviewerEmail"),
                r.getString("reviewerPhone"), accountStatus,
                r.getObject("reviewerCreatedAt", LocalDateTime.class),
                r.getObject("reviewerLastLoginAt", LocalDateTime.class));
    }

    private int insertRequest(SessionRequest request, SessionRequestType expected,
                              SubtypeInsert subtypeInsert) {
        Objects.requireNonNull(request, "request");
        if (request.requestType() != expected) {
            throw new IllegalArgumentException("Expected " + expected + " but received "
                    + request.requestType());
        }
        if (request.requestId() != null) {
            throw new IllegalArgumentException("requestId must be null for a new session request");
        }
        int submitterId = requiredModelId(request.submittedBy().userId(), "submittedBy.userId");
        Integer reviewerId = request.reviewedBy() == null ? null
                : requiredModelId(request.reviewedBy().userId(), "reviewedBy.userId");

        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginWriteTransaction(c);
            try {
                int requestId = insertParent(c, request, submitterId, reviewerId);
                insertShared(c, requestId, request);
                subtypeInsert.insert(c, requestId, request);
                if (ownsTransaction) c.commit();
                return requestId;
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("insert " + expected + " session request", e);
        }
    }

    private static int insertParent(Connection c, Request request, int submitterId,
                                    Integer reviewerId) throws SQLException {
        String sql = "INSERT INTO Requests (submittedByInstructorId,reviewedByAdminId,submittedAt,"
                + "status,reason,decisionNotes,reviewedAt) VALUES (?,?,?,?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            p.setInt(1, submitterId);
            nullableInt(p, 2, reviewerId);
            p.setObject(3, request.submittedAt());
            p.setString(4, request.status().name());
            nullableString(p, 5, request.reason());
            nullableString(p, 6, request.decisionNotes());
            nullableDateTime(p, 7, request.reviewedAt());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Requests insert did not create exactly one row");
            }
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Database did not return requestId");
                int requestId = keys.getInt(1);
                if (keys.wasNull()) throw new SQLException("Database returned a null requestId");
                return requestId;
            }
        }
    }

    private static void insertShared(Connection c, int requestId, SessionRequest request)
            throws SQLException {
        String sql = "INSERT INTO SessionRequests (requestId,sessionId,occurrenceId,"
                + "proposedResourceId,requestType,changeScope,effectiveFromDate) VALUES (?,?,?,?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            nullableInt(p, 2, request.sessionId());
            nullableInt(p, 3, request.occurrenceId());
            nullableInt(p, 4, request.proposedResourceId());
            p.setString(5, request.requestType().name());
            nullableEnum(p, 6, request.changeScope() == null ? null : request.changeScope().name());
            nullableDate(p, 7, request.effectiveFromDate());
            if (p.executeUpdate() != 1) {
                throw new SQLException("SessionRequests insert did not create exactly one row");
            }
        }
    }

    private static void insertAdditional(Connection c, int requestId,
                                         AdditionalSessionRequest request) throws SQLException {
        String sql = "INSERT INTO AdditionalSessionRequests "
                + "(requestId,assignmentGroupId,proposedDate,proposedStartTime) VALUES (?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            p.setInt(2, request.assignmentGroupId());
            p.setObject(3, request.proposedDate());
            p.setObject(4, request.proposedStartTime());
            requireInserted(p, "AdditionalSessionRequests");
        }
    }

    private static void insertModification(Connection c, int requestId,
                                           SessionModificationRequest request) throws SQLException {
        String sql = "INSERT INTO SessionModificationRequests "
                + "(requestId,proposedDate,proposedDayOfWeek,proposedStartTime) VALUES (?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            nullableDate(p, 2, request.proposedDate());
            nullableEnum(p, 3, request.proposedDayOfWeek() == null ? null
                    : request.proposedDayOfWeek().databaseValue());
            nullableTime(p, 4, request.proposedStartTime());
            requireInserted(p, "SessionModificationRequests");
        }
    }

    private static void insertResourceChange(Connection c, int requestId,
                                             ResourceChangeRequest request) throws SQLException {
        insertRequestIdOnly(c, "ResourceChangeRequests", requestId);
        if (request.changeScope() == ChangeScope.SelectedOccurrences) {
            String sql = "INSERT INTO ResourceChangeRequestOccurrences (requestId,occurrenceId) VALUES (?,?)";
            try (PreparedStatement p = c.prepareStatement(sql)) {
                for (Integer occurrenceId : request.selectedOccurrenceIds()) {
                    p.setInt(1, requestId);
                    p.setInt(2, occurrenceId);
                    requireInserted(p, "ResourceChangeRequestOccurrences");
                }
            }
        }
    }

    private static void insertReplacement(Connection c, int requestId,
                                           ReplacementSessionRequest request) throws SQLException {
        String sql = "INSERT INTO ReplacementSessionRequests "
                + "(requestId,originalOccurrenceId,proposedDate,proposedStartTime) VALUES (?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            p.setInt(2, request.originalOccurrenceId());
            p.setObject(3, request.proposedDate());
            p.setObject(4, request.proposedStartTime());
            requireInserted(p, "ReplacementSessionRequests");
        }
    }

    private static void insertRequestIdOnly(Connection c, String table, int requestId)
            throws SQLException {
        // Table names are private constants selected by the typed overloads above.
        if (!"ResourceChangeRequests".equals(table)
                && !"OccurrenceCancellationRequests".equals(table)) {
            throw new IllegalArgumentException("Unsupported session-request subtype table");
        }
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO " + table + " (requestId) VALUES (?)")) {
            p.setInt(1, requestId);
            requireInserted(p, table);
        }
    }

    private static void requireInserted(PreparedStatement p, String table) throws SQLException {
        if (p.executeUpdate() != 1) {
            throw new SQLException(table + " insert did not create exactly one row");
        }
    }

    private static boolean subtypeExists(ResultSet r, String column, int requestId)
            throws SQLException {
        int value = r.getInt(column);
        if (r.wasNull()) return false;
        if (value != requestId) {
            throw new SQLException(column + " does not match requestId " + requestId);
        }
        return true;
    }

    private static SessionRequestType readRequestType(String value, int requestId)
            throws SQLException {
        try {
            return SessionRequestType.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Request " + requestId + " has unexpected requestType: " + value, e);
        }
    }

    private static RequestStatus readRequestStatus(String value, int requestId) throws SQLException {
        try {
            return RequestStatus.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Request " + requestId + " has unexpected status: " + value, e);
        }
    }

    private static ChangeScope readChangeScope(String value, int requestId) throws SQLException {
        if (value == null) return null;
        try {
            return ChangeScope.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("Request " + requestId + " has unexpected changeScope: " + value, e);
        }
    }

    private static DayOfWeek readDay(String value, int requestId) throws SQLException {
        if (value == null) return null;
        try {
            return DayOfWeek.fromDatabase(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("Request " + requestId + " has unexpected proposedDayOfWeek: "
                    + value, e);
        }
    }

    private static UserRole readRole(String value, int userId) throws SQLException {
        try {
            return UserRole.fromDatabase(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("User " + userId + " has unexpected userType: " + value, e);
        }
    }

    private static AccountStatus readAccountStatus(String value, int userId) throws SQLException {
        try {
            return AccountStatus.fromDatabase(value);
        } catch (IllegalArgumentException e) {
            throw new SQLException("User " + userId + " has unexpected accountStatus: " + value, e);
        }
    }

    private static int requiredInt(ResultSet r, String column, String description)
            throws SQLException {
        int value = r.getInt(column);
        if (r.wasNull()) throw new SQLException(description + " is NULL or missing");
        return value;
    }

    private static Integer nullableIntObject(ResultSet r, String column) throws SQLException {
        int value = r.getInt(column);
        return r.wasNull() ? null : value;
    }

    private static LocalDateTime requiredDateTime(ResultSet r, String column, String description)
            throws SQLException {
        LocalDateTime value = r.getObject(column, LocalDateTime.class);
        if (value == null) throw new SQLException(description + " is NULL or missing");
        return value;
    }

    private static int requiredModelId(Integer id, String description) {
        if (id == null) throw new IllegalArgumentException(description + " is required for persistence");
        return id;
    }
    private static void nullableEnum(PreparedStatement p, int index, String value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.VARCHAR);
        else p.setString(index, value);
    }

    private static void nullableDate(PreparedStatement p, int index, LocalDate value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.DATE);
        else p.setObject(index, value);
    }

    private static void nullableTime(PreparedStatement p, int index, LocalTime value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.TIME);
        else p.setObject(index, value);
    }

    private static void nullableDateTime(PreparedStatement p, int index, LocalDateTime value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.TIMESTAMP);
        else p.setObject(index, value);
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

    @FunctionalInterface
    private interface SubtypeInsert {
        void insert(Connection c, int requestId, SessionRequest request) throws SQLException;
    }
}
