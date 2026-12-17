package com.unical.service;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcTransactionManager;
import com.unical.model.*;
import com.unical.repository.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;

/** Admin-only atomic operations on Published timetable occurrences. */
public final class AdminPublishedScheduleService {
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final TimetableRepository timetables;
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final TeachingAssignmentRepository assignments;
    private final CourseRepository courses;
    private final AcademicLevelRepository levels;
    private final StudentGroupRepository groups;
    private final ResourceRepository resources;
    private final ResourceAllocationRepository allocations;
    private final MaintenancePeriodRepository maintenance;
    private final SchedulingConfigurationRepository configurations;
    private final WeeklyAvailabilityRepository availabilities;
    private final OccurrenceInstructorAssignmentRepository instructorAssignments;
    private final StudentGroupMembershipRepository memberships;
    private final AuditLogRepository audit;
    private final NotificationRepository notifications;
    private final ResourceChangeSubmissionValidator resourceRules = new ResourceChangeSubmissionValidator();

    public AdminPublishedScheduleService(DatabaseConfig config, AuthorizationService authorization) {
        this(config, authorization, new JdbcTransactionManager(config));
    }

    public AdminPublishedScheduleService(DatabaseConfig config, AuthorizationService authorization,
                                         JdbcTransactionManager transactions) {
        this.authorization = Objects.requireNonNull(authorization);
        this.transactions = Objects.requireNonNull(transactions);
        timetables = new TimetableRepository(config); sessions = new SessionRepository(config);
        occurrences = new SessionOccurrenceRepository(config); assignments = new TeachingAssignmentRepository(config);
        courses = new CourseRepository(config); levels = new AcademicLevelRepository(config);
        groups = new StudentGroupRepository(config); resources = new ResourceRepository(config);
        allocations = new ResourceAllocationRepository(config); maintenance = new MaintenancePeriodRepository(config);
        configurations = new SchedulingConfigurationRepository(config); availabilities = new WeeklyAvailabilityRepository(config);
        instructorAssignments = new OccurrenceInstructorAssignmentRepository(config);
        memberships = new StudentGroupMembershipRepository(config); audit = new AuditLogRepository(config);
        notifications = new NotificationRepository(config);
    }

    /** Creates a one-time official Session with its occurrence and allocation. */
    public int createPublishedOccurrence(int timetableId, int assignmentGroupId, LocalDate date,
                                         LocalTime startTime, int resourceId) {
        Admin admin = requireAdmin();
        return transactions.executeSerializable(() -> {
            Timetable timetable = requirePublishedTimetable(timetableId);
            timetables.lockSemesterForScheduleChange(timetable.semester().semesterId());
            timetable = requirePublishedTimetable(timetableId);
            TeachingAssignment assignment = approvedAssignmentForLink(assignmentGroupId);
            Session proposedSession = new Session(-1, timetableId, assignmentGroupId,
                    RecurrenceType.OneTime, null, null);
            SessionOccurrence proposed = new SessionOccurrence(-1, -1, date, startTime,
                    OccurrenceStatus.Scheduled, LocalDateTime.now(CAIRO));
            validateSchedule(timetable, proposedSession, assignment, List.of(proposed),
                    Map.of(-1, resourceId), Map.of());
            int sessionId = sessions.insert(new Session(null, timetableId, assignmentGroupId,
                    RecurrenceType.OneTime, null, null));
            SessionOccurrence official = new SessionOccurrence(null, sessionId, date, startTime,
                    OccurrenceStatus.Scheduled, proposed.createdAt());
            int occurrenceId = occurrences.insert(official);
            allocations.insert(new ResourceAllocation(null, occurrenceId, resourceId, LocalDateTime.now(CAIRO),
                    null, AllocationStatus.Active));
            insertHistory(admin, sessionId, occurrenceId, "AdminCreateOccurrence", "resourceId=" + resourceId,
                    "date=" + date + ";startTime=" + startTime + ";resourceId=" + resourceId);
            SessionOccurrence persisted = new SessionOccurrence(occurrenceId, sessionId, date, startTime,
                    OccurrenceStatus.Scheduled, official.createdAt());
            notifyAffected(assignment.instructorId(), assignmentGroupId, timetable, persisted, "Published session added",
                    "A session was added to the Published timetable.", "PublishedSessionCreated");
            writeAudit(admin, "CreatePublishedOccurrence", timetableId, null,
                    "sessionId=" + sessionId + ";occurrenceId=" + occurrenceId);
            return occurrenceId;
        });
    }

