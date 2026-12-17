package com.unical.service;

import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AllocationStatus;
import com.unical.model.AssignmentStatus;
import com.unical.model.OccurrenceInstructorAssignment;
import com.unical.model.OccurrenceStatus;
import com.unical.model.Resource;
import com.unical.model.ResourceAllocation;
import com.unical.model.Session;
import com.unical.model.SessionOccurrence;
import com.unical.model.StudentGroup;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.Course;
import com.unical.model.Timetable;
import com.unical.model.TimetableStatus;
import com.unical.model.WeeklyAvailability;
import com.unical.repository.MaintenancePeriodRepository;
import com.unical.repository.OccurrenceInstructorAssignmentRepository;
import com.unical.repository.ResourceAllocationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.SchedulingConfigurationRepository;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.SessionRepository;
import com.unical.repository.StudentGroupRepository;
import com.unical.repository.TeachingAssignmentRepository;
import com.unical.repository.TimetableRepository;
import com.unical.repository.WeeklyAvailabilityRepository;
import com.unical.repository.CourseRepository;
import com.unical.repository.AcademicLevelRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Complete read-only validation of the Draft rows being published. Must run under publication transaction locks. */
public final class DraftTimetableValidator {
    private final TimetableRepository timetables;
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final TeachingAssignmentRepository assignments;
    private final StudentGroupRepository groups;
    private final ResourceRepository resources;
    private final ResourceAllocationRepository allocations;
    private final MaintenancePeriodRepository maintenance;
    private final SchedulingConfigurationRepository configurations;
    private final WeeklyAvailabilityRepository availabilities;
    private final OccurrenceInstructorAssignmentRepository overrides;
    private final CourseRepository courses;
    private final AcademicLevelRepository levels;
    private final ResourceChangeSubmissionValidator resourceRules = new ResourceChangeSubmissionValidator();

    public DraftTimetableValidator(TimetableRepository timetables, SessionRepository sessions,
                                   SessionOccurrenceRepository occurrences,
                                   TeachingAssignmentRepository assignments, StudentGroupRepository groups,
                                   ResourceRepository resources, ResourceAllocationRepository allocations,
                                   MaintenancePeriodRepository maintenance,
                                   SchedulingConfigurationRepository configurations,
                                   WeeklyAvailabilityRepository availabilities,
                                   OccurrenceInstructorAssignmentRepository overrides,
                                   CourseRepository courses, AcademicLevelRepository levels) {
        this.timetables = Objects.requireNonNull(timetables);
        this.sessions = Objects.requireNonNull(sessions);
        this.occurrences = Objects.requireNonNull(occurrences);
        this.assignments = Objects.requireNonNull(assignments);
        this.groups = Objects.requireNonNull(groups);
        this.resources = Objects.requireNonNull(resources);
        this.allocations = Objects.requireNonNull(allocations);
        this.maintenance = Objects.requireNonNull(maintenance);
        this.configurations = Objects.requireNonNull(configurations);
        this.availabilities = Objects.requireNonNull(availabilities);
        this.overrides = Objects.requireNonNull(overrides);
        this.courses = Objects.requireNonNull(courses);
        this.levels = Objects.requireNonNull(levels);
    }

    public FinalValidationResult validate(int timetableId) {
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("Draft validation must run in the publication transaction");
        }
        Timetable draft = timetables.findById(timetableId).orElse(null);
        if (draft == null) return failed("Draft timetable does not exist");
        if (draft.status() != TimetableStatus.Draft) return failed("Only a Draft timetable can be published");
        if (draft.semester() == null || draft.semester().semesterId() == null) return incomplete("Draft semester evidence is missing");
        var configuration = configurations.findActive().orElse(null);
        if (configuration == null || configuration.studyDays().isEmpty() || configuration.startTimes().isEmpty()) {
            return incomplete("Active study-day and start-time configuration is required");
        }

