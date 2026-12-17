package com.unical.service;

import com.unical.model.AvailabilitySlot;
import com.unical.model.Doctor;
import com.unical.model.LabSupervisor;
import com.unical.model.User;
import com.unical.model.WeeklyAvailability;
import com.unical.repository.WeeklyAvailabilityRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.EnumMap;
import java.util.ArrayList;

/** Instructor-owned availability queries and version creation. */
public final class WeeklyAvailabilityService {
    private final WeeklyAvailabilityRepository availabilities;
    private final AuthorizationService authorization;

    public WeeklyAvailabilityService(WeeklyAvailabilityRepository availabilities,
                                     AuthorizationService authorization) {
        this.availabilities = Objects.requireNonNull(availabilities, "availabilities");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
    }

    public Optional<WeeklyAvailability> findCurrentForCurrentInstructor() {
        int instructorId = requireInstructorId();
        return availabilities.findCurrentByInstructorId(instructorId);
    }

    public List<WeeklyAvailability> findVersionsForCurrentInstructor() {
        int instructorId = requireInstructorId();
        return availabilities.findVersionsByInstructorId(instructorId);
    }

    /** Returns empty for an unknown ID or a version owned by another instructor. */
    public Optional<WeeklyAvailability> findVersionForCurrentInstructor(int availabilityId) {
        int instructorId = requireInstructorId();
        Optional<WeeklyAvailability> result = availabilities.findById(availabilityId);
        if (result.isEmpty() || result.get().instructorId() != instructorId) {
            return Optional.empty();
        }
        return result;
    }

    /** Adds an immutable noncurrent version without replacing the current version. */
    public int createVersion(LocalDate effectiveFrom, LocalDate effectiveTo,
                             List<AvailabilitySlot> slots) {
        int instructorId = requireInstructorId();
        validateSlots(slots);
        WeeklyAvailability version = new WeeklyAvailability(null, instructorId,
                LocalDateTime.now(), effectiveFrom, effectiveTo, false, slots);
        return availabilities.insertVersion(version);
    }

    /** Replaces the instructor's current version atomically while retaining its history. */
    public int replaceCurrent(LocalDate effectiveFrom, LocalDate effectiveTo,
                              List<AvailabilitySlot> slots) {
        int instructorId = requireInstructorId();
        validateSlots(slots);
        WeeklyAvailability version = new WeeklyAvailability(null, instructorId,
                LocalDateTime.now(), effectiveFrom, effectiveTo, true, slots);
        return availabilities.replaceCurrent(version);
    }

    private int requireInstructorId() {
        User actor = authorization.requireOwnPermittedData();
        if (!(actor instanceof Doctor) && !(actor instanceof LabSupervisor)) {
            throw new SecurityException("Only Doctors and Lab Supervisors may access instructor availability");
        }
        if (actor.userId() == null) {
            throw new IllegalStateException("The signed-in instructor has no persisted user ID");
        }
        return actor.userId();
    }

    /** Rejects duplicate or overlapping windows before any repository write is attempted. */
    static void validateSlots(List<AvailabilitySlot> slots) {
        Objects.requireNonNull(slots, "slots");
        EnumMap<com.unical.model.DayOfWeek, List<AvailabilitySlot>> byDay =
                new EnumMap<>(com.unical.model.DayOfWeek.class);
        for (AvailabilitySlot slot : slots) {
            Objects.requireNonNull(slot, "availability slot");
            List<AvailabilitySlot> sameDay = byDay.computeIfAbsent(slot.day(), ignored -> new ArrayList<>());
            if (sameDay.stream().anyMatch(existing -> slot.startTime().isBefore(existing.endTime())
                    && existing.startTime().isBefore(slot.endTime()))) {
                throw new IllegalArgumentException("Availability windows on the same day must not overlap");
            }
            sameDay.add(slot);
        }
    }
}
