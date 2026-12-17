package com.unical.model;

import java.time.LocalTime;
import java.util.List;

/** Persisted editor values, or an explicitly empty state when there is no active configuration. */
public record SchedulingConfigurationEditorState(boolean configured,
                                                   List<DayOfWeek> studyDays,
                                                   List<LocalTime> startTimes) {
    public SchedulingConfigurationEditorState {
        studyDays = List.copyOf(studyDays);
        startTimes = List.copyOf(startTimes);
    }

    public static SchedulingConfigurationEditorState from(SchedulingConfiguration configuration) {
        if (configuration == null) return new SchedulingConfigurationEditorState(false, List.of(), List.of());
        return new SchedulingConfigurationEditorState(true,
                configuration.studyDays().stream().map(ConfiguredStudyDay::day).toList(),
                configuration.startTimes().stream().map(ConfiguredStartTime::startTime).toList());
    }
}