    /** Changes only one dated occurrence; its identity and all other series occurrences are preserved. */
    public void modifyPublishedOccurrence(int occurrenceId, LocalDate date, LocalTime startTime, int resourceId) {
        Admin admin = requireAdmin();
        transactions.executeSerializable(() -> {
            Loaded loaded = loadOccurrence(occurrenceId);
            timetables.lockSemesterForScheduleChange(loaded.timetable().semester().semesterId());
            loaded = loadOccurrence(occurrenceId);
            requireNotPast(loaded.occurrence());
            if (loaded.occurrence().status() != OccurrenceStatus.Scheduled)
                throw new IllegalStateException("Only Scheduled occurrences may be modified");
            SessionOccurrence changed = new SessionOccurrence(occurrenceId, loaded.occurrence().sessionId(),
                    date, startTime, loaded.occurrence().status(), loaded.occurrence().createdAt());
            validateSchedule(loaded.timetable(), loaded.session(), loaded.assignment(), List.of(changed),
                    Map.of(occurrenceId, resourceId), Map.of());
            ResourceAllocation old = allocations.findActiveByOccurrenceId(occurrenceId)
                    .orElseThrow(() -> new IllegalStateException("Expected active allocation is missing"));
            occurrences.update(changed);
            if (old.resourceId() != resourceId) {
                allocations.release(old.allocationId(), LocalDateTime.now(CAIRO));
                allocations.insert(new ResourceAllocation(null, occurrenceId, resourceId,
                        LocalDateTime.now(CAIRO), null, AllocationStatus.Active));
            }
            insertHistory(admin, loaded.session().sessionId(), occurrenceId, "AdminModifyOccurrence",
                    values(loaded.occurrence(), old.resourceId()), values(changed, resourceId));
            notifyAffected(effectiveInstructor(occurrenceId, loaded.assignment().instructorId()),
                    loaded.session().assignmentGroupId(), loaded.timetable(), changed, "Published session updated",
                    "A published session occurrence was updated.", "PublishedSessionUpdated");
            writeAudit(admin, "ModifyPublishedOccurrence", occurrenceId,
                    values(loaded.occurrence(), old.resourceId()), values(changed, resourceId));
            return null;
        });
    }

    /** Cancels one occurrence and releases only its own active allocation. */
    public void cancelPublishedOccurrence(int occurrenceId) {
        Admin admin = requireAdmin();
        transactions.executeSerializable(() -> {
            Loaded loaded = loadOccurrence(occurrenceId);
            timetables.lockSemesterForScheduleChange(loaded.timetable().semester().semesterId());
            loaded = loadOccurrence(occurrenceId);
            requireNotPast(loaded.occurrence());
            if (loaded.occurrence().status() != OccurrenceStatus.Scheduled) {
                throw new IllegalStateException("Only Scheduled occurrences may be cancelled");
            }
            ResourceAllocation allocation = allocations.findActiveByOccurrenceId(occurrenceId)
                    .orElseThrow(() -> new IllegalStateException("Expected active allocation is missing"));
            SessionOccurrence cancelled = new SessionOccurrence(occurrenceId, loaded.session().sessionId(),
                    loaded.occurrence().occurrenceDate(), loaded.occurrence().startTime(),
                    OccurrenceStatus.Cancelled, loaded.occurrence().createdAt());
            occurrences.update(cancelled);
            allocations.release(allocation.allocationId(), LocalDateTime.now(CAIRO));
            insertHistory(admin, loaded.session().sessionId(), occurrenceId, "AdminCancelOccurrence",
                    values(loaded.occurrence(), allocation.resourceId()), values(cancelled, allocation.resourceId()));
            notifyAffected(effectiveInstructor(occurrenceId, loaded.assignment().instructorId()),
                    loaded.session().assignmentGroupId(), loaded.timetable(), cancelled, "Published session cancelled",
                    "A published session occurrence was cancelled.", "PublishedSessionCancelled");
            writeAudit(admin, "CancelPublishedOccurrence", occurrenceId,
                    values(loaded.occurrence(), allocation.resourceId()), values(cancelled, allocation.resourceId()));
            return null;
        });
    }

