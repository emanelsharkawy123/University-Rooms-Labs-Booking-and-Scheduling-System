package com.unical.model;

import java.time.LocalTime;
import java.util.Objects;

public record AvailabilitySlot(Integer slotId, DayOfWeek day, LocalTime startTime, LocalTime endTime) {
    public AvailabilitySlot {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(endTime, "endTime");
        if (!startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Availability slot endTime must be after startTime");
        }
    }
}
