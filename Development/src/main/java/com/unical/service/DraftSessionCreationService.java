package com.unical.service;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcTransactionManager;
import com.unical.model.*;
import com.unical.repository.*;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/** Creates a weekly Session and all of its Draft scheduling records atomically. */
public final class DraftSessionCreationService {
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private final TimetableRepository timetables;
    private final TeachingAssignmentRepository assignments;
    private final StudentGroupRepository groups;
    private final CourseRepository courses;
    private final AcademicLevelRepository levels;
    private final SchedulingConfigurationRepository configurations;
    private final ResourceRepository resources;
    private final MaintenancePeriodRepository maintenance;
    private final WeeklyAvailabilityRepository availabilities;
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final ResourceAllocationRepository allocations;
    private final OccurrenceInstructorAssignmentRepository overrides;
    private final AuditLogRepository auditLogs;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final Clock clock;
    private final ResourceChangeSubmissionValidator resourceRules = new ResourceChangeSubmissionValidator();

    public DraftSessionCreationService(DatabaseConfig config, AuthorizationService authorization) {
        this(config, authorization, new JdbcTransactionManager(config), Clock.system(CAIRO));
    }

    public DraftSessionCreationService(DatabaseConfig config, AuthorizationService authorization,
                                       JdbcTransactionManager transactions, Clock clock) {
        Objects.requireNonNull(config, "config");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock").withZone(CAIRO);
        timetables = new TimetableRepository(config);
        assignments = new TeachingAssignmentRepository(config);
        groups = new StudentGroupRepository(config);
        courses = new CourseRepository(config);
        levels = new AcademicLevelRepository(config);
        configurations = new SchedulingConfigurationRepository(config);
        resources = new ResourceRepository(config);
        maintenance = new MaintenancePeriodRepository(config);
        availabilities = new WeeklyAvailabilityRepository(config);
        sessions = new SessionRepository(config);
        occurrences = new SessionOccurrenceRepository(config);
        allocations = new ResourceAllocationRepository(config);
        overrides = new OccurrenceInstructorAssignmentRepository(config);
        auditLogs = new AuditLogRepository(config);
    }

    /**
     * Rechecks all submitted identifiers and scheduling evidence in a serializable transaction.
     * No identity or audit actor is accepted from the caller.
     */
    public CreatedSession createWeeklySession(int timetableId, int expectedSemesterId,
                                               int assignmentGroupId,
                                               DayOfWeek day, java.time.LocalTime startTime,
                                               int resourceId) {
        Admin actor = requireAdmin();
        if (timetableId <= 0 || expectedSemesterId <= 0 || assignmentGroupId <= 0 || resourceId <= 0) {
            throw new IllegalArgumentException("Select a valid Draft, approved assignment group, and resource.");
        }
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(startTime, "startTime");
        return transactions.executeSerializable(() -> {
            // Match publication's shared Semester-first lock order; only then read this version.
            timetables.lockSemesterForScheduleChange(expectedSemesterId);
            Timetable draft = timetables.findById(timetableId)
                    .orElseThrow(() -> new IllegalArgumentException("The selected timetable no longer exists."));
            if (!Objects.equals(draft.semester().semesterId(), expectedSemesterId)) {
                throw new IllegalArgumentException("The selected Draft no longer belongs to the chosen Semester.");
            }
            if (draft.status() != TimetableStatus.Draft) {
                throw new IllegalStateException("Sessions can be added only to a Draft timetable.");
            }
            if (draft.semester().semesterId() == null) {
                throw new IllegalStateException("The selected Draft has no persisted Semester.");
            }
            // Read the injected Cairo clock after lock acquisition so a waiting save cannot
            // generate an occurrence whose date/time has already passed by persistence time.
            LocalDate today = LocalDate.now(clock);
            LocalDateTime now = LocalDateTime.now(clock);

            AssignmentLink selected = resolveApprovedAssignmentGroup(assignmentGroupId, draft.semester().semesterId());
            StudentGroup group = groups.findById(selected.link().groupId())
                    .filter(StudentGroup::active)
                    .orElseThrow(() -> new IllegalArgumentException("The selected Student Group is missing or inactive."));
            Course course = courses.findById(selected.assignment().courseId())
                    .filter(Course::active)
                    .orElseThrow(() -> new IllegalArgumentException("The approved assignment Course is missing or inactive."));
            if (levels.findById(selected.assignment().academicLevelId()).filter(AcademicLevel::active).isEmpty()) {
                throw new IllegalArgumentException("The approved assignment Academic Level is missing or inactive.");
            }
            if (group.academicLevelId() != selected.assignment().academicLevelId()
                    || group.departmentId() != course.departmentId()) {
                throw new IllegalArgumentException("The assignment, Course, and Student Group are inconsistent.");
            }

            SchedulingConfiguration configuration = configurations.findActive()
                    .orElseThrow(() -> new IllegalStateException("An active Scheduling Configuration is required."));
            if (configuration.studyDays().stream().noneMatch(value -> value.day() == day)) {
                throw new IllegalArgumentException("The selected day is not a configured study day.");
            }
            if (configuration.startTimes().stream().noneMatch(value -> value.startTime().equals(startTime))) {
                throw new IllegalArgumentException("The selected start time is not configured.");
            }

            List<SessionOccurrence> candidates = occurrenceDates(draft, day, startTime, today, now);
            if (candidates.isEmpty()) {
                throw new IllegalArgumentException("No matching study day remains today or later within this Semester.");
            }
            Resource resource = resources.findById(resourceId)
                    .orElseThrow(() -> new IllegalArgumentException("The selected Resource no longer exists."));

            Session candidateSession = new Session(null, timetableId, assignmentGroupId,
                    RecurrenceType.Weekly, day, startTime);
            validateSchedule(draft, candidateSession, selected.assignment(), group, resource,
                    candidates, configuration);

            int sessionId = sessions.insert(candidateSession);
            for (SessionOccurrence candidate : candidates) {
                SessionOccurrence persisted = new SessionOccurrence(null, sessionId,
                        candidate.occurrenceDate(), startTime, OccurrenceStatus.Scheduled, now);
                int occurrenceId = occurrences.insert(persisted);
                allocations.insert(new ResourceAllocation(null, occurrenceId, resourceId,
                        now, null, AllocationStatus.Active));
            }
            auditLogs.insert(new AuditLog(null, actor.userId(), "CreateDraftSession", "Session",
                    sessionId, null, "timetableId=" + timetableId + "; assignmentGroupId="
                            + assignmentGroupId + "; courseId=" + course.courseId()
                            + "; groupId=" + group.groupId() + "; day=" + day.databaseValue()
                            + "; startTime=" + startTime + "; resourceId=" + resourceId
                            + "; durationMinutes=120; occurrenceCount=" + candidates.size(), now));
            return new CreatedSession(sessionId, candidates.size());
        });
    }

