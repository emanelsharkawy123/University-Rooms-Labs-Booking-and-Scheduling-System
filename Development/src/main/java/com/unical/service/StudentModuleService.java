package com.unical.service;

import com.unical.model.Course;
import com.unical.model.Notification;
import com.unical.model.OccurrenceStatus;
import com.unical.model.Resource;
import com.unical.model.Semester;
import com.unical.model.Student;
import com.unical.model.StudentGroup;
import com.unical.model.StudentGroupMembership;
import com.unical.model.User;
import com.unical.repository.CourseRepository;
import com.unical.repository.ResourceAllocationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.SemesterRepository;
import com.unical.repository.StudentGroupRepository;
import com.unical.repository.UserRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Screen-facing Student data assembled from the existing authenticated academic and notification services. */
public final class StudentModuleService {
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private final PersonalAcademicService academic;
    private final NotificationService notifications;
    private final AuthorizationService authorization;
    private final SemesterRepository semesters;
    private final StudentGroupRepository groups;
    private final CourseRepository courses;
    private final UserRepository users;
    private final ResourceAllocationRepository allocations;
    private final ResourceRepository resources;

    public StudentModuleService(PersonalAcademicService academic, NotificationService notifications,
                                AuthorizationService authorization,
                                SemesterRepository semesters, StudentGroupRepository groups,
                                CourseRepository courses, UserRepository users,
                                ResourceAllocationRepository allocations, ResourceRepository resources) {
        this.academic = Objects.requireNonNull(academic, "academic");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.semesters = Objects.requireNonNull(semesters, "semesters");
        this.groups = Objects.requireNonNull(groups, "groups");
        this.courses = Objects.requireNonNull(courses, "courses");
        this.users = Objects.requireNonNull(users, "users");
        this.allocations = Objects.requireNonNull(allocations, "allocations");
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    public DashboardData dashboard() {
        PersonalAcademicService.StudentAcademicRecord record = academic.studentAcademicRecord();
        AcademicContext context = currentContext(record.memberships());
        List<StudentSession> upcoming = context.group() == null ? List.of()
                : timetableFor(context).stream()
                        .filter(item -> item.occurrence().status() == OccurrenceStatus.Scheduled)
                        .filter(item -> item.occurrence().occurrenceDate()
                                .atTime(item.occurrence().startTime()).isAfter(LocalDateTime.now(CAIRO)))
                        .sorted(Comparator.comparing(item -> item.occurrence().occurrenceDate()
                                .atTime(item.occurrence().startTime())))
                        .limit(5).toList();
        List<Notification> history = notifications.findHistoryForCurrentUser();
        long unread = history.stream().filter(notification -> !notification.isRead()).count();
        return new DashboardData(record.student(), context.group(), context.semester(), upcoming,
                history.stream().sorted(Comparator.comparing(Notification::createdAt).reversed()).limit(3).toList(),
                history.size(), unread);
    }

    public TimetableData timetable() {
        PersonalAcademicService.StudentAcademicRecord record = academic.studentAcademicRecord();
        AcademicContext context = currentContext(record.memberships());
        return new TimetableData(record.student(), context.group(), context.semester(),
                context.group() == null ? List.of() : timetableFor(context));
    }

    /** Resolves an occurrence only through the authenticated student's authorized timetable. */
    public Optional<StudentSession> sessionDetails(int occurrenceId) {
        return academic.studentTimetable().stream()
                .filter(item -> item.occurrence().occurrenceId() != null
                        && item.occurrence().occurrenceId() == occurrenceId)
                .findFirst().map(this::enrich);
    }

    public List<Notification> notifications() {
        requireStudent();
        return notifications.findHistoryForCurrentUser();
    }

    public NotificationData notificationData() {
        PersonalAcademicService.StudentAcademicRecord record = academic.studentAcademicRecord();
        AcademicContext context = currentContext(record.memberships());
        return new NotificationData(context.semester(), notifications.findHistoryForCurrentUser());
    }

    public long unreadNotificationCount() {
        requireStudent();
        return notifications.findUnreadForCurrentUser().size();
    }
    public void markNotificationAsRead(int notificationId) {
        requireStudent();
        notifications.markAsRead(notificationId);
    }

    private Student requireStudent() {
        User actor = authorization.requireStudentReadOwnAcademicData();
        if (!(actor instanceof Student student) || student.userId() == null) {
            throw new SecurityException("A persisted Student account is required");
        }
        return student;
    }

    private List<StudentSession> timetableFor(AcademicContext context) {
        return academic.studentTimetable().stream()
                .filter(item -> item.timetable().semester() != null
                        && Objects.equals(item.timetable().semester().semesterId(), context.semester().semesterId()))
                .filter(item -> item.assignment().groups().stream()
                        .anyMatch(link -> link.assignmentGroupId().equals(item.session().assignmentGroupId())
                                && link.groupId() == context.group().groupId()))
                .map(this::enrich)
                .sorted(Comparator.comparing(item -> item.occurrence().occurrenceDate()
                        .atTime(item.occurrence().startTime())))
                .toList();
    }

    private StudentSession enrich(PersonalAcademicService.PersonalSession item) {
        var groupLink = item.assignment().groups().stream()
                .filter(link -> Objects.equals(link.assignmentGroupId(), item.session().assignmentGroupId()))
                .findFirst().orElse(null);
        StudentGroup group = groupLink == null ? null : groups.findById(groupLink.groupId()).orElse(null);
        Course course = courses.findById(item.assignment().courseId()).orElse(null);
        User instructor = users.findById(item.instructorId()).orElse(null);
        Resource resource = allocations.findActiveByOccurrenceId(item.occurrence().occurrenceId())
                .flatMap(allocation -> resources.findById(allocation.resourceId())).orElse(null);
        return new StudentSession(item.timetable().semester(), group, course, instructor,
                item.assignment().sessionType(), item.occurrence(), resource);
    }

    private AcademicContext currentContext(List<StudentGroupMembership> memberships) {
        List<Semester> activeSemesters = semesters.findAll().stream().filter(Semester::active).toList();
        if (activeSemesters.size() != 1) return new AcademicContext(null, null);
        Semester semester = activeSemesters.getFirst();
        LocalDate today = LocalDate.now(CAIRO);
        List<StudentGroupMembership> current = memberships.stream()
                .filter(StudentGroupMembership::active)
                .filter(membership -> membership.semesterId() == semester.semesterId())
                .filter(membership -> membership.startDate() != null
                        && !today.isBefore(membership.startDate()))
                .filter(membership -> membership.endDate() == null || !today.isAfter(membership.endDate()))
                .toList();
        if (current.size() != 1) return new AcademicContext(null, semester);
        StudentGroup group = groups.findById(current.getFirst().groupId()).orElse(null);
        return new AcademicContext(group, semester);
    }

    public record StudentSession(Semester semester, StudentGroup group, Course course, User instructor,
                                 com.unical.model.SessionType sessionType,
                                 com.unical.model.SessionOccurrence occurrence, Resource resource) { }

    public record DashboardData(Student student, StudentGroup group, Semester semester,
                                List<StudentSession> upcomingSessions,
                                List<Notification> recentNotifications,
                                int notificationCount, long unreadNotificationCount) {
        public DashboardData {
            upcomingSessions = List.copyOf(upcomingSessions);
            recentNotifications = List.copyOf(recentNotifications);
        }
    }

    public record TimetableData(Student student, StudentGroup group, Semester semester,
                                List<StudentSession> sessions) {
        public TimetableData { sessions = List.copyOf(sessions); }
    }

    public record NotificationData(Semester semester, List<Notification> notifications) {
        public NotificationData { notifications = List.copyOf(notifications); }
    }

    private record AcademicContext(StudentGroup group, Semester semester) { }
}
