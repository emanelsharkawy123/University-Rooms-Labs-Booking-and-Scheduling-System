package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record OccurrenceInstructorAssignment(Integer occurrenceInstructorId, Integer occurrenceId,
                                             Integer instructorId, boolean isCurrent,
                                             LocalDateTime assignedAt) {
    public OccurrenceInstructorAssignment {
        Objects.requireNonNull(occurrenceId, "occurrenceId");
        Objects.requireNonNull(instructorId, "instructorId");
        Objects.requireNonNull(assignedAt, "assignedAt");
    }
}
