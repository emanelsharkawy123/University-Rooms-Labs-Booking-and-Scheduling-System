package com.unical.model;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class SchedulingConfiguration {
    private final Integer configurationId;
    private final boolean isActive;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;
    private final List<ConfiguredStudyDay> studyDays;
    private final List<ConfiguredStartTime> startTimes;

    public SchedulingConfiguration(Integer configurationId, boolean isActive,
                                   LocalDateTime createdAt, LocalDateTime updatedAt,
                                   List<ConfiguredStudyDay> studyDays,
                                   List<ConfiguredStartTime> startTimes) {
        this.configurationId = configurationId;
        this.isActive = isActive;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.studyDays = List.copyOf(Objects.requireNonNull(studyDays, "studyDays"));
        this.startTimes = List.copyOf(Objects.requireNonNull(startTimes, "startTimes"));

        Set<DayOfWeek> configuredDays = new HashSet<>();
        for (ConfiguredStudyDay studyDay : this.studyDays) {
            requireConfigurationId(studyDay.configurationId(), "studyDays");
            if (!configuredDays.add(studyDay.day())) {
                throw new IllegalArgumentException("studyDays must not contain duplicate days");
            }
        }

        Set<LocalTime> configuredStartTimes = new HashSet<>();
        for (ConfiguredStartTime startTime : this.startTimes) {
            requireConfigurationId(startTime.configurationId(), "startTimes");
            if (!configuredStartTimes.add(startTime.startTime())) {
                throw new IllegalArgumentException("startTimes must not contain duplicate times");
            }
        }
    }

    public Integer configurationId() { return configurationId; }
    public boolean isActive() { return isActive; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }
    public List<ConfiguredStudyDay> studyDays() { return studyDays; }
    public List<ConfiguredStartTime> startTimes() { return startTimes; }

    private void requireConfigurationId(Integer childConfigurationId, String collectionName) {
        if (!Objects.equals(configurationId, childConfigurationId)) {
            throw new IllegalArgumentException(collectionName
                    + " must contain records for this configurationId");
        }
    }
}
