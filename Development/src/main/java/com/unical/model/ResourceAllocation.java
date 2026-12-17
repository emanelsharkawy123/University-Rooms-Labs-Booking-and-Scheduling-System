package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record ResourceAllocation(Integer allocationId, Integer occurrenceId, Integer resourceId,
                                 LocalDateTime allocatedAt, LocalDateTime releasedAt,
                                 AllocationStatus status) {
    public ResourceAllocation {
        Objects.requireNonNull(occurrenceId, "occurrenceId");
        Objects.requireNonNull(resourceId, "resourceId");
        Objects.requireNonNull(allocatedAt, "allocatedAt");
        Objects.requireNonNull(status, "status");

        if (status == AllocationStatus.Active && releasedAt != null) {
            throw new IllegalArgumentException("An active allocation must not have a releasedAt");
        }
        if (status == AllocationStatus.Released && releasedAt == null) {
            throw new IllegalArgumentException("A released allocation must have a releasedAt");
        }
    }
}
