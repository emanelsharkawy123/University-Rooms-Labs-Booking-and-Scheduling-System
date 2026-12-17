package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

/** A submitted request and its Admin decision state. */
public abstract class Request {
    private final Integer requestId;
    private final Instructor submittedBy;
    private final LocalDateTime submittedAt;
    private RequestStatus status;
    private final String reason;
    private String decisionNotes;
    private Admin reviewedBy;
    private LocalDateTime reviewedAt;

    protected Request(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt, String reason) {
        this.requestId = requestId;
        this.submittedBy = Objects.requireNonNull(submittedBy, "submittedBy");
        this.submittedAt = Objects.requireNonNull(submittedAt, "submittedAt");
        this.status = RequestStatus.Pending;
        this.reason = reason;
    }

    /** Builds a Request from fields already persisted in the database. */
    protected Request(PersistedState state) {
        PersistedState persisted = Objects.requireNonNull(state, "state");
        this.requestId = persisted.requestId();
        this.submittedBy = persisted.submittedBy();
        this.submittedAt = persisted.submittedAt();
        this.status = persisted.status();
        this.reason = persisted.reason();
        this.decisionNotes = persisted.decisionNotes();
        this.reviewedBy = persisted.reviewedBy();
        this.reviewedAt = persisted.reviewedAt();
    }

    /**
     * Creates the persisted parent state for a subclass restoration factory.
     * This copies stored values directly and does not run lifecycle transitions.
     */
    protected static PersistedState restore(Integer requestId, Instructor submittedBy,
                                            LocalDateTime submittedAt, RequestStatus status,
                                            Admin reviewedBy, String decisionNotes,
                                            LocalDateTime reviewedAt, String reason) {
        return new PersistedState(requestId, submittedBy, submittedAt, status,
                reviewedBy, decisionNotes, reviewedAt, reason);
    }

    protected record PersistedState(Integer requestId, Instructor submittedBy,
                                    LocalDateTime submittedAt, RequestStatus status,
                                    Admin reviewedBy, String decisionNotes,
                                    LocalDateTime reviewedAt, String reason) {
        protected PersistedState {
            Objects.requireNonNull(submittedBy, "submittedBy");
            Objects.requireNonNull(submittedAt, "submittedAt");
            Objects.requireNonNull(status, "status");
        }
    }

    public Integer requestId() { return requestId; }
    public Instructor submittedBy() { return submittedBy; }
    public LocalDateTime submittedAt() { return submittedAt; }
    public RequestStatus status() { return status; }
    public String reason() { return reason; }
    public String decisionNotes() { return decisionNotes; }
    public Admin reviewedBy() { return reviewedBy; }
    public LocalDateTime reviewedAt() { return reviewedAt; }

    /** Returns an approved request only after the caller confirms final validation succeeded. */
    public final Request approve(Admin admin, LocalDateTime reviewedAt,
                                 boolean finalValidationPassed, String decisionNotes) {
        requirePending();
        if (!finalValidationPassed) {
            throw new IllegalArgumentException("A request cannot be approved before final validation passes");
        }
        Admin validAdmin = Objects.requireNonNull(admin, "admin");
        LocalDateTime validReviewedAt = Objects.requireNonNull(reviewedAt, "reviewedAt");
        this.reviewedBy = validAdmin;
        this.reviewedAt = validReviewedAt;
        this.decisionNotes = decisionNotes;
        this.status = RequestStatus.Approved;
        return this;
    }

    /** Returns a rejected request with the Admin's decision. */
    public final Request reject(Admin admin, LocalDateTime reviewedAt, String decisionNotes) {
        requirePending();
        Admin validAdmin = Objects.requireNonNull(admin, "admin");
        LocalDateTime validReviewedAt = Objects.requireNonNull(reviewedAt, "reviewedAt");
        this.reviewedBy = validAdmin;
        this.reviewedAt = validReviewedAt;
        this.decisionNotes = decisionNotes;
        this.status = RequestStatus.Rejected;
        return this;
    }

    /** Withdraws this request while pending; this does not cancel a scheduled session. */
    public final Request withdraw(Instructor requester) {
        requirePending();
        Objects.requireNonNull(requester, "requester");
        Integer ownerId = submittedBy.userId();
        if (submittedBy != requester && (ownerId == null || !ownerId.equals(requester.userId()))) {
            throw new IllegalArgumentException("Only the request owner may withdraw it");
        }
        this.status = RequestStatus.Cancelled;
        return this;
    }

    private void requirePending() {
        if (status != RequestStatus.Pending) {
            throw new IllegalStateException("Only pending requests can be reviewed or withdrawn");
        }
    }
}
