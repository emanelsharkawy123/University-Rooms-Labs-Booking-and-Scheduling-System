package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Set;

public final class ResourceChangeRequest extends SessionRequest {
    /**
     * Creates an unscoped legacy Resource Change request solely for backward compatibility.
     * New code must use a scoped constructor.
     */
    @Deprecated
    public ResourceChangeRequest(Integer requestId, Instructor submittedBy,
                                 LocalDateTime submittedAt, String reason,
                                 Integer proposedResourceId) {
        super(requestId, submittedBy, submittedAt, reason,
                SessionRequestType.ResourceChange, null, null, proposedResourceId);
    }

    /** Creates a single-occurrence request; OneOccurrence is the default scope. */
    public ResourceChangeRequest(Integer requestId, Instructor submittedBy,
                                 LocalDateTime submittedAt, String reason,
                                 Integer sessionId, Integer occurrenceId,
                                 Integer proposedResourceId) {
        this(requestId, submittedBy, submittedAt, reason, sessionId, occurrenceId,
                proposedResourceId, ChangeScope.OneOccurrence, null, Set.of());
    }

    /** Creates a scoped Resource Change request with all scope-specific data explicit. */
    public ResourceChangeRequest(Integer requestId, Instructor submittedBy,
                                 LocalDateTime submittedAt, String reason,
                                 Integer sessionId, Integer occurrenceId,
                                 Integer proposedResourceId, ChangeScope changeScope,
                                 LocalDate effectiveFromDate,
                                 Collection<Integer> selectedOccurrenceIds) {
        super(requestId, submittedBy, submittedAt, reason,
                SessionRequestType.ResourceChange, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId, selectedOccurrenceIds);
    }

    /** Restores this subtype with the exact persisted parent and shared SessionRequest state. */
    public static ResourceChangeRequest restore(
            Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
            RequestStatus status, Admin reviewedBy, String decisionNotes,
            LocalDateTime reviewedAt, String reason,
            Integer sessionId, Integer occurrenceId, Integer proposedResourceId,
            SessionRequestType requestType, ChangeScope changeScope,
            LocalDate effectiveFromDate) {
        return restore(requestId, submittedBy, submittedAt, status, reviewedBy,
                decisionNotes, reviewedAt, reason, sessionId, occurrenceId,
                proposedResourceId, requestType, changeScope, effectiveFromDate, Set.of());
    }

    /** Restores a persisted request including its selected occurrence IDs. */
    public static ResourceChangeRequest restore(
            Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
            RequestStatus status, Admin reviewedBy, String decisionNotes,
            LocalDateTime reviewedAt, String reason,
            Integer sessionId, Integer occurrenceId, Integer proposedResourceId,
            SessionRequestType requestType, ChangeScope changeScope,
            LocalDate effectiveFromDate, Collection<Integer> selectedOccurrenceIds) {
        requirePersistedType(requestType, SessionRequestType.ResourceChange);
        Set<Integer> ids = immutableIds(selectedOccurrenceIds);
        if (changeScope != null) {
            validateResourceChange(changeScope, effectiveFromDate, occurrenceId,
                    sessionId, proposedResourceId, ids);
        } else if (!ids.isEmpty()) {
            throw new IllegalArgumentException("Selected occurrence IDs require SelectedOccurrences scope");
        }
        Request.PersistedState state = Request.restore(requestId, submittedBy, submittedAt,
                status, reviewedBy, decisionNotes, reviewedAt, reason);
        return new ResourceChangeRequest(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId, ids);
    }

    private ResourceChangeRequest(Request.PersistedState state, SessionRequestType requestType,
                                  ChangeScope changeScope, LocalDate effectiveFromDate,
                                  Integer proposedResourceId, Integer occurrenceId,
                                  Integer sessionId) {
        super(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId);
    }

    private ResourceChangeRequest(Request.PersistedState state, SessionRequestType requestType,
                                  ChangeScope changeScope, LocalDate effectiveFromDate,
                                  Integer proposedResourceId, Integer occurrenceId,
                                  Integer sessionId, Set<Integer> selectedOccurrenceIds) {
        super(state, requestType, changeScope, effectiveFromDate,
                proposedResourceId, occurrenceId, sessionId, selectedOccurrenceIds);
    }
}
