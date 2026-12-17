package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.RequestStatus;
import com.unical.model.RequestStatusHistory;
import com.unical.model.RequestValidationRecord;
import com.unical.model.ValidationResult;
import com.unical.model.ValidationStage;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Persists request review state and its status-history and validation records. */
public final class RequestWorkflowRepository extends JdbcRepositorySupport {
    public RequestWorkflowRepository(DatabaseConfig config) {
        super(config);
    }

    /** Updates only the status and review metadata; it does not create history or validation rows. */
    public void updateStatus(int requestId, RequestStatus status,
                             Integer reviewedByAdminId, String decisionNotes,
                             LocalDateTime reviewedAt) {
        Objects.requireNonNull(status, "status");
        rejectUnguardedApproval(status);
        String sql = "UPDATE Requests SET status=?,reviewedByAdminId=?,decisionNotes=?,reviewedAt=? "
                + "WHERE requestId=?";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, status.name());
            nullableInt(p, 2, reviewedByAdminId);
            nullableString(p, 3, decisionNotes);
            nullableDateTime(p, 4, reviewedAt);
            p.setInt(5, requestId);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Request " + requestId + " does not exist or was not updated");
            }
        } catch (SQLException e) {
            throw failure("update request status", e);
        }
    }

    /** Updates request state and appends the supplied history row atomically. */
    public int updateStatusWithHistory(int requestId, Integer reviewedByAdminId,
                                       String decisionNotes, LocalDateTime reviewedAt,
                                       RequestStatusHistory history) {
        Objects.requireNonNull(history, "history");
        rejectUnguardedApproval(history.newStatus());
        if (!Integer.valueOf(requestId).equals(history.requestId())) {
            throw new IllegalArgumentException("history.requestId must match requestId");
        }
        if (history.historyId() != null) {
            throw new IllegalArgumentException("historyId must be null for a new history row");
        }

        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginTransaction(c);
            try {
                RequestStatus currentStatus = readCurrentStatusForUpdate(c, requestId);
                if (currentStatus != history.oldStatus()) {
                    throw new SQLException("Request " + requestId + " is " + currentStatus
                            + "; expected " + history.oldStatus());
                }
                updateRequestStatus(c, requestId, history.newStatus(), reviewedByAdminId,
                        decisionNotes, reviewedAt);
                int historyId = insertStatusHistory(c, history);
                if (ownsTransaction) c.commit();
                return historyId;
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("update request status with history", e);
        }
    }

    /** Locks and reads the request before a decision or any decision processing begins. */
    public LockedRequest lockRequestForDecision(int requestId) {
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("A request decision lock requires an active outer transaction");
        }
        String sql = "SELECT r.requestId,r.status,"
                + "CASE WHEN sr.requestId IS NULL THEN 0 ELSE 1 END AS hasSessionRequest,"
                + "CASE WHEN acr.requestId IS NULL THEN 0 ELSE 1 END AS hasAvailabilityRequest "
                + "FROM Requests r WITH (UPDLOCK,HOLDLOCK,ROWLOCK) "
                + "LEFT JOIN SessionRequests sr ON sr.requestId=r.requestId "
                + "LEFT JOIN AvailabilityChangeRequests acr ON acr.requestId=r.requestId "
                + "WHERE r.requestId=?";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Request " + requestId + " does not exist");
                int id = r.getInt("requestId");
                RequestStatus status = parseStatus(r.getString("status"), requestId);
                boolean sessionRequest = r.getBoolean("hasSessionRequest");
                boolean availabilityRequest = r.getBoolean("hasAvailabilityRequest");
                if (r.wasNull()) throw new SQLException("Request subtype mapping is NULL for " + requestId);
                if (r.next()) throw new SQLException("Request " + requestId + " returned multiple rows");
                return new LockedRequest(id, status, sessionRequest, availabilityRequest);
            }
        } catch (SQLException e) {
            throw failure("lock request for decision", e);
        }
    }

    /**
     * Completes an approval after its application has succeeded in the caller's outer
     * transaction. Generic status-update methods deliberately reject Approved.
     */
    public int completeApprovalWithHistory(LockedRequest lockedRequest, int adminId,
                                           String decisionNotes, LocalDateTime reviewedAt,
                                           RequestStatusHistory history) {
        Objects.requireNonNull(lockedRequest, "lockedRequest");
        Objects.requireNonNull(reviewedAt, "reviewedAt");
        Objects.requireNonNull(history, "history");
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Approval completion requires an active outer transaction");
        }
        if (lockedRequest.status() != RequestStatus.Pending
                || history.oldStatus() != RequestStatus.Pending
                || history.newStatus() != RequestStatus.Approved
                || !Integer.valueOf(lockedRequest.requestId()).equals(history.requestId())
                || history.changedByUserId() != adminId) {
            throw new IllegalArgumentException("Approval history and locked Pending request must agree");
        }
        if (history.historyId() != null) {
            throw new IllegalArgumentException("historyId must be null for a new history row");
        }

        String sql = "UPDATE Requests SET status=?,reviewedByAdminId=?,decisionNotes=?,reviewedAt=? "
                + "WHERE requestId=? AND status=?";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, RequestStatus.Approved.name());
            p.setInt(2, adminId);
            nullableString(p, 3, decisionNotes);
            nullableDateTime(p, 4, reviewedAt);
            p.setInt(5, lockedRequest.requestId());
            p.setString(6, RequestStatus.Pending.name());
            int affected = p.executeUpdate();
            if (affected == 0) {
                throw new IllegalStateException("Request " + lockedRequest.requestId()
                        + " is no longer Pending");
            }
            if (affected != 1) {
                throw new IllegalStateException("Approval updated " + affected
                        + " rows for request " + lockedRequest.requestId());
            }
        } catch (SQLException e) {
            throw failure("complete approved request status", e);
        }

        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            return insertStatusHistory(c, history);
        } catch (SQLException e) {
            throw failure("insert approval status history", e);
        }
    }

    private static void rejectUnguardedApproval(RequestStatus status) {
        if (status == RequestStatus.Approved) {
            throw new IllegalArgumentException(
                    "Approved status requires the guarded approval completion path");
        }
    }

    private static RequestStatus parseStatus(String value, int requestId) throws SQLException {
        try {
            return RequestStatus.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Request " + requestId + " has an unexpected status: " + value, e);
        }
    }

    /** Decision state loaded while the request row lock is held by the active transaction. */
    public record LockedRequest(int requestId, RequestStatus status,
                                boolean hasSessionRequest, boolean hasAvailabilityRequest) {
        public LockedRequest {
            Objects.requireNonNull(status, "status");
        }
    }

    public int insertStatusHistory(RequestStatusHistory history) {
        Objects.requireNonNull(history, "history");
        if (history.historyId() != null) {
            throw new IllegalArgumentException("historyId must be null for a new history row");
        }
        String sql = "INSERT INTO RequestStatusHistory "
                + "(requestId,oldStatus,newStatus,changedByUserId,changedAt,notes) "
                + "VALUES (?,?,?,?,?,?)";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bindStatusHistory(p, history);
            requireOneInsert(p, "RequestStatusHistory");
            return generatedId(p, "historyId");
        } catch (SQLException e) {
            throw failure("insert request status history", e);
        }
    }

    public List<RequestStatusHistory> findStatusHistoryByRequestId(int requestId) {
        String sql = "SELECT historyId,requestId,oldStatus,newStatus,changedByUserId,changedAt,notes "
                + "FROM RequestStatusHistory WHERE requestId=? ORDER BY changedAt,historyId";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            try (ResultSet r = p.executeQuery()) {
                List<RequestStatusHistory> result = new ArrayList<>();
                while (r.next()) result.add(mapStatusHistory(r));
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw failure("find request status history", e);
        }
    }

    public int insertValidationRecord(RequestValidationRecord record) {
        Objects.requireNonNull(record, "record");
        if (record.validationId() != null) {
            throw new IllegalArgumentException("validationId must be null for a new validation record");
        }
        String sql = "INSERT INTO RequestValidationRecords "
                + "(requestId,validationStage,validationResult,details,checkedAt,validatedByUserId) "
                + "VALUES (?,?,?,?,?,?)";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            p.setInt(1, record.requestId());
            p.setString(2, record.validationStage().name());
            p.setString(3, record.validationResult().name());
            nullableString(p, 4, record.details());
            p.setObject(5, record.checkedAt());
            nullableInt(p, 6, record.validatedByUserId());
            requireOneInsert(p, "RequestValidationRecords");
            return generatedId(p, "validationId");
        } catch (SQLException e) {
            throw failure("insert request validation record", e);
        }
    }

    public List<RequestValidationRecord> findValidationRecordsByRequestId(int requestId) {
        String sql = "SELECT validationId,requestId,validationStage,validationResult,details,"
                + "checkedAt,validatedByUserId FROM RequestValidationRecords "
                + "WHERE requestId=? ORDER BY checkedAt,validationId";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            try (ResultSet r = p.executeQuery()) {
                List<RequestValidationRecord> result = new ArrayList<>();
                while (r.next()) result.add(mapValidationRecord(r));
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw failure("find request validation records", e);
        }
    }

    private static RequestStatus readCurrentStatusForUpdate(Connection c, int requestId) throws SQLException {
        String sql = "SELECT status FROM Requests WITH (UPDLOCK,HOLDLOCK,ROWLOCK) WHERE requestId=?";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, requestId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Request " + requestId + " does not exist");
                String value = r.getString("status");
                if (value == null) throw new SQLException("Requests.status is NULL for request " + requestId);
                RequestStatus status;
                try {
                    status = RequestStatus.valueOf(value);
                } catch (IllegalArgumentException e) {
                    throw new SQLException("Request " + requestId
                            + " has an unexpected current status: " + value, e);
                }
                if (r.next()) throw new SQLException("Request " + requestId + " returned multiple rows");
                return status;
            }
        }
    }

    private static void updateRequestStatus(Connection c, int requestId, RequestStatus status,
                                            Integer reviewedByAdminId, String decisionNotes,
                                            LocalDateTime reviewedAt) throws SQLException {
        String sql = "UPDATE Requests SET status=?,reviewedByAdminId=?,decisionNotes=?,reviewedAt=? "
                + "WHERE requestId=?";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, status.name());
            nullableInt(p, 2, reviewedByAdminId);
            nullableString(p, 3, decisionNotes);
            nullableDateTime(p, 4, reviewedAt);
            p.setInt(5, requestId);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Request " + requestId + " was not updated exactly once");
            }
        }
    }

    private static int insertStatusHistory(Connection c, RequestStatusHistory history)
            throws SQLException {
        String sql = "INSERT INTO RequestStatusHistory "
                + "(requestId,oldStatus,newStatus,changedByUserId,changedAt,notes) "
                + "VALUES (?,?,?,?,?,?)";
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bindStatusHistory(p, history);
            requireOneInsert(p, "RequestStatusHistory");
            return generatedId(p, "historyId");
        }
    }

    private static void bindStatusHistory(PreparedStatement p, RequestStatusHistory history)
            throws SQLException {
        p.setInt(1, history.requestId());
        nullableString(p, 2, history.oldStatus() == null ? null : history.oldStatus().name());
        p.setString(3, history.newStatus().name());
        p.setInt(4, history.changedByUserId());
        p.setObject(5, history.changedAt());
        nullableString(p, 6, history.notes());
    }

    private static RequestStatusHistory mapStatusHistory(ResultSet r) throws SQLException {
        int historyId = requiredInt(r, "historyId");
        int requestId = requiredInt(r, "requestId");
        RequestStatus oldStatus = parseRequestStatus(r.getString("oldStatus"), true,
                "RequestStatusHistory.oldStatus", historyId);
        RequestStatus newStatus = parseRequestStatus(r.getString("newStatus"), false,
                "RequestStatusHistory.newStatus", historyId);
        int changedByUserId = requiredInt(r, "changedByUserId");
        LocalDateTime changedAt = requiredDateTime(r, "changedAt", "RequestStatusHistory", historyId);
        try {
            return new RequestStatusHistory(historyId, requestId, oldStatus, newStatus,
                    changedByUserId, changedAt, r.getString("notes"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Invalid RequestStatusHistory row " + historyId, e);
        }
    }

    private static RequestValidationRecord mapValidationRecord(ResultSet r) throws SQLException {
        int validationId = requiredInt(r, "validationId");
        int requestId = requiredInt(r, "requestId");
        String stageValue = r.getString("validationStage");
        String resultValue = r.getString("validationResult");
        ValidationStage stage;
        ValidationResult result;
        try {
            stage = ValidationStage.valueOf(stageValue);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Validation record " + validationId
                    + " has unknown validationStage: " + stageValue, e);
        }
        try {
            result = ValidationResult.valueOf(resultValue);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Validation record " + validationId
                    + " has unknown validationResult: " + resultValue, e);
        }
        String details = r.getString("details");
        LocalDateTime checkedAt = requiredDateTime(r, "checkedAt", "RequestValidationRecords", validationId);
        int validatorIdValue = r.getInt("validatedByUserId");
        Integer validatedByUserId = r.wasNull() ? null : validatorIdValue;
        try {
            return new RequestValidationRecord(validationId, requestId, stage, result,
                    details, checkedAt, validatedByUserId);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Invalid RequestValidationRecords row " + validationId, e);
        }
    }

    private static RequestStatus parseRequestStatus(String value, boolean nullable,
                                                   String column, int historyId)
            throws SQLException {
        if (value == null && nullable) return null;
        try {
            return RequestStatus.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new SQLException("Request status history " + historyId + " has unknown "
                    + column + " value: " + value, e);
        }
    }

    private static int requiredInt(ResultSet r, String column) throws SQLException {
        int value = r.getInt(column);
        if (r.wasNull()) throw new SQLException(column + " is NULL");
        return value;
    }

    private static LocalDateTime requiredDateTime(ResultSet r, String column,
                                                  String table, int id) throws SQLException {
        LocalDateTime value = r.getObject(column, LocalDateTime.class);
        if (value == null) throw new SQLException(table + "." + column + " is NULL for row " + id);
        return value;
    }

    private static void requireOneInsert(PreparedStatement p, String table) throws SQLException {
        if (p.executeUpdate() != 1) throw new SQLException(table + " insert did not create exactly one row");
    }

    private static int generatedId(PreparedStatement p, String column) throws SQLException {
        try (ResultSet keys = p.getGeneratedKeys()) {
            if (!keys.next()) throw new SQLException("Database did not return generated " + column);
            int id = keys.getInt(1);
            if (keys.wasNull()) throw new SQLException("Database returned null " + column);
            return id;
        }
    }
    private static void nullableDateTime(PreparedStatement p, int index, LocalDateTime value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.TIMESTAMP);
        else p.setObject(index, value);
    }

    private static void beginTransaction(Connection c) throws SQLException {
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
}
