package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record AuditLog(Integer auditLogId, Integer userId, String action, String entityType,
                       Integer entityId, String previousValues, String newValues,
                       LocalDateTime performedAt) {
    public AuditLog {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(entityType, "entityType");
        Objects.requireNonNull(performedAt, "performedAt");
    }
}