    public void reassignOccurrence(int occurrenceId, int newInstructorId) {
        reassign(occurrenceId, newInstructorId, false);
    }

    public void reassignSeries(int sessionId, int newInstructorId) {
        reassign(sessionId, newInstructorId, true);
    }

    private void reassign(int id, int newInstructorId, boolean series) {
        Admin admin = requireAdmin();
        transactions.executeSerializable(() -> {
            Loaded anchor;
            List<SessionOccurrence> current;
            if (series) {
                Session session = sessions.findById(id).orElseThrow(() -> new IllegalArgumentException("Session does not exist"));
                Timetable timetable = requirePublishedTimetable(session.timetableId());
                timetables.lockSemesterForScheduleChange(timetable.semester().semesterId());
                session = sessions.findById(id).orElseThrow(() -> new IllegalArgumentException("Session does not exist"));
                timetable = requirePublishedTimetable(session.timetableId());
                TeachingAssignment assignment = approvedAssignmentForLink(session.assignmentGroupId());
                anchor = new Loaded(timetable, session, assignment, null);
                LocalDate today = LocalDate.now(CAIRO);
                current = occurrences.findBySessionId(id).stream()
                        .filter(o -> o.status() == OccurrenceStatus.Scheduled
                                && !LocalDateTime.of(o.occurrenceDate(), o.startTime()).isBefore(LocalDateTime.now(CAIRO)))
                        .toList();
            } else {
                anchor = loadOccurrence(id);
                timetables.lockSemesterForScheduleChange(anchor.timetable().semester().semesterId());
                anchor = loadOccurrence(id);
                requireNotPast(anchor.occurrence());
                current = List.of(anchor.occurrence());
            }
            if (current.isEmpty()) throw new IllegalArgumentException("No eligible Scheduled occurrences are in scope");
            TeachingAssignment newAssignment = approvedAssignmentForInstructor(anchor.assignment(),
                    anchor.session().assignmentGroupId(), newInstructorId);
            if (newAssignment == null) throw new IllegalArgumentException("New instructor lacks an Approved Teaching Assignment for this Course and Group");
            Course course = courses.findById(anchor.assignment().courseId()).filter(Course::active)
                    .orElseThrow(() -> new IllegalStateException("Session Course is missing or inactive"));
            if (levels.findById(anchor.assignment().academicLevelId()).filter(AcademicLevel::active).isEmpty())
                throw new IllegalStateException("Session Academic Level is missing or inactive");
            int anchorAssignmentGroupId = anchor.session().assignmentGroupId();
            TeachingAssignmentGroup link = anchor.assignment().groups().stream()
                    .filter(g -> Objects.equals(g.assignmentGroupId(), anchorAssignmentGroupId))
                    .findFirst().orElseThrow(() -> new IllegalStateException("Session assignment group is inconsistent"));
            StudentGroup group = groups.findById(link.groupId()).filter(StudentGroup::active)
                    .orElseThrow(() -> new IllegalStateException("Session group is missing or inactive"));
            if (newAssignment.semesterId() != anchor.timetable().semester().semesterId()
                    || newAssignment.academicLevelId() != group.academicLevelId()
                    || course.departmentId() != group.departmentId())
                throw new IllegalArgumentException("New instructor assignment does not match the Session academic references");
            Map<Integer, Integer> proposedInstructors = new HashMap<>();
            current.forEach(o -> proposedInstructors.put(o.occurrenceId(), newInstructorId));
            Map<Integer, Integer> resourceIds = new HashMap<>();
            for (SessionOccurrence occurrence : current) {
                ResourceAllocation allocation = allocations.findActiveByOccurrenceId(occurrence.occurrenceId())
                        .orElseThrow(() -> new IllegalStateException("Active allocation is missing"));
                resourceIds.put(occurrence.occurrenceId(), allocation.resourceId());
            }
            validateSchedule(anchor.timetable(), anchor.session(), anchor.assignment(), current,
                    resourceIds, proposedInstructors);
            LocalDateTime now = LocalDateTime.now(CAIRO);
            for (SessionOccurrence occurrence : current) {
                int previousInstructor = effectiveInstructor(occurrence.occurrenceId(), anchor.assignment().instructorId());
                if (previousInstructor == newInstructorId) continue;
                instructorAssignments.findCurrentByOccurrenceId(occurrence.occurrenceId()).ifPresent(existing ->
                        instructorAssignments.endCurrentAssignment(existing.occurrenceInstructorId()));
                instructorAssignments.insert(new OccurrenceInstructorAssignment(null, occurrence.occurrenceId(),
                        newInstructorId, true, now));
                insertHistory(admin, anchor.session().sessionId(), occurrence.occurrenceId(),
                        "AdminReassignInstructor", "instructorId=" + previousInstructor,
                        "instructorId=" + newInstructorId);
                notifyAffected(newInstructorId, anchor.session().assignmentGroupId(), anchor.timetable(), occurrence,
                        "Instructor reassigned", "A session occurrence was assigned to you.",
                        "InstructorReassigned");
                if (previousInstructor != newInstructorId) notifyAffected(previousInstructor,
                        anchor.session().assignmentGroupId(), anchor.timetable(), occurrence,
                        "Instructor reassigned", "A session occurrence was reassigned to another instructor.",
                        "InstructorReassigned");
            }
            writeAudit(admin, series ? "ReassignSessionSeriesInstructor" : "ReassignOccurrenceInstructor",
                    id, "scope=" + (series ? "Series" : "OneOccurrence"), "instructorId=" + newInstructorId);
            return null;
        });
    }

