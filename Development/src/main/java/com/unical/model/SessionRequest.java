package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Objects;

/** Base model for requests that affect academic sessions. */
public abstract class SessionRequest extends Request {
    private final SessionRequestType requestType;
    private final ChangeScope changeScope;
    private final LocalDate effectiveFromDate;
    private final Integer proposedResourceId;
    private final Integer occurrenceId;
    private final Integer sessionId;
    private final Set<Integer> selectedOccurrenceIds;

    protected SessionRequest(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
                             String reason, SessionRequestType requestType, ChangeScope changeScope,
                             LocalDate effectiveFromDate) {
        this(requestId, submittedBy, submittedAt, reason, requestType, changeScope,
                effectiveFromDate, null, null, null, Set.of());
    }

    protected SessionRequest(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
                             String reason, SessionRequestType requestType, ChangeScope changeScope,
                             LocalDate effectiveFromDate, Integer proposedResourceId) {
        this(requestId, submittedBy, submittedAt, reason, requestType, changeScope,
                effectiveFromDate, proposedResourceId, null, null, Set.of());
    }

    protected SessionRequest(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
                             String reason, SessionRequestType requestType, ChangeScope changeScope,
                             LocalDate effectiveFromDate, Integer proposedResourceId,
                             Integer occurrenceId) {
        this(requestId, submittedBy, submittedAt, reason, requestType, changeScope,
                effectiveFromDate, proposedResourceId, occurrenceId, null, Set.of());
    }

    protected SessionRequest(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
                             String reason, SessionRequestType requestType, ChangeScope changeScope,
                             LocalDate effectiveFromDate, Integer proposedResourceId,
                             Integer occurrenceId, Integer sessionId) {
        this(requestId, submittedBy, submittedAt, reason, requestType, changeScope,
                effectiveFromDate, proposedResourceId, occurrenceId, sessionId, Set.of());
    }

    protected SessionRequest(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
                             String reason, SessionRequestType requestType, ChangeScope changeScope,
                             LocalDate effectiveFromDate, Integer proposedResourceId,
                             Integer occurrenceId, Integer sessionId,
                             Collection<Integer> selectedOccurrenceIds) {
        super(requestId, submittedBy, submittedAt, reason);
        this.requestType = Objects.requireNonNull(requestType, "requestType");
        this.changeScope = changeScope;
        this.effectiveFromDate = effectiveFromDate;
        this.proposedResourceId = proposedResourceId;
        this.occurrenceId = occurrenceId;
        this.sessionId = sessionId;
        this.selectedOccurrenceIds = immutableIds(selectedOccurrenceIds);

        if (requestType == SessionRequestType.SessionModification) {
            if (changeScope == null) {
                throw new IllegalArgumentException("Session modification requests must specify a changeScope");
            }
            if (changeScope == ChangeScope.RemainingOccurrencesFromDate && effectiveFromDate == null) {
                throw new IllegalArgumentException("Remaining-occurrence changes must specify an effectiveFromDate");
            }
            if (changeScope == ChangeScope.OneOccurrence && effectiveFromDate != null) {
                throw new IllegalArgumentException("One-occurrence changes must not specify an effectiveFromDate");
            }
            if (changeScope == ChangeScope.SelectedOccurrences || !this.selectedOccurrenceIds.isEmpty()) {
                throw new IllegalArgumentException("Session modifications do not support selected occurrences");
            }
        } else if (requestType == SessionRequestType.ResourceChange) {
            // The all-null scope/target tuple is retained only for the deprecated legacy constructor.
            if (changeScope == null && occurrenceId == null && sessionId == null
                    && effectiveFromDate == null && this.selectedOccurrenceIds.isEmpty()) {
                return;
            }
            validateResourceChange(changeScope, effectiveFromDate, occurrenceId,
                    sessionId, proposedResourceId, this.selectedOccurrenceIds);
        } else if (changeScope != null || effectiveFromDate != null
                || !this.selectedOccurrenceIds.isEmpty()) {
            throw new IllegalArgumentException("Change scope and effective date apply only to session modifications");
        }
    }

