package com.unical.service;

import com.unical.model.AdditionalSessionRequest;
import com.unical.model.AllocationStatus;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.MaintenancePeriod;
import com.unical.model.OccurrenceCancellationRequest;
import com.unical.model.OccurrenceStatus;
import com.unical.model.Resource;
import com.unical.model.ResourceAllocation;
import com.unical.model.ReplacementSessionRequest;
import com.unical.model.Request;
import com.unical.model.RequestStatus;
import com.unical.model.ReplacementSessionRequest;
import com.unical.model.ResourceChangeRequest;
import com.unical.model.SchedulingConfiguration;
import com.unical.model.Semester;
import com.unical.model.Session;
import com.unical.model.SessionModificationRequest;
import com.unical.model.SessionOccurrence;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.SessionRequest;
import com.unical.model.StudentGroup;
import com.unical.model.TeachingAssignment;
import com.unical.model.AssignmentStatus;
import com.unical.model.WeeklyAvailability;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Collection;
import java.util.Objects;
import java.util.Locale;
import java.time.temporal.WeekFields;

/**
 * Read-only final request validation. Data is supplied by the caller from the active
 * transaction so validation cannot open an independent connection or mutate state.
 * Missing scheduling evidence produces INCOMPLETE rather than a false VALID result.
 */
public final class FinalSchedulingValidator {
    private static final int SESSION_DURATION_MINUTES = 120;
    private final ResourceChangeSubmissionValidator resourceChangeScopes =
            new ResourceChangeSubmissionValidator();

    public FinalValidationResult validate(Request request,
                                          List<SessionOccurrence> currentOccurrences,
                                          LocalDate egyptToday) {
        return validate(request, currentOccurrences, egyptToday, null);
    }