        List<Session> draftSessions = sessions.findByTimetableId(timetableId);
        List<SessionOccurrence> draftOccurrences = occurrences.findByTimetableId(timetableId);
        if (draftSessions.isEmpty()) return incomplete("Draft has no Sessions; required timetable completeness cannot be established");
        Map<Integer, List<SessionOccurrence>> occurrencesBySession = new HashMap<>();
        for (SessionOccurrence occurrence : draftOccurrences) {
            occurrencesBySession.computeIfAbsent(occurrence.sessionId(), ignored -> new ArrayList<>()).add(occurrence);
        }
        for (Session session : draftSessions) {
            List<SessionOccurrence> sessionOccurrences = occurrencesBySession
                    .getOrDefault(session.sessionId(), List.of());
            if (sessionOccurrences.isEmpty()) {
                return incomplete("Draft Session " + session.sessionId() + " has no dated occurrences");
            }
            if (session.recurrenceType() == com.unical.model.RecurrenceType.Weekly) {
                List<LocalDateTime> generationTimes = sessionOccurrences.stream()
                        .map(SessionOccurrence::createdAt).distinct().toList();
                if (generationTimes.size() != 1) {
                    return incomplete("Draft Session " + session.sessionId()
                            + " has ambiguous occurrence-generation timestamps");
                }
                LocalDateTime generatedAt = generationTimes.getFirst();
                List<LocalDate> expectedDates = DraftSessionCreationService.occurrenceDates(
                                draft, session.dayOfWeek(), session.weeklyStartTime(),
                                generatedAt.toLocalDate(), generatedAt).stream()
                        .map(SessionOccurrence::occurrenceDate).toList();
                List<LocalDate> persistedDates = sessionOccurrences.stream()
                        .map(SessionOccurrence::occurrenceDate).sorted().toList();
                if (expectedDates.isEmpty() || !persistedDates.equals(expectedDates)) {
                    return incomplete("Draft Session " + session.sessionId()
                            + " does not contain its complete weekly occurrence sequence");
                }
            } else if (sessionOccurrences.size() != 1) {
                return failed("One-time Draft Session " + session.sessionId()
                        + " must have exactly one dated occurrence");
            }
        }
        if (draftOccurrences.isEmpty()) return incomplete("Draft has no dated occurrences");
        if (draftOccurrences.stream().anyMatch(o -> o.status() != OccurrenceStatus.Scheduled)) {
            return failed("Draft occurrences must be Scheduled before publication");
        }
        if (draftOccurrences.stream().anyMatch(o -> o.occurrenceDate().isBefore(draft.semester().startDate())
                || o.occurrenceDate().isAfter(draft.semester().endDate()))) {
            return failed("A Draft occurrence is outside its semester");
        }
        for (Session session : draftSessions) {
            if (session.recurrenceType() == com.unical.model.RecurrenceType.Weekly) {
                for (SessionOccurrence occurrence : draftOccurrences.stream()
                        .filter(o -> Objects.equals(o.sessionId(), session.sessionId())).toList()) {
                    if (occurrence.occurrenceDate().getDayOfWeek() == java.time.DayOfWeek.FRIDAY
                            || !session.dayOfWeek().name().equals(occurrence.occurrenceDate().getDayOfWeek().name())
                            || !session.weeklyStartTime().equals(occurrence.startTime())) {
                        return failed("Weekly occurrence does not match its Session weekday and start time");
                    }
                }
            }
        }

        List<TeachingAssignment> allAssignments = assignments.findAll();
        Map<Integer, AssignmentLink> links = new HashMap<>();
        for (TeachingAssignment assignment : allAssignments) {
            for (TeachingAssignmentGroup link : assignment.groups()) {
                if (links.put(link.assignmentGroupId(), new AssignmentLink(assignment, link)) != null) {
                    return incomplete("An assignment-group link maps to multiple Teaching Assignments");
                }
            }
        }
        List<Session> comparedSessions = new ArrayList<>(draftSessions);
        List<SessionOccurrence> comparedOccurrences = new ArrayList<>(draftOccurrences);
        List<Timetable> publishedTimetables = timetables.findAll().stream()
                .filter(t -> t.status() == TimetableStatus.Published)
                .filter(t -> !t.semester().endDate().isBefore(draft.semester().startDate())
                        && !t.semester().startDate().isAfter(draft.semester().endDate())).toList();
        for (Timetable published : publishedTimetables) {
            comparedSessions.addAll(sessions.findByTimetableId(published.timetableId()));
            comparedOccurrences.addAll(occurrences.findByTimetableId(published.timetableId()));
        }
        for (SessionOccurrence occurrence : comparedOccurrences) {
            if (occurrence.status() == OccurrenceStatus.Scheduled
                    && allocations.findActiveByOccurrenceId(occurrence.occurrenceId()).isEmpty()) {
                return incomplete("Scheduled occurrence " + occurrence.occurrenceId()
                        + " has no confirmed active Resource Allocation");
            }
        }
        Map<Integer, Integer> overrideMap = new HashMap<>();
        for (OccurrenceInstructorAssignment override : overrides.findCurrentByTimetableId(timetableId)) {
            overrideMap.put(override.occurrenceId(), override.instructorId());
        }
        for (Timetable published : publishedTimetables) {
            for (OccurrenceInstructorAssignment override : overrides.findCurrentByTimetableId(published.timetableId())) {
                overrideMap.put(override.occurrenceId(), override.instructorId());
            }
        }