    /** Restores persisted request state while enforcing SessionRequests SQL checks only. */
    protected SessionRequest(Request.PersistedState state, SessionRequestType requestType,
                             ChangeScope changeScope, LocalDate effectiveFromDate,
                             Integer proposedResourceId, Integer occurrenceId, Integer sessionId) {
        this(state, requestType, changeScope, effectiveFromDate, proposedResourceId,
                occurrenceId, sessionId, Set.of());
    }

    /** Restores persisted request state, including a resource-change occurrence selection. */
    protected SessionRequest(Request.PersistedState state, SessionRequestType requestType,
                             ChangeScope changeScope, LocalDate effectiveFromDate,
                             Integer proposedResourceId, Integer occurrenceId, Integer sessionId,
                             Collection<Integer> selectedOccurrenceIds) {
        super(state);
        this.requestType = Objects.requireNonNull(requestType, "requestType");
        this.changeScope = changeScope;
        this.effectiveFromDate = effectiveFromDate;
        this.proposedResourceId = proposedResourceId;
        this.occurrenceId = occurrenceId;
        this.sessionId = sessionId;
        this.selectedOccurrenceIds = immutableIds(selectedOccurrenceIds);

        if (occurrenceId != null && sessionId == null) {
            throw new IllegalArgumentException(
                    "An occurrence-specific request must reference its session");
        }
    }

    protected static Set<Integer> immutableIds(Collection<Integer> ids) {
        Objects.requireNonNull(ids, "selectedOccurrenceIds");
        LinkedHashSet<Integer> copy = new LinkedHashSet<>();
        for (Integer id : ids) {
            if (id == null || id <= 0) {
                throw new IllegalArgumentException("Occurrence IDs must be positive and non-null");
            }
            if (!copy.add(id)) {
                throw new IllegalArgumentException("Selected occurrence IDs must not contain duplicates");
            }
        }
        return Collections.unmodifiableSet(copy);
    }

    protected static void validateResourceChange(ChangeScope scope, LocalDate effectiveFromDate,
                                                 Integer occurrenceId, Integer sessionId,
                                                 Integer proposedResourceId, Set<Integer> selectedIds) {
        if (scope == null) throw new IllegalArgumentException("Resource changes must specify a scope");
        if (sessionId == null || sessionId <= 0) {
            throw new IllegalArgumentException("Resource changes require a positive target session ID");
        }
        if (proposedResourceId == null || proposedResourceId <= 0) {
            throw new IllegalArgumentException("Resource changes require a positive proposed resource ID");
        }
        switch (scope) {
            case OneOccurrence -> {
                if (occurrenceId == null || occurrenceId <= 0) {
                    throw new IllegalArgumentException("One-occurrence changes require a positive occurrence ID");
                }
                if (effectiveFromDate != null || !selectedIds.isEmpty()) {
                    throw new IllegalArgumentException("One-occurrence changes cannot include a date or selected set");
                }
            }
            case RemainingOccurrencesFromDate -> {
                if (occurrenceId != null || effectiveFromDate == null || !selectedIds.isEmpty()) {
                    throw new IllegalArgumentException("Remaining-occurrence changes require only a session and effective date");
                }
            }
            case SelectedOccurrences -> {
                if (occurrenceId != null || effectiveFromDate != null || selectedIds.isEmpty()) {
                    throw new IllegalArgumentException("Selected-occurrence changes require a non-empty selected set only");
                }
            }
        }
    }

    protected static void requirePersistedType(SessionRequestType actual,
                                               SessionRequestType expected) {
        if (actual != expected) {
            throw new IllegalArgumentException("Request type " + actual
                    + " cannot be restored as " + expected);
        }
    }

    public SessionRequestType requestType() { return requestType; }
    public ChangeScope changeScope() { return changeScope; }
    public LocalDate effectiveFromDate() { return effectiveFromDate; }
    public Integer proposedResourceId() { return proposedResourceId; }
    public Integer occurrenceId() { return occurrenceId; }
    public Integer sessionId() { return sessionId; }
    public Set<Integer> selectedOccurrenceIds() { return selectedOccurrenceIds; }
}
