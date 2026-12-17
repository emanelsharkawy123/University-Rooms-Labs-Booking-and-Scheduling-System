package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public final class SessionModificationRequest extends SessionRequest {
    private final LocalDate proposedDate;
    private final DayOfWeek proposedDayOfWeek;
    private final LocalTime proposedStartTime;

    public SessionModificationRequest(Integer requestId, Instructor submittedBy,
                                      LocalDateTime submittedAt, String reason,
                                      ChangeScope changeScope, LocalDate effectiveFromDate,
                                      LocalDate proposedDate, DayOfWeek proposedDayOfWeek,
                                      LocalTime proposedStartTime) {
        this(requestId, submittedBy, submittedAt, reason, changeScope, effectiveFromDate,
                proposedDate, proposedDayOfWeek, proposedStartTime, null, null);
    }

    public SessionModificationRequest(Integer requestId, Instructor submittedBy,
                                      LocalDateTime submittedAt, String reason,
                                      ChangeScope changeScope, LocalDate effectiveFromDate,
                                      LocalDate proposedDate, DayOfWeek proposedDayOfWeek,
                                      LocalTime proposedStartTime, Integer sessionId,
                                      Integer occurrenceId) {
        super(requestId, submittedBy, submittedAt, reason,
                SessionRequestType.SessionModification, changeScope, effectiveFromDate,
                null, occurrenceId, sessionId);
        if (occurrenceId != null && sessionId == null) {
            throw new IllegalArgumentException(
                    "An occurrence-specific request must reference its session");
        }
        if (proposedDate == null && proposedDayOfWeek == null && proposedStartTime == null) {
            throw new IllegalArgumentException(
                    "At least one proposed date, day, or start time must be provided");
        }
        this.proposedDate = proposedDate;
        this.proposedDayOfWeek = proposedDayOfWeek;
        this.proposedStartTime = proposedStartTime;
    }

    /** Restores persisted state without applying normal-construction scope/date rules. */
    public static SessionModificationRequest restore(
            Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
            RequestStatus status, Admin reviewedBy, String decisionNotes,
            LocalDateTime reviewedAt, String reason,
            Integer sessionId, Integer occurrenceId, Integer proposedResourceId,
            SessionRequestType requestType, ChangeScope changeScope,
            LocalDate effectiveFromDate, LocalDate proposedDate,
            DayOfWeek proposedDayOfWeek, LocalTime proposedStartTime) {
        requirePersistedType(requestType, SessionRequestType.SessionModification);
        if (proposedDate == null && proposedDayOfWeek == null && proposedStartTime == null) {
            throw new IllegalArgumentException(
                    "At least one proposed date, day, or start time must be provided");
        }
        Request.PersistedState state = Request.restore(requestId, submittedBy, submittedAt,
                status, reviewedBy, decisionNotes, reviewedAt, reason);
        return new SessionModificationRequest(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId,
                proposedDate, proposedDayOfWeek, proposedStartTime);
    }

    private SessionModificationRequest(Request.PersistedState state,
                                      SessionRequestType requestType, ChangeScope changeScope,
                                      LocalDate effectiveFromDate, Integer proposedResourceId,
                                      Integer occurrenceId, Integer sessionId,
                                      LocalDate proposedDate, DayOfWeek proposedDayOfWeek,
                                      LocalTime proposedStartTime) {
        super(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId);
        this.proposedDate = proposedDate;
        this.proposedDayOfWeek = proposedDayOfWeek;
        this.proposedStartTime = proposedStartTime;
    }

    public LocalDate proposedDate() { return proposedDate; }
    public DayOfWeek proposedDayOfWeek() { return proposedDayOfWeek; }
    public LocalTime proposedStartTime() { return proposedStartTime; }
}