        for (Session session : draftSessions) {
            AssignmentLink link = links.get(session.assignmentGroupId());
            if (link == null || link.assignment().status() != AssignmentStatus.Approved) {
                return failed("Draft Session " + session.sessionId() + " has no Approved Teaching Assignment");
            }
            StudentGroup group = groups.findById(link.group().groupId()).orElse(null);
            if (group == null || !group.active()) return failed("Draft Session references a missing or inactive Student Group");
            Course course = courses.findById(link.assignment().courseId()).filter(Course::active).orElse(null);
            if (course == null) return failed("Draft Session references a missing or inactive Course");
            if (levels.findById(link.assignment().academicLevelId()).filter(value -> value.active()).isEmpty()) {
                return failed("Draft Session references a missing or inactive Academic Level");
            }
            if (link.assignment().semesterId() != draft.semester().semesterId()
                    || group.academicLevelId() != link.assignment().academicLevelId()
                    || group.departmentId() != course.departmentId()) {
                return failed("Draft Session academic references do not match its Approved Teaching Assignment");
            }
            List<SessionOccurrence> sessionOccurrences = occurrencesBySession
                    .getOrDefault(session.sessionId(), List.of());
            for (SessionOccurrence occurrence : sessionOccurrences) {
                ResourceAllocation allocation = allocations.findActiveByOccurrenceId(occurrence.occurrenceId()).orElse(null);
                if (allocation == null) return failed("Occurrence " + occurrence.occurrenceId() + " has no confirmed active Resource Allocation");
                Resource resource = resources.findById(allocation.resourceId()).orElse(null);
                if (resource == null) return failed("Occurrence allocation references a missing Resource");
                List<ResourceAllocation> resourceAllocations = allocations.findByResourceId(resource.resourceId());
                Map<Integer, SessionOccurrence> allocationOccurrences = new HashMap<>();
                for (ResourceAllocation candidate : resourceAllocations) {
                    if (candidate.status() == AllocationStatus.Active) {
                        occurrences.findById(candidate.occurrenceId()).ifPresent(o -> allocationOccurrences.put(o.occurrenceId(), o));
                    }
                }
                try {
                    resourceRules.validateResource(link.assignment(), group, resource, List.of(occurrence),
                            maintenance.findByResourceId(resource.resourceId()), resourceAllocations,
                            allocationOccurrences, configuration);
                } catch (IllegalArgumentException e) {
                    return failed(e.getMessage());
                }
                int effectiveInstructor = overrideMap.getOrDefault(occurrence.occurrenceId(), link.assignment().instructorId());
                List<WeeklyAvailability> versions = availabilities.findVersionsByInstructorId(effectiveInstructor);
                if (versions.isEmpty()) return incomplete("Availability evidence is missing for instructor " + effectiveInstructor);
                var availability = FinalSchedulingValidator.validateInstructorAvailability(
                        Map.of(effectiveInstructor, versions), overrideMap, link.assignment().instructorId(), List.of(occurrence));
                if (availability.outcome() != FinalValidationResult.Outcome.VALID) return availability;
                FinalSchedulingValidator.ResourceEvidence evidence = new FinalSchedulingValidator.ResourceEvidence(
                        link.assignment(), group, resource, maintenance.findByResourceId(resource.resourceId()),
                        resourceAllocations, allocationOccurrences, configuration, draft.semester(),
                        Map.of(effectiveInstructor, versions), session, comparedSessions, comparedOccurrences,
                        allAssignments, overrideMap);
                var conflict = FinalSchedulingValidator.validateTimetableConflicts(null, List.of(occurrence), evidence);
                if (conflict.outcome() != FinalValidationResult.Outcome.VALID) return conflict;
            }
        }
        return valid();
    }

    private static FinalValidationResult valid() { return new FinalValidationResult(FinalValidationResult.Outcome.VALID, List.of()); }
    private static FinalValidationResult failed(String message) { return new FinalValidationResult(FinalValidationResult.Outcome.FAILED, List.of(message)); }
    private static FinalValidationResult incomplete(String message) { return new FinalValidationResult(FinalValidationResult.Outcome.INCOMPLETE, List.of(message)); }
    private record AssignmentLink(TeachingAssignment assignment, TeachingAssignmentGroup group) { }
}
