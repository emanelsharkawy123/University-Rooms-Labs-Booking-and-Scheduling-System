package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

public record WeeklyAvailability(Integer availabilityId, int instructorId, LocalDateTime submittedAt,
                                 LocalDate effectiveFrom, LocalDate effectiveTo, boolean current,
                                 List<AvailabilitySlot> slots) {
    public WeeklyAvailability {
        Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        if (effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) {
            throw new IllegalArgumentException("effectiveTo must be on or after effectiveFrom");
        }
        slots = slots == null ? List.of() : List.copyOf(slots);
    }
}
