package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record SessionChangeHistory(Integer changeHistoryId, Integer sessionId,
                                   Integer occurrenceId, Integer requestId,
                                   Integer changedByAdminId, String changeType,
                                   ChangeScope changeScope, String previousValues,
                                   String newValues, LocalDateTime changedAt) {
    public SessionChangeHistory {
        if (sessionId == null && occurrenceId == null) {
            throw new IllegalArgumentException("sessionId or occurrenceId must be provided");
        }
        Objects.requireNonNull(changedByAdminId, "changedByAdminId");
        Objects.requireNonNull(changeType, "changeType");
        Objects.requireNonNull(changeScope, "changeScope");
        Objects.requireNonNull(changedAt, "changedAt");
    }
}