    public FinalValidationResult validate(Request request,
                                          List<SessionOccurrence> currentOccurrences,
                                          LocalDate egyptToday,
                                          ResourceEvidence resourceEvidence) {
        Objects.requireNonNull(currentOccurrences, "currentOccurrences");
        Objects.requireNonNull(egyptToday, "egyptToday");
        if (request == null) return failed("Request does not exist");
        if (request.requestId() == null || request.requestId() <= 0) {
            return failed("Request has no valid persisted request ID");
        }
        if (request.status() != RequestStatus.Pending) {
            return failed("Only Pending requests can receive final validation");
        }
        if (request.submittedBy().userId() == null) {
            return incomplete("Persisted requester identity is unavailable");
        }

        if (request instanceof ResourceChangeRequest resourceChange) {
            return validateResourceChange(resourceChange, currentOccurrences, egyptToday,
                    resourceEvidence);
        }
        if (request instanceof SessionModificationRequest modification) {
            return validateModification(modification, currentOccurrences, egyptToday, resourceEvidence);
        }
        if (request instanceof OccurrenceCancellationRequest cancellation) {
            SessionOccurrence target = findOccurrence(currentOccurrences, cancellation.occurrenceId());
            if (target == null) return failed("Cancellation target occurrence is missing");
            FinalValidationResult eligible = validateEligibleOccurrence(target, cancellation.sessionId(), egyptToday);
            if (eligible.outcome() != FinalValidationResult.Outcome.VALID) return eligible;
            if (resourceEvidence == null || resourceEvidence.assignment() == null
                    || resourceEvidence.group() == null || resourceEvidence.semester() == null
                    || resourceEvidence.targetSession() == null) {
                return incomplete("Cancellation assignment, semester, and timetable evidence are required");
            }
            if (resourceEvidence.assignment().status() != AssignmentStatus.Approved
                    || resourceEvidence.assignment().instructorId() != request.submittedBy().userId()) {
                return failed("Requester does not own an approved teaching assignment for the target session");
            }
            if (resourceEvidence.resource() == null
                    || !resourceEvidence.allocationOccurrences().containsKey(target.occurrenceId())) {
                return incomplete("Current active resource allocation evidence is required for Cancellation");
            }
            if (!resourceEvidence.group().active() || resourceEvidence.group().academicLevelId()
                    != resourceEvidence.assignment().academicLevelId()) {
                return failed("The assigned student group is inactive or ineligible");
            }
            if (target.occurrenceDate().isBefore(resourceEvidence.semester().startDate())
                    || target.occurrenceDate().isAfter(resourceEvidence.semester().endDate())) {
                return failed("Cancellation target is outside the target semester");
            }
            return valid();
        }
        if (request instanceof ReplacementSessionRequest replacement) {
            SessionOccurrence original = findOccurrence(currentOccurrences, replacement.originalOccurrenceId());
            if (original == null) return failed("Original replacement occurrence is missing");
            if (original.status() != OccurrenceStatus.Cancelled) {
                return failed("The original occurrence is no longer Cancelled");
            }
            if (replacement.proposedDate().isBefore(egyptToday)) {
                return failed("The proposed replacement date is in the past");
            }
            if (resourceEvidence == null || resourceEvidence.assignment() == null
                    || resourceEvidence.group() == null
                    || resourceEvidence.configuration() == null || resourceEvidence.semester() == null) {
                return incomplete("Replacement assignment, resource, semester, and scheduling evidence are required");
            }
            if (resourceEvidence.resource() == null) {
                return replacement.proposedResourceId() == null
                        ? incomplete("Replacement requires a current resource allocation or proposed resource")
                        : failed("The proposed replacement resource no longer exists");
            }
            if (resourceEvidence.assignment().status() != AssignmentStatus.Approved
                    || resourceEvidence.assignment().instructorId() != request.submittedBy().userId()) {
                return failed("Requester does not own an approved teaching assignment for the original session");
            }
            if (!resourceEvidence.group().active() || resourceEvidence.group().academicLevelId()
                    != resourceEvidence.assignment().academicLevelId()) {
                return failed("The assigned student group is inactive or ineligible");
            }
            if (replacement.proposedDate().isBefore(resourceEvidence.semester().startDate())
                    || replacement.proposedDate().isAfter(resourceEvidence.semester().endDate())) {
                return failed("The proposed replacement date is outside the original semester");
            }
            SessionOccurrence proposed = new SessionOccurrence(-1, original.sessionId(),
                    replacement.proposedDate(), replacement.proposedStartTime(),
                    OccurrenceStatus.Scheduled, original.createdAt());
            try {
                resourceChangeScopes.validateResource(resourceEvidence.assignment(), resourceEvidence.group(),
                        resourceEvidence.resource(), List.of(proposed), resourceEvidence.maintenancePeriods(),
                        resourceEvidence.resourceAllocations(), resourceEvidence.allocationOccurrences(),
                        resourceEvidence.configuration());
            } catch (IllegalArgumentException e) {
                return failed(e.getMessage());
            }
            FinalValidationResult proposedAvailability = validateInstructorAvailability(
                    resourceEvidence.instructorAvailabilities(), resourceEvidence.occurrenceInstructorOverrides(),
                    resourceEvidence.assignment().instructorId(), List.of(proposed));
            if (proposedAvailability.outcome() != FinalValidationResult.Outcome.VALID) {
                return proposedAvailability;
            }
            return validateTimetableConflicts(request, List.of(proposed), resourceEvidence);
        }
        if (request instanceof AdditionalSessionRequest additional) {
            if (additional.proposedResourceId() == null) {
                return incomplete("Additional Session has no explicitly selected resource");
            }
            if (additional.proposedDate().isBefore(egyptToday)) {
                return failed("The proposed Additional Session date is in the past");
            }
            if (resourceEvidence == null || resourceEvidence.assignment() == null
                    || resourceEvidence.group() == null
                    || resourceEvidence.configuration() == null || resourceEvidence.semester() == null) {
                return incomplete("Additional Session assignment, resource, semester, and scheduling evidence are required");
            }
            if (resourceEvidence.resource() == null) {
                return failed("The selected Additional Session resource no longer exists");
            }
            if (!Objects.equals(resourceEvidence.resource().resourceId(), additional.proposedResourceId())) {
                return failed("Final validation evidence does not match the selected Additional Session resource");
            }
            if (resourceEvidence.assignment().status() != AssignmentStatus.Approved
                    || resourceEvidence.assignment().instructorId() != request.submittedBy().userId()) {
                return failed("Requester does not own an approved teaching assignment for the target group");
            }
            if (!resourceEvidence.group().active() || resourceEvidence.group().academicLevelId()
                    != resourceEvidence.assignment().academicLevelId()) {
                return failed("The assigned student group is inactive or ineligible");
            }
            if (additional.proposedDate().isBefore(resourceEvidence.semester().startDate())
                    || additional.proposedDate().isAfter(resourceEvidence.semester().endDate())) {
                return failed("The proposed Additional Session date is outside the assignment semester");
            }
            SessionOccurrence proposed = new SessionOccurrence(-1, -1, additional.proposedDate(),
                    additional.proposedStartTime(), OccurrenceStatus.Scheduled, additional.submittedAt());
            try {
                resourceChangeScopes.validateResource(resourceEvidence.assignment(), resourceEvidence.group(),
                        resourceEvidence.resource(), List.of(proposed), resourceEvidence.maintenancePeriods(),
                        resourceEvidence.resourceAllocations(), resourceEvidence.allocationOccurrences(),
                        resourceEvidence.configuration());
            } catch (IllegalArgumentException e) {
                return failed(e.getMessage());
            }
            FinalValidationResult proposedAvailability = validateInstructorAvailability(
                    resourceEvidence.instructorAvailabilities(), resourceEvidence.occurrenceInstructorOverrides(),
                    resourceEvidence.assignment().instructorId(), List.of(proposed));
            if (proposedAvailability.outcome() != FinalValidationResult.Outcome.VALID) {
                return proposedAvailability;
            }
            return validateTimetableConflicts(request, List.of(proposed), resourceEvidence);
        }
        if (request instanceof AvailabilityChangeRequest availability) {
            if (availability.effectiveFromDate() == null) {
                return incomplete("Legacy Availability Change has no effective start date");
            }
            if (availability.effectiveFromDate().isBefore(egyptToday)) {
                return failed("Availability Change effective start date is in the past");
            }
            if (availability.proposedSlots().isEmpty()) {
                return failed("Availability Change has no proposed slots");
            }
            for (int i = 0; i < availability.proposedSlots().size(); i++) {
                var left = availability.proposedSlots().get(i);
                for (int j = i + 1; j < availability.proposedSlots().size(); j++) {
                    var right = availability.proposedSlots().get(j);
                    if (left.day() == right.day() && left.startTime().isBefore(right.endTime())
                            && right.startTime().isBefore(left.endTime())) {
                        return failed("Proposed availability slots overlap on " + left.day());
                    }
                }
            }
            if (resourceEvidence == null || !resourceEvidence.timetableEvidenceLoaded()) {
                return incomplete("Current published timetable evidence is required for Availability Change");
            }
            for (SessionOccurrence occurrence : resourceEvidence.timetableOccurrences()) {
                if (occurrence.status() != OccurrenceStatus.Scheduled
                        || occurrence.occurrenceDate().isBefore(availability.effectiveFromDate())) continue;
                int assignedInstructor = resourceEvidence.occurrenceInstructorOverrides().getOrDefault(
                        occurrence.occurrenceId(), instructorForOccurrence(occurrence,
                                resourceEvidence.timetableSessions(), resourceEvidence.timetableAssignments()));
                if (assignedInstructor <= 0) {
                    return incomplete("A scheduled occurrence has no current approved teaching assignment");
                }
                if (assignedInstructor != availability.submittedBy().userId()) continue;
                LocalTime end = occurrence.startTime().plusMinutes(SESSION_DURATION_MINUTES);
                boolean covered = availability.proposedSlots().stream()
                        .filter(slot -> slot.day().name().equals(
                                occurrence.occurrenceDate().getDayOfWeek().name()))
                        .anyMatch(slot -> !occurrence.startTime().isBefore(slot.startTime())
                                && !end.isAfter(slot.endTime()));
                if (!covered) return failed("Proposed availability does not cover scheduled occurrence "
                        + occurrence.occurrenceId());
            }
            return valid();
        }
        return incomplete("No final validation rules are available for request type "
                + request.getClass().getSimpleName());
    }

