package com.unical.model;

import java.time.LocalTime;
import java.util.Objects;

public record ProposedAvailabilitySlot(Integer proposedSlotId, DayOfWeek day,
                                       LocalTime startTime, LocalTime endTime) {
    public ProposedAvailabilitySlot {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(endTime, "endTime");
        if (!startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Proposed slot endTime must be after startTime");
        }
    }
}
