package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record RequestStatusHistory(Integer historyId, Integer requestId, RequestStatus oldStatus,
                                   RequestStatus newStatus, Integer changedByUserId,
                                   LocalDateTime changedAt, String notes) {
    public RequestStatusHistory {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(newStatus, "newStatus");
        Objects.requireNonNull(changedByUserId, "changedByUserId");
        Objects.requireNonNull(changedAt, "changedAt");
    }
}
