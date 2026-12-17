package com.unical.service;

import com.unical.model.AllocationStatus;
import com.unical.model.ChangeScope;
import com.unical.model.ConfiguredStartTime;
import com.unical.model.ConfiguredStudyDay;
import com.unical.model.MaintenancePeriod;
import com.unical.model.OccurrenceStatus;
import com.unical.model.Resource;
import com.unical.model.ResourceAllocation;
import com.unical.model.ResourceAvailability;
import com.unical.model.ResourceType;
import com.unical.model.SchedulingConfiguration;
import com.unical.model.SessionOccurrence;
import com.unical.model.SessionType;
import com.unical.model.StudentGroup;
import com.unical.model.TeachingAssignment;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Initial validation for Resource Change submissions; approval must validate again. */
public final class ResourceChangeSubmissionValidator {
    private static final int SESSION_DURATION_MINUTES = 120;

    public List<SessionOccurrence> resolveOccurrences(
            ChangeScope scope, Integer sessionId, Integer occurrenceId,
            LocalDate effectiveFromDate, Collection<Integer> selectedOccurrenceIds,
            List<SessionOccurrence> sessionOccurrences, LocalDate today) {
        Objects.requireNonNull(selectedOccurrenceIds, "selectedOccurrenceIds");
        Objects.requireNonNull(sessionOccurrences, "sessionOccurrences");
        Objects.requireNonNull(today, "today");
        if (scope == null) throw new IllegalArgumentException("Resource Change scope is required");
        if (sessionId == null || sessionId <= 0) {
            throw new IllegalArgumentException("A positive target session ID is required");
        }

        LinkedHashSet<Integer> selected = new LinkedHashSet<>();
        for (Integer selectedId : selectedOccurrenceIds) {
            if (selectedId == null || selectedId <= 0) {
                throw new IllegalArgumentException("Selected occurrence IDs must be positive and non-null");
            }
            if (!selected.add(selectedId)) {
                throw new IllegalArgumentException("Selected occurrence IDs must not contain duplicates");
            }
        }

        Map<Integer, SessionOccurrence> occurrencesById = sessionOccurrences.stream()
                .filter(value -> Objects.equals(value.sessionId(), sessionId))
                .collect(java.util.stream.Collectors.toMap(SessionOccurrence::occurrenceId,
                        value -> value, (left, right) -> left));

        return switch (scope) {
            case OneOccurrence -> {
                if (occurrenceId == null || occurrenceId <= 0 || effectiveFromDate != null
                        || !selected.isEmpty()) {
                    throw new IllegalArgumentException(
                            "OneOccurrence requires one target occurrence and no date or selected set");
                }
                SessionOccurrence occurrence = requireOccurrence(occurrencesById, occurrenceId);
                requireEligible(occurrence, today);
                yield List.of(occurrence);
            }
            case RemainingOccurrencesFromDate -> {
                if (occurrenceId != null || effectiveFromDate == null || !selected.isEmpty()) {
                    throw new IllegalArgumentException(
                            "RemainingOccurrencesFromDate requires an effective date and no occurrence selection");
                }
                if (effectiveFromDate.isBefore(today)) {
                    throw new IllegalArgumentException("The effective date must not be in the past");
                }
                List<SessionOccurrence> affected = sessionOccurrences.stream()
                        .filter(value -> Objects.equals(value.sessionId(), sessionId))
                        .filter(value -> !value.occurrenceDate().isBefore(effectiveFromDate))
                        .filter(value -> !value.occurrenceDate().isBefore(today))
                        .filter(value -> value.status() == OccurrenceStatus.Scheduled)
                        .sorted(java.util.Comparator.comparing(SessionOccurrence::occurrenceDate)
                                .thenComparing(SessionOccurrence::occurrenceId))
                        .toList();
                if (affected.isEmpty()) {
                    throw new IllegalArgumentException("No eligible remaining occurrences exist in the requested scope");
                }
                yield affected;
            }
            case SelectedOccurrences -> {
                if (occurrenceId != null || effectiveFromDate != null || selected.isEmpty()) {
                    throw new IllegalArgumentException(
                            "SelectedOccurrences requires a non-empty selected set and no date or singular occurrence");
                }
                List<SessionOccurrence> affected = new ArrayList<>(selected.size());
                for (Integer selectedId : selected) {
                    SessionOccurrence occurrence = requireOccurrence(occurrencesById, selectedId);
                    requireEligible(occurrence, today);
                    affected.add(occurrence);
                }
                yield List.copyOf(affected);
            }
        };
    }

