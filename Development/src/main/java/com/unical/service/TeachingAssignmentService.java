package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.Admin;
import com.unical.model.AssignmentStatus;
import com.unical.model.AuditLog;
import com.unical.model.Course;
import com.unical.model.Doctor;
import com.unical.model.LabSupervisor;
import com.unical.model.Notification;
import com.unical.model.StudentGroup;
import com.unical.model.SessionType;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.User;
import com.unical.repository.AcademicLevelRepository;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.CourseRepository;
import com.unical.repository.NotificationRepository;
import com.unical.repository.SemesterRepository;
import com.unical.repository.StudentGroupRepository;
import com.unical.repository.TeachingAssignmentRepository;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Authenticated teaching-assignment submission, review, and scoped queries. */
public final class TeachingAssignmentService {
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");
    private final TeachingAssignmentRepository assignments;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final CourseRepository courses;
    private final AcademicLevelRepository academicLevels;
    private final SemesterRepository semesters;
    private final StudentGroupRepository groups;
    private final AuditLogRepository auditLogs;
    private final NotificationRepository notifications;

    public TeachingAssignmentService(TeachingAssignmentRepository assignments,
                                     AuthorizationService authorization) {
        this(assignments, authorization, new JdbcTransactionManager(assignments.databaseConfig()));
    }

    public TeachingAssignmentService(TeachingAssignmentRepository assignments,
                                     AuthorizationService authorization,
                                     JdbcTransactionManager transactions) {
        this.assignments = Objects.requireNonNull(assignments, "assignments");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.courses = new CourseRepository(assignments.databaseConfig());
        this.academicLevels = new AcademicLevelRepository(assignments.databaseConfig());
        this.semesters = new SemesterRepository(assignments.databaseConfig());
        this.groups = new StudentGroupRepository(assignments.databaseConfig());
        this.auditLogs = new AuditLogRepository(assignments.databaseConfig());
        this.notifications = new NotificationRepository(assignments.databaseConfig());
    }

    public Optional<TeachingAssignment> findById(int assignmentId) {
        requireAdmin();
        return assignments.findById(assignmentId);
    }

    public List<TeachingAssignment> findAll() {
        requireAdmin();
        return assignments.findAll();
    }

    /** Legacy Admin creation remains limited to Pending rows; decisions use review(). */
    public int create(TeachingAssignment assignment) {
        requireAdmin();
        Objects.requireNonNull(assignment, "assignment");
        if (assignment.assignmentId() != null) throw new IllegalArgumentException("assignmentId must be null for insert");
        if (assignment.status() != AssignmentStatus.Pending || assignment.reviewedByAdminId() != null
                || assignment.reviewedAt() != null) {
            throw new IllegalArgumentException("New teaching assignments must enter Pending review");
        }
        return assignments.insert(assignment);
    }

    /** Pending metadata edits only; reviewed status changes go through the guarded review workflow. */
    public void update(TeachingAssignment assignment) {
        requireAdmin();
        Objects.requireNonNull(assignment, "assignment");
        if (assignment.assignmentId() == null) throw new IllegalArgumentException("assignmentId is required for update");
        TeachingAssignment current = assignments.findById(assignment.assignmentId())
                .orElseThrow(() -> new IllegalArgumentException("Teaching assignment does not exist"));
        if (current.status() != AssignmentStatus.Pending || assignment.status() != AssignmentStatus.Pending
                || assignment.reviewedByAdminId() != null || assignment.reviewedAt() != null) {
            throw new IllegalStateException("Reviewed assignment status must be changed through review()");
        }
        assignments.update(assignment);
    }

    /** Submits using the authenticated instructor as owner; payload identity/status fields are ignored. */
    public int submit(TeachingAssignment proposal) {
        User actor = authorization.requireOwnPermittedData();
        if (!(actor instanceof Doctor) && !(actor instanceof com.unical.model.LabSupervisor)) {
            throw new SecurityException("Only Doctors and Lab Supervisors may submit teaching assignments");
        }
        SessionType requiredType = actor instanceof Doctor ? SessionType.Lecture : SessionType.Practical;
        if (proposal != null && proposal.sessionType() != requiredType) {
            throw new IllegalArgumentException(actor instanceof Doctor
                    ? "Doctors may submit Lecture teaching assignments only"
                    : "Lab Supervisors may submit Practical teaching assignments only");
        }
        if (actor.userId() == null) throw new IllegalStateException("Authenticated instructor has no persisted ID");
        Objects.requireNonNull(proposal, "proposal");
        if (proposal.assignmentId() != null) throw new IllegalArgumentException("New assignment ID must be null");
        LocalDateTime submittedAt = LocalDateTime.now(EGYPT_ZONE);
        List<TeachingAssignmentGroup> links = proposal.groups().stream()
                .map(link -> new TeachingAssignmentGroup(null, 0, link.groupId(), submittedAt)).toList();
        TeachingAssignment pending = new TeachingAssignment(null, actor.userId(), proposal.courseId(),
                proposal.academicLevelId(), proposal.semesterId(), proposal.sessionType(), AssignmentStatus.Pending,
                submittedAt, null, null, null, links);
        return transactions.execute(() -> {
            validateSubmission(proposal);
            int id = assignments.insert(pending);
            auditLogs.insert(new AuditLog(null, actor.userId(), "SubmitTeachingAssignment",
                    "TeachingAssignment", id, null,
                    "status=Pending;courseId=" + pending.courseId() + ";groups="
                            + pending.groups().stream().map(TeachingAssignmentGroup::groupId).toList(), submittedAt));
            return id;
        });
    }

