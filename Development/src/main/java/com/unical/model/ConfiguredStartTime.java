package com.unical.model;

import java.time.LocalTime;
import java.util.Objects;

public record ConfiguredStartTime(Integer startTimeId, Integer configurationId, LocalTime startTime) {
    public ConfiguredStartTime {
        Objects.requireNonNull(configurationId, "configurationId");
        Objects.requireNonNull(startTime, "startTime");
    }
}
