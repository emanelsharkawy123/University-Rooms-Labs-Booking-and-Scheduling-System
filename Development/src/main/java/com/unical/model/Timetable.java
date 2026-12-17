package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

/** One version of a semester timetable. */
public final class Timetable {
    private final Integer timetableId;
    private final Semester semester;
    private final Admin createdBy;
    private final int versionNumber;
    private final LocalDateTime createdAt;
    private TimetableStatus status;
    private LocalDateTime publishedAt;

    public Timetable(Integer timetableId, Semester semester, Admin createdBy,
                     int versionNumber, LocalDateTime createdAt) {
        this.timetableId = timetableId;
        this.semester = Objects.requireNonNull(semester, "semester");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        if (versionNumber <= 0) {
            throw new IllegalArgumentException("versionNumber must be positive");
        }
        this.versionNumber = versionNumber;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.status = TimetableStatus.Draft;
    }

    /** Restores persisted state; use lifecycle methods for normal status transitions. */
    public static Timetable restore(Integer timetableId, Semester semester, Admin createdBy,
                                    int versionNumber, LocalDateTime createdAt,
                                    TimetableStatus status, LocalDateTime publishedAt) {
        return new Timetable(timetableId, semester, createdBy, versionNumber,
                createdAt, status, publishedAt);
    }

    private Timetable(Integer timetableId, Semester semester, Admin createdBy,
                      int versionNumber, LocalDateTime createdAt,
                      TimetableStatus status, LocalDateTime publishedAt) {
        this.timetableId = timetableId;
        this.semester = Objects.requireNonNull(semester, "semester");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        if (versionNumber <= 0) {
            throw new IllegalArgumentException("versionNumber must be positive");
        }
        this.versionNumber = versionNumber;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.status = Objects.requireNonNull(status, "status");
        this.publishedAt = publishedAt;
    }

    public Integer timetableId() { return timetableId; }
    public Semester semester() { return semester; }
    public Admin createdBy() { return createdBy; }
    public int versionNumber() { return versionNumber; }
    public TimetableStatus status() { return status; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime publishedAt() { return publishedAt; }

    public Timetable publish(LocalDateTime publishedAt) {
        requireStatus(TimetableStatus.Draft);
        LocalDateTime publicationTime = Objects.requireNonNull(publishedAt, "publishedAt");
        this.publishedAt = publicationTime;
        this.status = TimetableStatus.Published;
        return this;
    }

    public Timetable archive() {
        requireStatus(TimetableStatus.Published);
        this.status = TimetableStatus.Archived;
        return this;
    }

    private void requireStatus(TimetableStatus expectedStatus) {
        if (status != expectedStatus) {
            throw new IllegalStateException("Cannot transition timetable from " + status
                    + " using an operation that requires " + expectedStatus);
        }
    }
}