    /** Reviews one Pending assignment and writes its decision, audit, and notification atomically. */
    public void review(int assignmentId, boolean approve, String decisionNotes) {
        Admin admin = requireAdmin();
        LocalDateTime now = LocalDateTime.now(EGYPT_ZONE);
        AssignmentStatus next = approve ? AssignmentStatus.Approved : AssignmentStatus.Rejected;
        transactions.execute(() -> {
            TeachingAssignment current = assignments.findByIdForUpdate(assignmentId)
                    .orElseThrow(() -> new IllegalArgumentException("Teaching assignment does not exist"));
            if (current.status() != AssignmentStatus.Pending) {
                throw new IllegalStateException("Only Pending teaching assignments may be reviewed");
            }
            assignments.decidePending(assignmentId, admin.userId(), next, now, decisionNotes);
            auditLogs.insert(new AuditLog(null, admin.userId(), "ReviewTeachingAssignment",
                    "TeachingAssignment", assignmentId, "status=Pending",
                    "status=" + next + ";decisionNotes=" + decisionNotes, now));
            notifications.insert(new Notification(null, current.instructorId(),
                    approve ? "Teaching assignment approved" : "Teaching assignment rejected",
                    approve ? "Your teaching assignment was approved."
                            : "Your teaching assignment was rejected." + (decisionNotes == null || decisionNotes.isBlank()
                                    ? "" : " " + decisionNotes),
                    approve ? "TeachingAssignmentApproved" : "TeachingAssignmentRejected",
                    null, null, now, false, null));
            return null;
        });
    }

    public List<TeachingAssignment> findPendingForReview() {
        requireAdmin();
        return assignments.findAll().stream().filter(value -> value.status() == AssignmentStatus.Pending).toList();
    }

    public List<TeachingAssignment> findForCurrentInstructor() {
        User actor = authorization.requireOwnPermittedData();
        if (!(actor instanceof Doctor) && !(actor instanceof com.unical.model.LabSupervisor)) {
            throw new SecurityException("Only instructors may view their teaching assignments");
        }
        return assignments.findAll().stream().filter(value -> value.instructorId() == actor.userId()).toList();
    }

    private void validateSubmission(TeachingAssignment proposal) {
        if (proposal.courseId() <= 0 || proposal.academicLevelId() <= 0 || proposal.semesterId() <= 0
                || proposal.sessionType() == null || proposal.groups().isEmpty()) {
            throw new IllegalArgumentException("Course, academic level, semester, session type, and groups are required");
        }
        Course course = courses.findById(proposal.courseId()).filter(Course::active)
                .orElseThrow(() -> new IllegalArgumentException("Active course is required"));
        if (academicLevels.findById(proposal.academicLevelId()).filter(value -> value.active()).isEmpty()) {
            throw new IllegalArgumentException("Active academic level is required");
        }
        if (semesters.findById(proposal.semesterId()).isEmpty()) {
            throw new IllegalArgumentException("Semester does not exist");
        }
        HashSet<Integer> seen = new HashSet<>();
        for (TeachingAssignmentGroup link : proposal.groups()) {
            if (link.groupId() <= 0 || !seen.add(link.groupId())) {
                throw new IllegalArgumentException("Assignment groups must be positive and unique");
            }
            StudentGroup group = groups.findById(link.groupId()).filter(StudentGroup::active)
                    .orElseThrow(() -> new IllegalArgumentException("Active student group is required"));
            if (group.academicLevelId() != proposal.academicLevelId()
                    || group.departmentId() != course.departmentId()) {
                throw new IllegalArgumentException("Course and student group must match the selected academic level");
            }
        }
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForUserManagement();
        if (!(actor instanceof Admin admin)) throw new SecurityException("An Admin account is required");
        return admin;
    }
}
