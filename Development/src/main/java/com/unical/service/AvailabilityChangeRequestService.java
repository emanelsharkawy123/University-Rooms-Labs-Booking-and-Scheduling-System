package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.Instructor;
import com.unical.model.ProposedAvailabilitySlot;
import com.unical.model.User;
import com.unical.model.UserRole;
import com.unical.model.WeeklyAvailability;
import com.unical.repository.AvailabilityChangeRequestRepository;
import com.unical.repository.WeeklyAvailabilityRepository;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.EnumMap;
import java.util.ArrayList;

/** Submits instructor availability changes for later Admin review. */
public final class AvailabilityChangeRequestService {
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");
    private final AvailabilityChangeRequestRepository requests;
    private final WeeklyAvailabilityRepository availabilities;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;

    public AvailabilityChangeRequestService(AvailabilityChangeRequestRepository requests,
                                            WeeklyAvailabilityRepository availabilities,
                                            AuthorizationService authorization) {
        this(requests, availabilities, authorization,
                new JdbcTransactionManager(requests.databaseConfig()));
    }

    /** Allows isolated transaction infrastructure to be supplied by focused service tests. */
    public AvailabilityChangeRequestService(AvailabilityChangeRequestRepository requests,
                                            WeeklyAvailabilityRepository availabilities,
                                            AuthorizationService authorization,
                                            JdbcTransactionManager transactions) {
        this.requests = Objects.requireNonNull(requests, "requests");
        this.availabilities = Objects.requireNonNull(availabilities, "availabilities");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    /**
     * Submits proposed slots for the signed-in instructor. When availabilityId is supplied,
     * it must identify one of that instructor's availability versions.
     */
    public int submit(Integer availabilityId, LocalDate effectiveFromDate, String reason,
                      List<ProposedAvailabilitySlot> proposedSlots) {
        return transactions.execute(() -> {
            User actor = authorization.requireOwnPermittedData();
            if (!(actor instanceof Instructor instructor)
                    || (actor.role() != UserRole.DOCTOR && actor.role() != UserRole.LAB_SUPERVISOR)) {
                throw new SecurityException("Only Doctors and Lab Supervisors may submit availability changes");
            }
            if (instructor.userId() == null) {
                throw new IllegalStateException("The signed-in instructor has no persisted user ID");
            }
            requireEffectiveDate(effectiveFromDate, LocalDate.now(EGYPT_ZONE));
            String normalizedReason = normalizeReason(reason);
            validateProposedSlots(proposedSlots);
            if (availabilityId != null) {
                WeeklyAvailability existing = availabilities.findById(availabilityId)
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Availability " + availabilityId + " does not exist"));
                if (existing.instructorId() != instructor.userId()) {
                    throw new SecurityException("An instructor may reference only their own availability");
                }
            }

            AvailabilityChangeRequest request = new AvailabilityChangeRequest(null, instructor,
                    LocalDateTime.now(EGYPT_ZONE), normalizedReason, proposedSlots, availabilityId,
                    effectiveFromDate);
            return requests.insert(request);
        });
    }

    static void requireEffectiveDate(LocalDate effectiveFromDate, LocalDate egyptToday) {
        if (effectiveFromDate == null || effectiveFromDate.isBefore(egyptToday)) {
            throw new IllegalArgumentException("The effective date must be today or in the future");
        }
    }

    static String normalizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason for the availability change is required");
        }
        return reason.trim();
    }

    static void validateProposedSlots(List<ProposedAvailabilitySlot> slots) {
        Objects.requireNonNull(slots, "proposedSlots");
        if (slots.isEmpty()) throw new IllegalArgumentException("At least one proposed availability window is required");
        EnumMap<com.unical.model.DayOfWeek, List<ProposedAvailabilitySlot>> byDay =
                new EnumMap<>(com.unical.model.DayOfWeek.class);
        for (ProposedAvailabilitySlot slot : slots) {
            Objects.requireNonNull(slot, "proposed availability slot");
            List<ProposedAvailabilitySlot> sameDay = byDay.computeIfAbsent(slot.day(), ignored -> new ArrayList<>());
            if (sameDay.stream().anyMatch(existing -> slot.startTime().isBefore(existing.endTime())
                    && existing.startTime().isBefore(slot.endTime()))) {
                throw new IllegalArgumentException("Proposed availability windows on the same day must not overlap");
            }
            sameDay.add(slot);
        }
    }
}
