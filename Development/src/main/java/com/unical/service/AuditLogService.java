package com.unical.service;

import com.unical.model.Admin;
import com.unical.model.AuditLog;
import com.unical.model.User;
import com.unical.repository.AuditLogRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Read-only, role-scoped access to immutable audit history. */
public final class AuditLogService {
    private final AuditLogRepository auditLogs;
    private final AuthorizationService authorization;

    public AuditLogService(AuditLogRepository auditLogs, AuthorizationService authorization) {
        this.auditLogs = Objects.requireNonNull(auditLogs, "auditLogs");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
    }

    public List<AuditLog> findAccessibleForCurrentUser() {
        User actor = currentActor();
        return actor instanceof Admin ? auditLogs.findAll() : auditLogs.findByUserId(actor.userId());
    }

    /** Non-Admin users receive an empty result for another user's audit row. */
    public Optional<AuditLog> findAccessibleById(int auditLogId) {
        User actor = currentActor();
        Optional<AuditLog> result = auditLogs.findById(auditLogId);
        if (actor instanceof Admin) return result;
        return result.filter(entry -> Objects.equals(entry.userId(), actor.userId()));
    }

    private User currentActor() {
        User actor = authorization.requireOwnPermittedData();
        if (actor.userId() == null) throw new IllegalStateException("Authenticated user has no persisted ID");
        return actor;
    }
}
