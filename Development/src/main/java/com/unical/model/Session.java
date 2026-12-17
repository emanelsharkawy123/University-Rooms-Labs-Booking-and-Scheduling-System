package com.unical.model;

import java.time.LocalTime;
import java.util.Objects;

public record Session(Integer sessionId, Integer timetableId, Integer assignmentGroupId,
                      RecurrenceType recurrenceType, DayOfWeek dayOfWeek,
                      LocalTime weeklyStartTime) {
    public Session {
        Objects.requireNonNull(timetableId, "timetableId");
        Objects.requireNonNull(assignmentGroupId, "assignmentGroupId");
        Objects.requireNonNull(recurrenceType, "recurrenceType");

        if (recurrenceType == RecurrenceType.Weekly) {
            Objects.requireNonNull(dayOfWeek, "dayOfWeek");
            Objects.requireNonNull(weeklyStartTime, "weeklyStartTime");
        } else if (recurrenceType == RecurrenceType.OneTime
                && (dayOfWeek != null || weeklyStartTime != null)) {
            throw new IllegalArgumentException(
                    "OneTime sessions must not have a dayOfWeek or weeklyStartTime");
        }
    }
}
