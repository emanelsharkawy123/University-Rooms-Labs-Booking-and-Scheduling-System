package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record MaintenancePeriod(Integer maintenanceId, Integer resourceId,
                               LocalDateTime startDateTime, LocalDateTime endDateTime,
                               String description, Integer createdByAdminId,
                               LocalDateTime createdAt) {
    public MaintenancePeriod {
        Objects.requireNonNull(resourceId, "resourceId");
        Objects.requireNonNull(startDateTime, "startDateTime");
        Objects.requireNonNull(endDateTime, "endDateTime");
        Objects.requireNonNull(createdByAdminId, "createdByAdminId");
        Objects.requireNonNull(createdAt, "createdAt");
        if (!endDateTime.isAfter(startDateTime)) {
            throw new IllegalArgumentException("endDateTime must be after startDateTime");
        }
    }
}
