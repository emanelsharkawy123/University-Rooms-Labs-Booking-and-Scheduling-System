package com.unical.util;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Objects;

/** Shared parsing and SQL Server TIME(7) normalization for configured start times. */
public final class SchedulingConfigurationTime {
    private static final DateTimeFormatter INPUT_FORMAT = DateTimeFormatter.ISO_LOCAL_TIME
            .withResolverStyle(ResolverStyle.STRICT);

    private SchedulingConfigurationTime() { }

    public static LocalTime parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Enter a start time in 24-hour HH:mm or HH:mm:ss format");
        }
        try {
            return normalize(LocalTime.parse(value.trim(), INPUT_FORMAT));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Enter a valid 24-hour start time", e);
        }
    }

    /** Rounds to SQL Server TIME(7)'s 100 ns precision, including carry over midnight. */
    public static LocalTime normalize(LocalTime time) {
        Objects.requireNonNull(time, "startTime");
        int roundedNanos = ((time.getNano() + 50) / 100) * 100;
        return roundedNanos == 1_000_000_000
                ? time.withNano(0).plusSeconds(1)
                : time.withNano(roundedNanos);
    }
}
