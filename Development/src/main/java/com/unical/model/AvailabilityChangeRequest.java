package com.unical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** Proposed availability submitted for Admin review; it does not replace approved availability. */
public final class AvailabilityChangeRequest extends Request {
    private final List<ProposedAvailabilitySlot> proposedSlots;
    private final Integer availabilityId;
    private final LocalDate effectiveFromDate;

    public AvailabilityChangeRequest(Integer requestId, Instructor submittedBy, LocalDateTime submittedAt,
                                     String reason, List<ProposedAvailabilitySlot> proposedSlots,
                                     Integer availabilityId, LocalDate effectiveFromDate) {
        super(requestId, submittedBy, submittedAt, reason);
        Objects.requireNonNull(proposedSlots, "proposedSlots");
        this.effectiveFromDate = Objects.requireNonNull(effectiveFromDate, "effectiveFromDate");
        if (proposedSlots.isEmpty()) {
            throw new IllegalArgumentException("An availability change request must contain at least one proposed slot");
        }
        this.proposedSlots = List.copyOf(proposedSlots);
        this.availabilityId = availabilityId;
    }

    /** Restores a persisted request and its proposed slots without applying lifecycle transitions. */
    public static AvailabilityChangeRequest restore(Integer requestId, Instructor submittedBy,
                                                     LocalDateTime submittedAt, RequestStatus status,
                                                     Admin reviewedBy, String decisionNotes,
                                                     LocalDateTime reviewedAt, String reason,
                                                      Integer availabilityId, LocalDate effectiveFromDate,
                                                     List<ProposedAvailabilitySlot> proposedSlots) {
        Request.PersistedState state = Request.restore(requestId, submittedBy, submittedAt,
                status, reviewedBy, decisionNotes, reviewedAt, reason);
        return new AvailabilityChangeRequest(state, availabilityId, effectiveFromDate, proposedSlots);
    }

    private AvailabilityChangeRequest(Request.PersistedState state, Integer availabilityId,
                                      LocalDate effectiveFromDate,
                                      List<ProposedAvailabilitySlot> proposedSlots) {
        super(state);
        this.proposedSlots = List.copyOf(Objects.requireNonNull(proposedSlots, "proposedSlots"));
        this.availabilityId = availabilityId;
        this.effectiveFromDate = effectiveFromDate;
    }

    public List<ProposedAvailabilitySlot> proposedSlots() { return proposedSlots; }
    public Integer availabilityId() { return availabilityId; }
    public LocalDate effectiveFromDate() { return effectiveFromDate; }

}
