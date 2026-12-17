package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

public final class AdditionalSessionRequest extends SessionRequest {
    private final Integer assignmentGroupId;
    private final LocalDate proposedDate;
    private final LocalTime proposedStartTime;

    public AdditionalSessionRequest(Integer requestId, Instructor submittedBy,
                                    LocalDateTime submittedAt, String reason,
                                    Integer assignmentGroupId, LocalDate proposedDate,
                                    LocalTime proposedStartTime) {
        this(requestId, submittedBy, submittedAt, reason, assignmentGroupId,
                proposedDate, proposedStartTime, null);
    }

    public AdditionalSessionRequest(Integer requestId, Instructor submittedBy,
                                    LocalDateTime submittedAt, String reason,
                                    Integer assignmentGroupId, LocalDate proposedDate,
                                    LocalTime proposedStartTime, Integer proposedResourceId) {
        super(requestId, submittedBy, submittedAt, reason,
                SessionRequestType.AdditionalSession, null, null, proposedResourceId);
        this.assignmentGroupId = Objects.requireNonNull(assignmentGroupId, "assignmentGroupId");
        this.proposedDate = Objects.requireNonNull(proposedDate, "proposedDate");
        this.proposedStartTime = Objects.requireNonNull(proposedStartTime, "proposedStartTime");
        if (proposedResourceId == null || proposedResourceId <= 0) {
            throw new IllegalArgumentException("An Additional Session requires a positive selected resource ID");
        }
    }

    /** Restores this subtype with the exact persisted parent and shared SessionRequest state. */
    public static AdditionalSessionRequest restore(
            Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
            RequestStatus status, Admin reviewedBy, String decisionNotes,
            LocalDateTime reviewedAt, String reason,
            Integer sessionId, Integer occurrenceId, Integer proposedResourceId,
            SessionRequestType requestType, ChangeScope changeScope,
            LocalDate effectiveFromDate, Integer assignmentGroupId,
            LocalDate proposedDate, LocalTime proposedStartTime) {
        requirePersistedType(requestType, SessionRequestType.AdditionalSession);
        Request.PersistedState state = Request.restore(requestId, submittedBy, submittedAt,
                status, reviewedBy, decisionNotes, reviewedAt, reason);
        return new AdditionalSessionRequest(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId,
                assignmentGroupId, proposedDate, proposedStartTime);
    }

    private AdditionalSessionRequest(Request.PersistedState state,
                                     SessionRequestType requestType, ChangeScope changeScope,
                                     LocalDate effectiveFromDate, Integer proposedResourceId,
                                     Integer occurrenceId, Integer sessionId,
                                     Integer assignmentGroupId, LocalDate proposedDate,
                                     LocalTime proposedStartTime) {
        super(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId);
        this.assignmentGroupId = Objects.requireNonNull(assignmentGroupId, "assignmentGroupId");
        this.proposedDate = Objects.requireNonNull(proposedDate, "proposedDate");
        this.proposedStartTime = Objects.requireNonNull(proposedStartTime, "proposedStartTime");
    }

    public Integer assignmentGroupId() { return assignmentGroupId; }
    public LocalDate proposedDate() { return proposedDate; }
    public LocalTime proposedStartTime() { return proposedStartTime; }
}