    static List<SessionOccurrence> occurrenceDates(Timetable timetable, DayOfWeek day,
                                                    java.time.LocalTime startTime,
                                                    LocalDate today, LocalDateTime createdAt) {
        LocalDate first = timetable.semester().startDate().isAfter(today)
                ? timetable.semester().startDate() : today;
        List<SessionOccurrence> generated = new ArrayList<>();
        for (LocalDate date = first; !date.isAfter(timetable.semester().endDate()); date = date.plusDays(1)) {
            boolean notPastAtCurrentDay = !date.equals(today) || !startTime.isBefore(createdAt.toLocalTime());
            if (toModelDay(date.getDayOfWeek()) == day && notPastAtCurrentDay) {
                generated.add(new SessionOccurrence(-generated.size() - 1, -1, date,
                        startTime, OccurrenceStatus.Scheduled, createdAt));
            }
        }
        return List.copyOf(generated);
    }

    private void validateSchedule(Timetable draft, Session candidateSession,
                                  TeachingAssignment assignment, StudentGroup group, Resource resource,
                                  List<SessionOccurrence> candidates, SchedulingConfiguration configuration) {
        if (assignment.status() != AssignmentStatus.Approved
                || assignment.semesterId() != draft.semester().semesterId()) {
            throw new IllegalArgumentException("The selected Teaching Assignment is not Approved for this Semester.");
        }
        if (candidates.stream().anyMatch(value -> value.occurrenceDate().isBefore(draft.semester().startDate())
                || value.occurrenceDate().isAfter(draft.semester().endDate()))) {
            throw new IllegalArgumentException("A generated occurrence falls outside the Semester.");
        }
        List<Session> allTimetableSessions = sessions.findByTimetableId(draft.timetableId());
        List<SessionOccurrence> allTimetableOccurrences = occurrences.findByTimetableId(draft.timetableId());
        List<Timetable> overlappingPublished = timetables.findAll().stream()
                .filter(value -> value.status() == TimetableStatus.Published)
                .filter(value -> !value.semester().endDate().isBefore(draft.semester().startDate())
                        && !value.semester().startDate().isAfter(draft.semester().endDate()))
                .toList();
        for (Timetable published : overlappingPublished) {
            allTimetableSessions = append(allTimetableSessions, sessions.findByTimetableId(published.timetableId()));
            allTimetableOccurrences = append(allTimetableOccurrences,
                    occurrences.findByTimetableId(published.timetableId()));
        }
        allTimetableSessions = append(allTimetableSessions, List.of(candidateSession));

        List<ResourceAllocation> resourceAllocations = allocations.findByResourceId(resource.resourceId());
        Map<Integer, SessionOccurrence> allocationOccurrences = new HashMap<>();
        for (ResourceAllocation allocation : resourceAllocations) {
            if (allocation.status() == AllocationStatus.Active) {
                occurrences.findById(allocation.occurrenceId())
                        .ifPresent(value -> allocationOccurrences.put(value.occurrenceId(), value));
            }
        }
        List<MaintenancePeriod> periods = maintenance.findByResourceId(resource.resourceId());
        resourceRules.validateResource(assignment, group, resource, candidates, periods,
                resourceAllocations, allocationOccurrences, configuration);

        List<WeeklyAvailability> instructorVersions = availabilities.findVersionsByInstructorId(assignment.instructorId());
        FinalValidationResult availability = FinalSchedulingValidator.validateInstructorAvailability(
                Map.of(assignment.instructorId(), instructorVersions), Map.of(),
                assignment.instructorId(), candidates);
        requireValid(availability);

        List<TeachingAssignment> allAssignments = assignments.findAll();
        Map<Integer, Integer> instructorOverrides = new HashMap<>();
        for (Timetable target : append(overlappingPublished, List.of(draft))) {
            overrides.findCurrentByTimetableId(target.timetableId()).forEach(value ->
                    instructorOverrides.put(value.occurrenceId(), value.instructorId()));
        }
        FinalSchedulingValidator.ResourceEvidence evidence = new FinalSchedulingValidator.ResourceEvidence(
                assignment, group, resource, periods, resourceAllocations, allocationOccurrences,
                configuration, draft.semester(), Map.of(assignment.instructorId(), instructorVersions),
                candidateSession, allTimetableSessions, allTimetableOccurrences, allAssignments,
                instructorOverrides);
        requireValid(FinalSchedulingValidator.validateTimetableConflicts(null, candidates, evidence));
    }

