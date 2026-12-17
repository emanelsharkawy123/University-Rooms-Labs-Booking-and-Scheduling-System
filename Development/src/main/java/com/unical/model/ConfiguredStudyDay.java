package com.unical.model;

import java.util.Objects;

public record ConfiguredStudyDay(Integer studyDayId, Integer configurationId, DayOfWeek day) {
    public ConfiguredStudyDay {
        Objects.requireNonNull(configurationId, "configurationId");
        Objects.requireNonNull(day, "day");
    }
}
