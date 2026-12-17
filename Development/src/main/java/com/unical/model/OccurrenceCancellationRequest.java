package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

public final class OccurrenceCancellationRequest extends SessionRequest {
    public OccurrenceCancellationRequest(Integer requestId, Instructor submittedBy,
                                         LocalDateTime submittedAt, String reason,
                                         Integer occurrenceId) {
        this(requestId, submittedBy, submittedAt, reason, null, occurrenceId);
    }

    public OccurrenceCancellationRequest(Integer requestId, Instructor submittedBy,
                                         LocalDateTime submittedAt, String reason,
                                         Integer sessionId, Integer occurrenceId) {
        super(requestId, submittedBy, submittedAt, reason,
                SessionRequestType.OccurrenceCancellation, null, null,
                null, occurrenceId, sessionId);
        if (occurrenceId != null && sessionId == null) {
            throw new IllegalArgumentException(
                    "An occurrence-specific request must reference its session");
        }
    }

    /** Restores this subtype with the exact persisted parent and shared SessionRequest state. */
    public static OccurrenceCancellationRequest restore(
            Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
            RequestStatus status, Admin reviewedBy, String decisionNotes,
            LocalDateTime reviewedAt, String reason,
            Integer sessionId, Integer occurrenceId, Integer proposedResourceId,
            SessionRequestType requestType, ChangeScope changeScope,
            LocalDate effectiveFromDate) {
        requirePersistedType(requestType, SessionRequestType.OccurrenceCancellation);
        Request.PersistedState state = Request.restore(requestId, submittedBy, submittedAt,
                status, reviewedBy, decisionNotes, reviewedAt, reason);
        return new OccurrenceCancellationRequest(state, requestType, changeScope,
                effectiveFromDate, proposedResourceId, occurrenceId, sessionId);
    }

    private OccurrenceCancellationRequest(Request.PersistedState state,
                                          SessionRequestType requestType, ChangeScope changeScope,
                                          LocalDate effectiveFromDate, Integer proposedResourceId,
                                          Integer occurrenceId, Integer sessionId) {
        super(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId);
    }
}
