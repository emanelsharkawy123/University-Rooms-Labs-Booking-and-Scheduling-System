package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

public final class ReplacementSessionRequest extends SessionRequest {
    private final LocalDate proposedDate;
    private final LocalTime proposedStartTime;
    private final Integer originalOccurrenceId;

    public ReplacementSessionRequest(Integer requestId, Instructor submittedBy,
                                     LocalDateTime submittedAt, String reason,
                                     LocalDate proposedDate, LocalTime proposedStartTime,
                                     Integer originalOccurrenceId) {
        this(requestId, submittedBy, submittedAt, reason, proposedDate, proposedStartTime,
                originalOccurrenceId, null);
    }

    /** Creates a replacement request with the proposed resource persisted in SessionRequests. */
    public ReplacementSessionRequest(Integer requestId, Instructor submittedBy,
                                     LocalDateTime submittedAt, String reason,
                                     LocalDate proposedDate, LocalTime proposedStartTime,
                                     Integer originalOccurrenceId, Integer proposedResourceId) {
        super(requestId, submittedBy, submittedAt, reason,
                SessionRequestType.ReplacementSession, null, null, proposedResourceId, null);
        this.proposedDate = Objects.requireNonNull(proposedDate, "proposedDate");
        this.proposedStartTime = Objects.requireNonNull(proposedStartTime, "proposedStartTime");
        this.originalOccurrenceId = Objects.requireNonNull(originalOccurrenceId, "originalOccurrenceId");
        if (proposedResourceId != null && proposedResourceId <= 0) {
            throw new IllegalArgumentException("proposedResourceId must be positive when supplied");
        }
    }

    /** Restores this subtype with the exact persisted parent and shared SessionRequest state. */
    public static ReplacementSessionRequest restore(
            Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
            RequestStatus status, Admin reviewedBy, String decisionNotes,
            LocalDateTime reviewedAt, String reason,
            Integer sessionId, Integer occurrenceId, Integer proposedResourceId,
            SessionRequestType requestType, ChangeScope changeScope,
            LocalDate effectiveFromDate, LocalDate proposedDate,
            LocalTime proposedStartTime, Integer originalOccurrenceId) {
        requirePersistedType(requestType, SessionRequestType.ReplacementSession);
        Request.PersistedState state = Request.restore(requestId, submittedBy, submittedAt,
                status, reviewedBy, decisionNotes, reviewedAt, reason);
        return new ReplacementSessionRequest(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId,
                proposedDate, proposedStartTime, originalOccurrenceId);
    }

    private ReplacementSessionRequest(Request.PersistedState state,
                                     SessionRequestType requestType, ChangeScope changeScope,
                                     LocalDate effectiveFromDate, Integer proposedResourceId,
                                     Integer occurrenceId, Integer sessionId,
                                     LocalDate proposedDate, LocalTime proposedStartTime,
                                     Integer originalOccurrenceId) {
        super(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId);
        this.proposedDate = Objects.requireNonNull(proposedDate, "proposedDate");
        this.proposedStartTime = Objects.requireNonNull(proposedStartTime, "proposedStartTime");
        this.originalOccurrenceId = Objects.requireNonNull(originalOccurrenceId, "originalOccurrenceId");
    }

    public LocalDate proposedDate() { return proposedDate; }
    public LocalTime proposedStartTime() { return proposedStartTime; }
    public Integer originalOccurrenceId() { return originalOccurrenceId; }
}