    public void validateResource(TeachingAssignment assignment, StudentGroup group,
                                 Resource resource, List<SessionOccurrence> affectedOccurrences,
                                 List<MaintenancePeriod> maintenancePeriods,
                                 List<ResourceAllocation> allocationsForResource,
                                 Map<Integer, SessionOccurrence> allocationOccurrences,
                                 SchedulingConfiguration schedulingConfiguration) {
        Objects.requireNonNull(assignment, "assignment");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(affectedOccurrences, "affectedOccurrences");
        Objects.requireNonNull(maintenancePeriods, "maintenancePeriods");
        Objects.requireNonNull(allocationsForResource, "allocationsForResource");
        Objects.requireNonNull(allocationOccurrences, "allocationOccurrences");
        Objects.requireNonNull(schedulingConfiguration, "schedulingConfiguration");

        if (resource.resourceId() == null || resource.resourceId() <= 0 || !resource.active()) {
            throw new IllegalArgumentException("The proposed resource does not exist or is inactive");
        }
        if (resource.availabilityStatus() != ResourceAvailability.Available) {
            throw new IllegalArgumentException("The proposed resource is not Available");
        }
        boolean suitableType = assignment.sessionType() == SessionType.Lecture
                ? resource.resourceType() == ResourceType.Classroom
                    || resource.resourceType() == ResourceType.LectureHall
                    || resource.resourceType() == ResourceType.Auditorium
                : resource.resourceType() == ResourceType.Laboratory;
        if (!suitableType) {
            throw new IllegalArgumentException("The proposed resource type is not suitable for the Session type");
        }
        if (resource.capacity() < group.expectedStudentCount()) {
            throw new IllegalArgumentException("The proposed resource capacity is insufficient for the group");
        }

        Set<Integer> affectedIds = new HashSet<>();
        for (SessionOccurrence occurrence : affectedOccurrences) {
            affectedIds.add(occurrence.occurrenceId());
            requireConfiguredTime(occurrence, schedulingConfiguration);
            LocalDateTime start = LocalDateTime.of(occurrence.occurrenceDate(), occurrence.startTime());
            LocalDateTime end = start.plusMinutes(SESSION_DURATION_MINUTES);
            for (MaintenancePeriod maintenance : maintenancePeriods) {
                if (maintenance.resourceId().equals(resource.resourceId())
                        && overlaps(start, end, maintenance.startDateTime(), maintenance.endDateTime())) {
                    throw new IllegalArgumentException("The proposed resource is under maintenance during an affected occurrence");
                }
            }
        }

        for (int i = 0; i < affectedOccurrences.size(); i++) {
            SessionOccurrence left = affectedOccurrences.get(i);
            LocalDateTime leftStart = LocalDateTime.of(left.occurrenceDate(), left.startTime());
            LocalDateTime leftEnd = leftStart.plusMinutes(SESSION_DURATION_MINUTES);
            for (int j = i + 1; j < affectedOccurrences.size(); j++) {
                SessionOccurrence right = affectedOccurrences.get(j);
                LocalDateTime rightStart = LocalDateTime.of(right.occurrenceDate(), right.startTime());
                LocalDateTime rightEnd = rightStart.plusMinutes(SESSION_DURATION_MINUTES);
                if (overlaps(leftStart, leftEnd, rightStart, rightEnd)) {
                    throw new IllegalArgumentException("Affected occurrences overlap on the proposed resource");
                }
            }
        }

        for (ResourceAllocation allocation : allocationsForResource) {
            if (allocation.status() != AllocationStatus.Active
                    || !allocation.resourceId().equals(resource.resourceId())
                    || affectedIds.contains(allocation.occurrenceId())) {
                continue;
            }
            SessionOccurrence existing = allocationOccurrences.get(allocation.occurrenceId());
            if (existing == null) {
                throw new IllegalStateException("An active resource allocation references a missing occurrence");
            }
            if (existing.status() != OccurrenceStatus.Scheduled) continue;
            LocalDateTime proposedStart = LocalDateTime.of(
                    affectedOccurrences.get(0).occurrenceDate(), affectedOccurrences.get(0).startTime());
            // Check every affected occurrence; a single proposed resource may span different dates.
            for (SessionOccurrence affected : affectedOccurrences) {
                proposedStart = LocalDateTime.of(affected.occurrenceDate(), affected.startTime());
                LocalDateTime proposedEnd = proposedStart.plusMinutes(SESSION_DURATION_MINUTES);
                LocalDateTime existingStart = LocalDateTime.of(existing.occurrenceDate(), existing.startTime());
                LocalDateTime existingEnd = existingStart.plusMinutes(SESSION_DURATION_MINUTES);
                if (overlaps(proposedStart, proposedEnd, existingStart, existingEnd)) {
                    throw new IllegalArgumentException("The proposed resource has a conflicting active allocation");
                }
            }
        }
    }

    private static SessionOccurrence requireOccurrence(Map<Integer, SessionOccurrence> values,
                                                        int occurrenceId) {
        SessionOccurrence occurrence = values.get(occurrenceId);
        if (occurrence == null) {
            throw new IllegalArgumentException("Occurrence " + occurrenceId
                    + " does not exist in the target session");
        }
        return occurrence;
    }

    private static void requireEligible(SessionOccurrence occurrence, LocalDate today) {
        if (occurrence.status() != OccurrenceStatus.Scheduled) {
            throw new IllegalArgumentException("Only Scheduled occurrences may be targeted");
        }
        if (occurrence.occurrenceDate().isBefore(today)) {
            throw new IllegalArgumentException("Past occurrences may not be targeted");
        }
    }

    private static void requireConfiguredTime(SessionOccurrence occurrence,
                                              SchedulingConfiguration configuration) {
        com.unical.model.DayOfWeek day;
        try {
            day = com.unical.model.DayOfWeek.valueOf(occurrence.occurrenceDate().getDayOfWeek().name());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The occurrence date is not a configured study day", e);
        }
        boolean configuredDay = configuration.studyDays().stream()
                .map(ConfiguredStudyDay::day).anyMatch(day::equals);
        boolean configuredStart = configuration.startTimes().stream()
                .map(ConfiguredStartTime::startTime).anyMatch(occurrence.startTime()::equals);
        if (!configuredDay || !configuredStart) {
            throw new IllegalArgumentException("The occurrence does not match the active scheduling configuration");
        }
    }

    private static boolean overlaps(LocalDateTime leftStart, LocalDateTime leftEnd,
                                    LocalDateTime rightStart, LocalDateTime rightEnd) {
        return leftStart.isBefore(rightEnd) && rightStart.isBefore(leftEnd);
    }
}
