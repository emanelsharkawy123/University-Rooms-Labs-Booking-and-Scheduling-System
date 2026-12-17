package com.unical.service;

import com.unical.model.Admin;
import com.unical.model.Semester;
import com.unical.model.Timetable;
import com.unical.model.AuditLog;
import com.unical.model.Notification;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.Session;
import com.unical.model.SessionOccurrence;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.NotificationRepository;
import com.unical.repository.SessionRepository;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.TeachingAssignmentRepository;
import com.unical.repository.StudentGroupMembershipRepository;
import com.unical.config.JdbcTransactionManager;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import com.unical.repository.TimetableRepository;
import java.time.LocalDateTime;
import java.util.Objects;

/** Admin-facing creation and lifecycle operations for timetable versions. */
public final class TimetableService {
    private final TimetableRepository timetables;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final DraftTimetableValidator draftValidator;
    private final AuditLogRepository auditLogs;
    private final NotificationRepository notifications;
    private final TeachingAssignmentRepository assignments;
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final StudentGroupMembershipRepository memberships;

    public TimetableService(TimetableRepository timetables, AuthorizationService authorization) {
        this(timetables, authorization, new JdbcTransactionManager(timetables.databaseConfig()));
    }

    public TimetableService(TimetableRepository timetables, AuthorizationService authorization,
                            JdbcTransactionManager transactions) {
        this.timetables = Objects.requireNonNull(timetables, "timetables");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        var config = timetables.databaseConfig();
        this.sessions = new SessionRepository(config);
        this.occurrences = new SessionOccurrenceRepository(config);
        this.assignments = new TeachingAssignmentRepository(config);
        this.memberships = new StudentGroupMembershipRepository(config);
        this.auditLogs = new AuditLogRepository(config);
        this.notifications = new NotificationRepository(config);
        this.draftValidator = new DraftTimetableValidator(timetables, sessions, occurrences, assignments,
                new com.unical.repository.StudentGroupRepository(config), new com.unical.repository.ResourceRepository(config),
                new com.unical.repository.ResourceAllocationRepository(config),
                new com.unical.repository.MaintenancePeriodRepository(config),
                new com.unical.repository.SchedulingConfigurationRepository(config),
                new com.unical.repository.WeeklyAvailabilityRepository(config),
                new com.unical.repository.OccurrenceInstructorAssignmentRepository(config),
                new com.unical.repository.CourseRepository(config),
                new com.unical.repository.AcademicLevelRepository(config));
    }

    /** Creates a new Draft, allocating its semester-scoped version in the insert transaction. */
    public int createDraft(Semester semester) {
        Admin admin = requireAdmin();
        if (semester == null || semester.semesterId() == null) {
            throw new IllegalArgumentException("Select a valid persisted Semester before creating a timetable Draft");
        }
        int semesterId = semester.semesterId();
        return transactions.executeSerializable(() -> {
            int versionNumber = timetables.nextVersionNumberForSemesterInTransaction(semesterId);
            Timetable draft = new Timetable(null, semester, admin, versionNumber, LocalDateTime.now());
            return timetables.insert(draft);
        });
    }

    /** Publishes a Draft and archives the prior Published version for its semester atomically. */
    public void publish(int timetableId) {
        Admin admin = requireAdmin();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Africa/Cairo"));
        transactions.executeSerializable(() -> {
            timetables.publishValidatedInTransaction(timetableId, now, () -> {
                FinalValidationResult result = draftValidator.validate(timetableId);
                if (result.outcome() != FinalValidationResult.Outcome.VALID) {
                    throw new IllegalStateException("Draft publication validation " + result.outcome()
                            + ": " + String.join("; ", result.reasons()));
                }
            });
            Timetable published = timetables.findById(timetableId)
                    .orElseThrow(() -> new IllegalStateException("Published timetable disappeared"));
            int adminId = Objects.requireNonNull(admin.userId(), "Admin userId");
            auditLogs.insert(new AuditLog(null, adminId, "PublishTimetable", "Timetable",
                    timetableId, "status=Draft", "status=Published", now));
            writePublicationNotifications(published, now);
            return null;
        });
    }

    /** Archives a currently Published timetable while preserving its version history. */
    public void archive(int timetableId) {
        requireAdmin();
        timetables.archive(timetableId);
    }

    private Admin requireAdmin() {
        if (!(authorization.requireAdminForUserManagement() instanceof Admin admin)) {
            throw new SecurityException("An Admin account is required for timetable management");
        }
        return admin;
    }

    private void writePublicationNotifications(Timetable timetable, LocalDateTime now) {
        Set<Integer> instructorIds = new HashSet<>();
        Set<Integer> studentIds = new HashSet<>();
        for (Session session : sessions.findByTimetableId(timetable.timetableId())) {
            TeachingAssignmentGroup link = assignments.findAll().stream().flatMap(a -> a.groups().stream())
                    .filter(g -> Objects.equals(g.assignmentGroupId(), session.assignmentGroupId()))
                    .findFirst().orElse(null);
            if (link == null) continue;
            assignments.findAll().stream().filter(a -> a.groups().stream()
                    .anyMatch(g -> Objects.equals(g.assignmentGroupId(), session.assignmentGroupId())))
                    .map(TeachingAssignment::instructorId).forEach(instructorIds::add);
            for (var membership : memberships.findByGroupIdAndSemesterId(link.groupId(), timetable.semester().semesterId())) {
                if (!membership.active()) continue;
                boolean hasOccurrence = occurrences.findBySessionId(session.sessionId()).stream().anyMatch(o ->
                        !o.occurrenceDate().isBefore(membership.startDate())
                                && (membership.endDate() == null || !o.occurrenceDate().isAfter(membership.endDate())));
                if (hasOccurrence) studentIds.add(membership.studentId());
            }
        }
        for (Integer recipient : instructorIds) notifications.insert(new Notification(null, recipient,
                "Timetable published", "An official timetable was published.", "TimetablePublished",
                timetable.timetableId(), null, now, false, null));
        for (Integer recipient : studentIds) notifications.insert(new Notification(null, recipient,
                "Timetable published", "Your group timetable is now available.", "TimetablePublished",
                timetable.timetableId(), null, now, false, null));
    }
}