    private void validateSchedule(Timetable timetable, Session target, TeachingAssignment baseAssignment,
                                  List<SessionOccurrence> affected, Map<Integer, Integer> resourceByOccurrence,
                                  Map<Integer, Integer> instructorOverrides) {
        if (timetable.status() != TimetableStatus.Published) throw new IllegalStateException("Target timetable is not Published");
        if (affected.stream().anyMatch(o -> LocalDateTime.of(o.occurrenceDate(), o.startTime())
                .isBefore(LocalDateTime.now(CAIRO)))) throw new IllegalArgumentException("Past occurrences cannot be changed");
        var configuration = configurations.findActive().orElseThrow(() -> new IllegalStateException("Scheduling configuration is missing"));
        List<TeachingAssignment> allAssignments = assignments.findAll();
        TeachingAssignmentGroup baseLink = baseAssignment.groups().stream()
                .filter(g -> Objects.equals(g.assignmentGroupId(), target.assignmentGroupId())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Session assignment group is inconsistent"));
        StudentGroup group = groups.findById(baseLink.groupId()).filter(StudentGroup::active)
                .orElseThrow(() -> new IllegalStateException("Session group is missing or inactive"));
        Course course = courses.findById(baseAssignment.courseId()).filter(Course::active)
                .orElseThrow(() -> new IllegalStateException("Session Course is missing or inactive"));
        if (levels.findById(baseAssignment.academicLevelId()).filter(AcademicLevel::active).isEmpty())
            throw new IllegalStateException("Session Academic Level is missing or inactive");
        if (baseAssignment.status() != AssignmentStatus.Approved
                || baseAssignment.semesterId() != timetable.semester().semesterId()
                || baseAssignment.academicLevelId() != group.academicLevelId()
                || course.departmentId() != group.departmentId())
            throw new IllegalArgumentException("Session academic references do not match an Approved Teaching Assignment");
        List<Timetable> relatedPublished = timetables.findAll().stream()
                .filter(t -> t.status() == TimetableStatus.Published
                        && !t.semester().endDate().isBefore(timetable.semester().startDate())
                        && !t.semester().startDate().isAfter(timetable.semester().endDate())).toList();
        List<Session> comparisonSessions = new ArrayList<>();
        List<SessionOccurrence> comparisonOccurrences = new ArrayList<>();
        Map<Integer, Integer> currentOverrides = new HashMap<>();
        for (Timetable published : relatedPublished) {
            comparisonSessions.addAll(sessions.findByTimetableId(published.timetableId()));
            comparisonOccurrences.addAll(occurrences.findByTimetableId(published.timetableId()));
            instructorAssignments.findCurrentByTimetableId(published.timetableId()).forEach(o ->
                    currentOverrides.put(o.occurrenceId(), o.instructorId()));
        }
        if (comparisonSessions.stream().noneMatch(s -> Objects.equals(s.sessionId(), target.sessionId()))) {
            comparisonSessions.add(target);
        }
        for (SessionOccurrence occurrence : affected) {
            if (comparisonOccurrences.stream().noneMatch(o -> Objects.equals(o.occurrenceId(), occurrence.occurrenceId()))) {
                comparisonOccurrences.add(occurrence);
            }
        }
        currentOverrides.putAll(instructorOverrides);
        var semester = timetable.semester();
        if (affected.stream().anyMatch(o -> o.occurrenceDate().isBefore(semester.startDate())
                || o.occurrenceDate().isAfter(semester.endDate()))) throw new IllegalArgumentException("Occurrence is outside the semester");
        for (Map.Entry<Integer, Integer> resourceEntry : resourceByOccurrence.entrySet()) {
            Resource resource = resources.findById(resourceEntry.getValue())
                    .orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            List<SessionOccurrence> onResource = affected.stream()
                    .filter(o -> Objects.equals(resourceByOccurrence.get(o.occurrenceId()), resourceEntry.getValue())).toList();
            List<ResourceAllocation> resourceAllocations = allocations.findByResourceId(resource.resourceId());
            Map<Integer, SessionOccurrence> allocationOccurrences = new HashMap<>();
            for (ResourceAllocation a : resourceAllocations) {
                if (a.status() == AllocationStatus.Active) occurrences.findById(a.occurrenceId())
                        .ifPresent(o -> allocationOccurrences.put(o.occurrenceId(), o));
            }
            resourceRules.validateResource(baseAssignment, group, resource, onResource,
                    maintenance.findByResourceId(resource.resourceId()), resourceAllocations,
                    allocationOccurrences, configuration);
        }
        Set<Integer> instructors = new HashSet<>(currentOverrides.values());
        instructors.add(baseAssignment.instructorId());
        affected.forEach(o -> instructors.add(currentOverrides.getOrDefault(o.occurrenceId(), baseAssignment.instructorId())));
        Map<Integer, List<WeeklyAvailability>> availabilityByInstructor = new HashMap<>();
        for (Integer instructor : instructors) availabilityByInstructor.put(instructor,
                availabilities.findVersionsByInstructorId(instructor));
        var availability = FinalSchedulingValidator.validateInstructorAvailability(availabilityByInstructor,
                currentOverrides, baseAssignment.instructorId(), affected);
        if (availability.outcome() != FinalValidationResult.Outcome.VALID) {
            throw new IllegalArgumentException(String.join("; ", availability.reasons()));
        }
        for (SessionOccurrence candidate : affected) {
            int resourceId = resourceByOccurrence.get(candidate.occurrenceId());
            Resource resource = resources.findById(resourceId).orElseThrow();
            List<ResourceAllocation> resourceAllocations = allocations.findByResourceId(resourceId);
            Map<Integer, SessionOccurrence> allocationOccurrences = new HashMap<>();
            for (ResourceAllocation a : resourceAllocations) if (a.status() == AllocationStatus.Active)
                occurrences.findById(a.occurrenceId()).ifPresent(o -> allocationOccurrences.put(o.occurrenceId(), o));
            FinalSchedulingValidator.ResourceEvidence evidence = new FinalSchedulingValidator.ResourceEvidence(
                    baseAssignment, group, resource, maintenance.findByResourceId(resourceId), resourceAllocations,
                    allocationOccurrences, configuration, semester, availabilityByInstructor, target,
                    comparisonSessions, comparisonOccurrences, allAssignments, currentOverrides);
            var conflict = FinalSchedulingValidator.validateTimetableConflicts(null, affected, evidence);
            if (conflict.outcome() != FinalValidationResult.Outcome.VALID)
                throw new IllegalArgumentException(String.join("; ", conflict.reasons()));
        }
    }

    private Loaded loadOccurrence(int occurrenceId) {
        SessionOccurrence occurrence = occurrences.findById(occurrenceId)
                .orElseThrow(() -> new IllegalArgumentException("Occurrence does not exist"));
        Session session = sessions.findById(occurrence.sessionId()).orElseThrow(() -> new IllegalStateException("Occurrence Session is missing"));
        Timetable timetable = requirePublishedTimetable(session.timetableId());
        TeachingAssignment assignment = approvedAssignmentForLink(session.assignmentGroupId());
        return new Loaded(timetable, session, assignment, occurrence);
    }

    private Timetable requirePublishedTimetable(int id) {
        Timetable value = timetables.findById(id).orElseThrow(() -> new IllegalArgumentException("Timetable does not exist"));
        if (value.status() != TimetableStatus.Published) throw new IllegalStateException("Timetable is not Published");
        return value;
    }

    private TeachingAssignment approvedAssignmentForLink(int id) {
        return assignments.findAll().stream().filter(a -> a.status() == AssignmentStatus.Approved)
                .filter(a -> a.groups().stream().anyMatch(g -> Objects.equals(g.assignmentGroupId(), id)))
                .findFirst().orElseThrow(() -> new IllegalStateException("Approved Teaching Assignment is missing"));
    }

    private TeachingAssignment approvedAssignmentForInstructor(TeachingAssignment base, int groupLinkId, int instructorId) {
        TeachingAssignmentGroup link = base.groups().stream()
                .filter(g -> Objects.equals(g.assignmentGroupId(), groupLinkId)).findFirst().orElse(null);
        if (link == null) return null;
        return assignments.findAll().stream().filter(a -> a.status() == AssignmentStatus.Approved
                && a.instructorId() == instructorId && a.courseId() == base.courseId()
                && a.semesterId() == base.semesterId() && a.sessionType() == base.sessionType()
                && a.groups().stream().anyMatch(g -> g.groupId() == link.groupId())).findFirst().orElse(null);
    }

    private int effectiveInstructor(int occurrenceId, int base) {
        return instructorAssignments.findCurrentByOccurrenceId(occurrenceId)
                .map(OccurrenceInstructorAssignment::instructorId).orElse(base);
    }

    private void requireNotPast(SessionOccurrence occurrence) {
        if (LocalDateTime.of(occurrence.occurrenceDate(), occurrence.startTime()).isBefore(LocalDateTime.now(CAIRO)))
            throw new IllegalArgumentException("Past occurrences cannot be modified or cancelled");
    }

    private void insertHistory(Admin admin, int sessionId, int occurrenceId, String type,
                               String previous, String next) {
        sessions.insertOccurrenceHistory(new SessionChangeHistory(null, sessionId, occurrenceId, null,
                admin.userId(), type, ChangeScope.OneOccurrence, previous, next, LocalDateTime.now(CAIRO)));
    }

    private void writeAudit(Admin admin, String action, int entityId, String previous, String next) {
        audit.insert(new AuditLog(null, admin.userId(), action, "SessionOccurrence", entityId,
                previous, next, LocalDateTime.now(CAIRO)));
    }

    private void notifyAffected(int instructorId, int groupId, Timetable timetable,
                                SessionOccurrence occurrence, String title, String message, String type) {
        Set<Integer> recipients = new HashSet<>(); recipients.add(instructorId);
        for (StudentGroupMembership membership : memberships
                .findByGroupIdAndSemesterId(groupId, timetable.semester().semesterId())) {
            if (membership.active() && !occurrence.occurrenceDate().isBefore(membership.startDate())
                    && (membership.endDate() == null || !occurrence.occurrenceDate().isAfter(membership.endDate())))
                recipients.add(membership.studentId());
        }
        for (Integer recipient : recipients) notifications.insert(new Notification(null, recipient, title,
                message, type, null, occurrence.occurrenceId(), LocalDateTime.now(CAIRO), false, null));
    }

    private static String values(SessionOccurrence o, int resourceId) {
        return "date=" + o.occurrenceDate() + ";startTime=" + o.startTime() + ";status=" + o.status()
                + ";resourceId=" + resourceId;
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForUserManagement();
        if (!(actor instanceof Admin admin) || admin.userId() == null) throw new SecurityException("Admin required");
        return admin;
    }

    private record Loaded(Timetable timetable, Session session, TeachingAssignment assignment,
                          SessionOccurrence occurrence) { }
}