    private AssignmentLink resolveApprovedAssignmentGroup(int assignmentGroupId, int semesterId) {
        List<TeachingAssignment> matching = assignments.findAll().stream()
                .filter(value -> value.status() == AssignmentStatus.Approved)
                .filter(value -> value.semesterId() == semesterId)
                .filter(value -> value.groups().stream().anyMatch(link ->
                        Objects.equals(link.assignmentGroupId(), assignmentGroupId)))
                .toList();
        if (matching.size() != 1) {
            throw new IllegalArgumentException(matching.isEmpty()
                    ? "Select a group linked to an Approved Teaching Assignment for this Semester."
                    : "The selected assignment-group link is ambiguous.");
        }
        TeachingAssignment assignment = matching.getFirst();
        TeachingAssignmentGroup link = assignment.groups().stream()
                .filter(value -> Objects.equals(value.assignmentGroupId(), assignmentGroupId))
                .findFirst().orElseThrow();
        return new AssignmentLink(assignment, link);
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForUserManagement();
        if (!(actor instanceof Admin admin) || admin.userId() == null) {
            throw new SecurityException("A persisted authenticated Admin is required to add a Session.");
        }
        return admin;
    }

    private static DayOfWeek toModelDay(java.time.DayOfWeek value) {
        return switch (value) {
            case SATURDAY -> DayOfWeek.SATURDAY;
            case SUNDAY -> DayOfWeek.SUNDAY;
            case MONDAY -> DayOfWeek.MONDAY;
            case TUESDAY -> DayOfWeek.TUESDAY;
            case WEDNESDAY -> DayOfWeek.WEDNESDAY;
            case THURSDAY -> DayOfWeek.THURSDAY;
            case FRIDAY -> null;
        };
    }

    private static void requireValid(FinalValidationResult result) {
        if (result.outcome() != FinalValidationResult.Outcome.VALID) {
            throw new IllegalArgumentException("Scheduling validation " + result.outcome() + ": "
                    + String.join("; ", result.reasons()));
        }
    }

    private static <T> List<T> append(List<T> left, List<T> right) {
        List<T> result = new ArrayList<>(left);
        result.addAll(right);
        return List.copyOf(result);
    }

    private record AssignmentLink(TeachingAssignment assignment, TeachingAssignmentGroup link) { }
    public record CreatedSession(int sessionId, int occurrenceCount) { }
}
