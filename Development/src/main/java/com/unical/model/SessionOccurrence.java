package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

public record SessionOccurrence(Integer occurrenceId, Integer sessionId, LocalDate occurrenceDate,
                                LocalTime startTime, OccurrenceStatus status,
                                LocalDateTime createdAt) {
    public SessionOccurrence {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(occurrenceDate, "occurrenceDate");
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