    /** Resolves the exact Resource Change scope without widening it. */
    public List<SessionOccurrence> resolveResourceChangeOccurrences(
            ResourceChangeRequest request, List<SessionOccurrence> currentOccurrences,
            LocalDate egyptToday) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(currentOccurrences, "currentOccurrences");
        Objects.requireNonNull(egyptToday, "egyptToday");
        return resourceChangeScopes.resolveOccurrences(request.changeScope(), request.sessionId(),
                request.occurrenceId(), request.effectiveFromDate(),
                request.selectedOccurrenceIds(), currentOccurrences, egyptToday);
    }

    /** Enforces UC-28 only for prior Replacement requests targeting the same original occurrence. */
    public FinalValidationResult validateReplacementCardinality(
            ReplacementSessionRequest request,
            Collection<ReplacementSessionRequest> persistedReplacementRequests) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(persistedReplacementRequests, "persistedReplacementRequests");
        boolean duplicate = persistedReplacementRequests.stream()
                .filter(existing -> !Objects.equals(existing.requestId(), request.requestId()))
                .anyMatch(existing -> Objects.equals(existing.originalOccurrenceId(),
                        request.originalOccurrenceId()));
        return duplicate
                ? failed("UC-28 prohibits another Replacement request for the same original occurrence")
                : valid();
    }

    /** Computes same-calendar-week target dates for a recurring weekday modification. */
    public List<SessionOccurrence> resolveModifiedOccurrences(
            SessionModificationRequest request, List<SessionOccurrence> sessionOccurrences,
            LocalDate egyptToday) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(sessionOccurrences, "sessionOccurrences");
        Objects.requireNonNull(egyptToday, "egyptToday");
        if (request.sessionId() == null || request.changeScope() == null) {
            throw new IllegalArgumentException("A target session and change scope are required");
        }
        if (request.changeScope() == com.unical.model.ChangeScope.OneOccurrence) {
            SessionOccurrence occurrence = findOccurrence(sessionOccurrences, request.occurrenceId());
            if (occurrence == null || !Objects.equals(occurrence.sessionId(), request.sessionId())) {
                throw new IllegalArgumentException("Target occurrence does not belong to the requested session");
            }
            requireScheduledAndCurrent(occurrence, egyptToday);
            return List.of(applyModification(request, occurrence));
        }
        if (request.changeScope() != com.unical.model.ChangeScope.RemainingOccurrencesFromDate
                || request.effectiveFromDate() == null) {
            throw new IllegalArgumentException("Unsupported or incomplete Session Modification scope");
        }
        if (request.effectiveFromDate().isBefore(egyptToday)) {
            throw new IllegalArgumentException("The effective date is in the past");
        }
        List<SessionOccurrence> affected = sessionOccurrences.stream()
                .filter(value -> Objects.equals(value.sessionId(), request.sessionId()))
                .filter(value -> !value.occurrenceDate().isBefore(request.effectiveFromDate()))
                .filter(value -> value.status() == OccurrenceStatus.Scheduled)
                .sorted(Comparator.comparing(SessionOccurrence::occurrenceDate)
                        .thenComparing(SessionOccurrence::occurrenceId))
                .toList();
        if (affected.isEmpty()) throw new IllegalArgumentException("No eligible occurrences are in scope");

        List<SessionOccurrence> moved = new ArrayList<>(affected.size());
        for (SessionOccurrence occurrence : affected) {
            moved.add(applyModification(request, occurrence));
        }
        return List.copyOf(moved);
    }

    private static SessionOccurrence applyModification(SessionModificationRequest request,
                                                       SessionOccurrence occurrence) {
        LocalDate newDate = request.proposedDate() == null
                ? occurrence.occurrenceDate() : request.proposedDate();
        if (request.proposedDayOfWeek() != null) {
            LocalDate weekBase = request.changeScope()
                    == com.unical.model.ChangeScope.RemainingOccurrencesFromDate
                    ? occurrence.occurrenceDate() : newDate;
            java.time.DayOfWeek firstWeekday = WeekFields.of(Locale.forLanguageTag("ar-EG"))
                    .getFirstDayOfWeek();
            int weekStartOffset = Math.floorMod(
                    weekBase.getDayOfWeek().getValue() - firstWeekday.getValue(), 7);
            LocalDate weekStart = weekBase.minusDays(weekStartOffset);
            java.time.DayOfWeek targetDay = switch (request.proposedDayOfWeek()) {
                case SATURDAY -> java.time.DayOfWeek.SATURDAY;
                case SUNDAY -> java.time.DayOfWeek.SUNDAY;
                case MONDAY -> java.time.DayOfWeek.MONDAY;
                case TUESDAY -> java.time.DayOfWeek.TUESDAY;
                case WEDNESDAY -> java.time.DayOfWeek.WEDNESDAY;
                case THURSDAY -> java.time.DayOfWeek.THURSDAY;
            };
            int targetOffset = Math.floorMod(targetDay.getValue() - firstWeekday.getValue(), 7);
            newDate = weekStart.plusDays(targetOffset);
        }
        return new SessionOccurrence(occurrence.occurrenceId(), occurrence.sessionId(), newDate,
                request.proposedStartTime() == null ? occurrence.startTime() : request.proposedStartTime(),
                occurrence.status(), occurrence.createdAt());
    }

    private FinalValidationResult validateResourceChange(ResourceChangeRequest request,
                                                         List<SessionOccurrence> currentOccurrences,
                                                         LocalDate egyptToday,
                                                         ResourceEvidence evidence) {
        if (request.changeScope() == null) {
            return incomplete("Legacy unscoped Resource Change cannot be finally validated");
        }
        List<SessionOccurrence> affected;
        try {
            affected = resourceChangeScopes.resolveOccurrences(
                    request.changeScope(), request.sessionId(), request.occurrenceId(),
                    request.effectiveFromDate(), request.selectedOccurrenceIds(),
                    currentOccurrences, egyptToday);
            if (affected.isEmpty()) return failed("Resource Change scope contains no eligible occurrences");
        } catch (IllegalArgumentException e) {
            return failed(e.getMessage());
        }
        if (evidence == null || evidence.assignment() == null || evidence.group() == null
                || evidence.configuration() == null || evidence.semester() == null) {
            return incomplete("Approved assignment, group, active scheduling configuration, and semester "
                    + "evidence are required for final validation");
        }
        if (evidence.assignment().status() != AssignmentStatus.Approved
                || evidence.assignment().instructorId() != request.submittedBy().userId()) {
            return failed("Requester does not own an approved teaching assignment for the target session");
        }
        if (!evidence.group().active()) return failed("The assigned student group is inactive");
        if (evidence.group().academicLevelId() != evidence.assignment().academicLevelId()) {
            return failed("The teaching assignment is not eligible for the target group's academic level");
        }
        if (evidence.resource() == null) return failed("The proposed resource no longer exists");
        for (SessionOccurrence occurrence : affected) {
            if (occurrence.occurrenceDate().isBefore(evidence.semester().startDate())
                    || occurrence.occurrenceDate().isAfter(evidence.semester().endDate())) {
                return failed("An affected occurrence is outside the target semester");
            }
        }
        try {
            resourceChangeScopes.validateResource(evidence.assignment(), evidence.group(),
                    evidence.resource(), affected, evidence.maintenancePeriods(),
                    evidence.resourceAllocations(), evidence.allocationOccurrences(),
                    evidence.configuration());
        } catch (IllegalArgumentException e) {
            return failed(e.getMessage());
        }
        FinalValidationResult availability = validateInstructorAvailability(
                evidence.instructorAvailabilities(), evidence.occurrenceInstructorOverrides(),
                evidence.assignment().instructorId(), affected);
        if (availability.outcome() != FinalValidationResult.Outcome.VALID) return availability;
        return validateTimetableConflicts(request, affected, evidence);
    }

    static FinalValidationResult validateTimetableConflicts(
            Request request, List<SessionOccurrence> affected,
            ResourceEvidence evidence) {
        if (evidence.targetSession() == null || !evidence.timetableEvidenceLoaded()) {
            return incomplete("Current timetable sessions and occurrences are required to check instructor/group conflicts");
        }
        Map<Integer, AssignmentGroup> assignmentsByLink = new java.util.HashMap<>();
        for (TeachingAssignment assignment : evidence.timetableAssignments()) {
            for (TeachingAssignmentGroup link : assignment.groups()) {
                if (assignmentsByLink.put(link.assignmentGroupId(),
                        new AssignmentGroup(assignment, link)) != null) {
                    return incomplete("Multiple teaching assignments reference one assignment-group link");
                }
            }
        }
        AssignmentGroup target = assignmentsByLink.get(evidence.targetSession().assignmentGroupId());
        if (target == null || !Objects.equals(target.assignment().assignmentId(),
                evidence.assignment().assignmentId())) {
            return incomplete("Target session assignment-group relationship is inconsistent");
        }
        java.util.Set<Integer> affectedIds = affected.stream().map(SessionOccurrence::occurrenceId)
                .collect(java.util.stream.Collectors.toSet());
        Map<Integer, Session> sessionsById = new java.util.HashMap<>();
        for (Session session : evidence.timetableSessions()) sessionsById.put(session.sessionId(), session);
        for (int i = 0; i < affected.size(); i++) {
            SessionOccurrence targetOccurrence = affected.get(i);
            int targetInstructor = evidence.occurrenceInstructorOverrides().getOrDefault(
                    targetOccurrence.occurrenceId(), target.assignment().instructorId());
            for (int j = i + 1; j < affected.size(); j++) {
                SessionOccurrence otherAffected = affected.get(j);
                int otherInstructor = evidence.occurrenceInstructorOverrides().getOrDefault(
                        otherAffected.occurrenceId(), target.assignment().instructorId());
                FinalValidationResult pairResult = checkTimetablePair(targetOccurrence,
                        targetInstructor, target.link().groupId(), otherAffected, otherInstructor,
                        target.link().groupId());
                if (pairResult != null) return pairResult;
            }
            for (SessionOccurrence other : evidence.timetableOccurrences()) {
                if (affectedIds.contains(other.occurrenceId())
                        || other.status() != OccurrenceStatus.Scheduled) continue;
                if (!other.occurrenceDate().equals(targetOccurrence.occurrenceDate())) continue;
                Session otherSession = sessionsById.get(other.sessionId());
                if (otherSession == null) {
                    return incomplete("A scheduled occurrence references a missing timetable session");
                }
                AssignmentGroup otherAssignment = assignmentsByLink.get(otherSession.assignmentGroupId());
                if (otherAssignment == null || otherAssignment.assignment().status() != AssignmentStatus.Approved) {
                    return incomplete("A scheduled comparison occurrence has no approved teaching assignment");
                }
                int otherInstructor = evidence.occurrenceInstructorOverrides().getOrDefault(
                        other.occurrenceId(), otherAssignment.assignment().instructorId());
                FinalValidationResult pairResult = checkTimetablePair(targetOccurrence,
                        targetInstructor, target.link().groupId(), other, otherInstructor,
                        otherAssignment.link().groupId());
                if (pairResult != null) return pairResult;
            }
        }
        return valid();
    }

    private static FinalValidationResult checkTimetablePair(SessionOccurrence left, int leftInstructor,
                                                             int leftGroup, SessionOccurrence right,
                                                             int rightInstructor, int rightGroup) {
        if (Objects.equals(left.occurrenceId(), right.occurrenceId())
                || !left.occurrenceDate().equals(right.occurrenceDate())) return null;
        LocalDateTime leftStart = LocalDateTime.of(left.occurrenceDate(), left.startTime());
        LocalDateTime rightStart = LocalDateTime.of(right.occurrenceDate(), right.startTime());
        LocalDateTime leftEnd = leftStart.plusMinutes(SESSION_DURATION_MINUTES);
        LocalDateTime rightEnd = rightStart.plusMinutes(SESSION_DURATION_MINUTES);
        if (!leftStart.isBefore(rightEnd) || !rightStart.isBefore(leftEnd)) return null;
        if (leftInstructor == rightInstructor) {
            return failed("Instructor has a conflicting scheduled occurrence on " + left.occurrenceDate());
        }
        if (Objects.equals(leftGroup, rightGroup)) {
            return failed("Student group has a conflicting scheduled occurrence on " + left.occurrenceDate());
        }
        return null;
    }

    static FinalValidationResult validateInstructorAvailability(
            Map<Integer, List<WeeklyAvailability>> versionsByInstructor,
            Map<Integer, Integer> occurrenceInstructorOverrides,
            int assignmentInstructorId, List<SessionOccurrence> affected) {
        for (SessionOccurrence occurrence : affected) {
            int instructorId = occurrenceInstructorOverrides.getOrDefault(
                    occurrence.occurrenceId(), assignmentInstructorId);
            List<WeeklyAvailability> versions = versionsByInstructor.get(instructorId);
            if (versions == null) return incomplete("Availability versions were not loaded for instructor "
                    + instructorId);
            List<WeeklyAvailability> effective = versions.stream()
                    .filter(value -> value.instructorId() == instructorId)
                    .filter(value -> !value.effectiveFrom().isAfter(occurrence.occurrenceDate()))
                    .filter(value -> value.effectiveTo() == null
                            || !value.effectiveTo().isBefore(occurrence.occurrenceDate()))
                    .toList();
            if (effective.isEmpty()) return failed("No instructor availability version is effective on "
                    + occurrence.occurrenceDate());
            if (effective.size() > 1) return incomplete("Overlapping effective availability versions prevent reliable validation");
            java.time.DayOfWeek javaDay = occurrence.occurrenceDate().getDayOfWeek();
            com.unical.model.DayOfWeek modelDay = switch (javaDay) {
                case SATURDAY -> com.unical.model.DayOfWeek.SATURDAY;
                case SUNDAY -> com.unical.model.DayOfWeek.SUNDAY;
                case MONDAY -> com.unical.model.DayOfWeek.MONDAY;
                case TUESDAY -> com.unical.model.DayOfWeek.TUESDAY;
                case WEDNESDAY -> com.unical.model.DayOfWeek.WEDNESDAY;
                case THURSDAY -> com.unical.model.DayOfWeek.THURSDAY;
                case FRIDAY -> null;
            };
            LocalTime end = occurrence.startTime().plusMinutes(SESSION_DURATION_MINUTES);
            boolean covered = modelDay != null && effective.getFirst().slots().stream()
                    .filter(slot -> slot.day() == modelDay)
                    .anyMatch(slot -> !occurrence.startTime().isBefore(slot.startTime())
                            && !end.isAfter(slot.endTime()));
            if (!covered) return failed("Instructor availability does not cover occurrence "
                    + occurrence.occurrenceId());
        }
        return valid();
    }

    private FinalValidationResult validateModification(SessionModificationRequest request,
                                                       List<SessionOccurrence> currentOccurrences,
                                                       LocalDate egyptToday,
                                                       ResourceEvidence evidence) {
        List<SessionOccurrence> affected;
        try {
            affected = resolveModifiedOccurrences(request,
                    currentOccurrences, egyptToday);
            if (affected.stream().anyMatch(value -> value.occurrenceDate().isBefore(egyptToday))) {
                return failed("A resulting occurrence date is in the past");
            }
        } catch (IllegalArgumentException e) {
            return failed(e.getMessage());
        }
        if (evidence == null || evidence.assignment() == null || evidence.group() == null
                || evidence.configuration() == null
                || evidence.semester() == null) {
            return incomplete("Session Modification assignment, resource, semester, and scheduling evidence are required");
        }
        if (evidence.resource() == null) {
            return request.proposedResourceId() == null
                    ? incomplete("Current resource allocation evidence is required for Session Modification")
                    : failed("The proposed modification resource no longer exists");
        }
        if (evidence.assignment().status() != AssignmentStatus.Approved
                || evidence.assignment().instructorId() != request.submittedBy().userId()) {
            return failed("Requester does not own an approved teaching assignment for the target session");
        }
        if (!evidence.group().active() || evidence.group().academicLevelId()
                != evidence.assignment().academicLevelId()) {
            return failed("The assigned student group is inactive or ineligible");
        }
        if (affected.stream().anyMatch(value -> value.occurrenceDate().isBefore(evidence.semester().startDate())
                || value.occurrenceDate().isAfter(evidence.semester().endDate()))) {
            return failed("A resulting occurrence is outside the target semester");
        }
        try {
            resourceChangeScopes.validateResource(evidence.assignment(), evidence.group(), evidence.resource(),
                    affected, evidence.maintenancePeriods(), evidence.resourceAllocations(),
                    evidence.allocationOccurrences(), evidence.configuration());
        } catch (IllegalArgumentException e) {
            return failed(e.getMessage());
        }
        FinalValidationResult availability = validateInstructorAvailability(
                evidence.instructorAvailabilities(), evidence.occurrenceInstructorOverrides(),
                evidence.assignment().instructorId(), affected);
        if (availability.outcome() != FinalValidationResult.Outcome.VALID) return availability;
        return validateTimetableConflicts(request, affected, evidence);
    }

    private static FinalValidationResult validateEligibleOccurrence(SessionOccurrence occurrence,
                                                                     Integer expectedSessionId,
                                                                     LocalDate today) {
        if (expectedSessionId == null || !Objects.equals(occurrence.sessionId(), expectedSessionId)) {
            return failed("Target occurrence does not belong to the requested session");
        }
        if (occurrence.status() != OccurrenceStatus.Scheduled) {
            return failed("Target occurrence is not Scheduled");
        }
        if (occurrence.occurrenceDate().isBefore(today)) return failed("Target occurrence is in the past");
        return valid();
    }

    private static void requireScheduledAndCurrent(SessionOccurrence occurrence, LocalDate today) {
        if (occurrence.status() != OccurrenceStatus.Scheduled) {
            throw new IllegalArgumentException("Only Scheduled occurrences may be modified");
        }
        if (occurrence.occurrenceDate().isBefore(today)) {
            throw new IllegalArgumentException("Past occurrences may not be modified");
        }
    }

    private static SessionOccurrence findOccurrence(List<SessionOccurrence> occurrences, Integer id) {
        if (id == null) return null;
        return occurrences.stream().filter(value -> Objects.equals(value.occurrenceId(), id))
                .findFirst().orElse(null);
    }

    private static int instructorForOccurrence(SessionOccurrence occurrence, List<Session> sessions,
                                               List<TeachingAssignment> assignments) {
        Session session = sessions.stream()
                .filter(value -> Objects.equals(value.sessionId(), occurrence.sessionId()))
                .findFirst().orElse(null);
        if (session == null) return -1;
        List<TeachingAssignment> matches = assignments.stream()
                .filter(assignment -> assignment.status() == AssignmentStatus.Approved)
                .filter(assignment -> assignment.groups().stream().anyMatch(group ->
                        Objects.equals(group.assignmentGroupId(), session.assignmentGroupId())))
                .toList();
        return matches.size() == 1 ? matches.getFirst().instructorId() : -1;
    }

    private static FinalValidationResult valid() {
        return new FinalValidationResult(FinalValidationResult.Outcome.VALID, List.of());
    }

    private static FinalValidationResult failed(String reason) {
        return new FinalValidationResult(FinalValidationResult.Outcome.FAILED, List.of(reason));
    }

    private static FinalValidationResult incomplete(String reason) {
        return new FinalValidationResult(FinalValidationResult.Outcome.INCOMPLETE, List.of(reason));
    }

    /** Current, read-only data needed for Resource Change final checks. */
    public record ResourceEvidence(TeachingAssignment assignment, StudentGroup group, Resource resource,
                                   List<MaintenancePeriod> maintenancePeriods,
                                   List<ResourceAllocation> resourceAllocations,
                                   Map<Integer, SessionOccurrence> allocationOccurrences,
                                   SchedulingConfiguration configuration, Semester semester,
                                   Map<Integer, List<WeeklyAvailability>> instructorAvailabilities,
                                   Session targetSession, List<Session> timetableSessions,
                                   List<SessionOccurrence> timetableOccurrences,
                                   List<TeachingAssignment> timetableAssignments,
                                   Map<Integer, Integer> occurrenceInstructorOverrides,
                                   boolean timetableEvidenceLoaded) {
        public ResourceEvidence(TeachingAssignment assignment, StudentGroup group, Resource resource,
                                List<MaintenancePeriod> maintenancePeriods,
                                List<ResourceAllocation> resourceAllocations,
                                Map<Integer, SessionOccurrence> allocationOccurrences,
                                SchedulingConfiguration configuration, Semester semester,
                                Map<Integer, List<WeeklyAvailability>> instructorAvailabilities,
                                Session targetSession, List<Session> timetableSessions,
                                List<SessionOccurrence> timetableOccurrences,
                                List<TeachingAssignment> timetableAssignments,
                                Map<Integer, Integer> occurrenceInstructorOverrides) {
            this(assignment, group, resource, maintenancePeriods, resourceAllocations,
                    allocationOccurrences, configuration, semester, instructorAvailabilities,
                    targetSession, timetableSessions, timetableOccurrences, timetableAssignments,
                    occurrenceInstructorOverrides, true);
        }

        public ResourceEvidence {
            maintenancePeriods = List.copyOf(maintenancePeriods);
            resourceAllocations = List.copyOf(resourceAllocations);
            allocationOccurrences = Map.copyOf(allocationOccurrences);
            Map<Integer, List<WeeklyAvailability>> availabilityCopy = new java.util.HashMap<>();
            instructorAvailabilities.forEach((id, versions) -> availabilityCopy.put(id, List.copyOf(versions)));
            instructorAvailabilities = Map.copyOf(availabilityCopy);
            timetableSessions = List.copyOf(timetableSessions);
            timetableOccurrences = List.copyOf(timetableOccurrences);
            timetableAssignments = List.copyOf(timetableAssignments);
            occurrenceInstructorOverrides = Map.copyOf(occurrenceInstructorOverrides);
        }
    }

    private record AssignmentGroup(TeachingAssignment assignment, TeachingAssignmentGroup link) { }
}
