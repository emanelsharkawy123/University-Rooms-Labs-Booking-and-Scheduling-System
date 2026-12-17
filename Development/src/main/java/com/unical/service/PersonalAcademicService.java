package com.unical.service;

import com.unical.model.AssignmentStatus;
import com.unical.model.Instructor;
import com.unical.model.OccurrenceInstructorAssignment;
import com.unical.model.Session;
import com.unical.model.SessionOccurrence;
import com.unical.model.Student;
import com.unical.model.StudentGroupMembership;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.Timetable;
import com.unical.model.User;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.SessionRepository;
import com.unical.repository.StudentGroupMembershipRepository;
import com.unical.repository.TeachingAssignmentRepository;
import com.unical.repository.TimetableRepository;
import com.unical.repository.UserRepository;
import com.unical.repository.OccurrenceInstructorAssignmentRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Authenticated personal academic and published timetable reads. */
public final class PersonalAcademicService {
    private final AuthorizationService authorization;
    private final UserRepository users;
    private final StudentGroupMembershipRepository memberships;
    private final TeachingAssignmentRepository assignments;
    private final TimetableRepository timetables;
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final OccurrenceInstructorAssignmentRepository instructorOverrides;

    public PersonalAcademicService(AuthorizationService authorization, UserRepository users,
                                   StudentGroupMembershipRepository memberships,
                                   TeachingAssignmentRepository assignments, TimetableRepository timetables,
                                   SessionRepository sessions, SessionOccurrenceRepository occurrences,
                                   OccurrenceInstructorAssignmentRepository instructorOverrides) {
        this.authorization = Objects.requireNonNull(authorization);
        this.users = Objects.requireNonNull(users);
        this.memberships = Objects.requireNonNull(memberships);
        this.assignments = Objects.requireNonNull(assignments);
        this.timetables = Objects.requireNonNull(timetables);
        this.sessions = Objects.requireNonNull(sessions);
        this.occurrences = Objects.requireNonNull(occurrences);
        this.instructorOverrides = Objects.requireNonNull(instructorOverrides);
    }

    /** Returns only the signed-in student's safe user fields and their membership history. */
    public StudentAcademicRecord studentAcademicRecord() {
        User actor = authorization.requireStudentReadOwnAcademicData();
        if (!(actor instanceof Student student) || student.userId() == null) {
            throw new SecurityException("A persisted Student account is required");
        }
        User current = users.findById(student.userId()).orElseThrow(
                () -> new IllegalStateException("Authenticated Student account no longer exists"));
        return new StudentAcademicRecord((Student) current, memberships.findByStudentId(student.userId()));
    }

    public List<PersonalSession> studentTimetable() {
        User actor = authorization.requireStudentReadOwnAcademicData();
        if (!(actor instanceof Student) || actor.userId() == null) {
            throw new SecurityException("A persisted Student account is required");
        }
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Africa/Cairo"));
        List<PersonalSession> result = new ArrayList<>();
        for (StudentGroupMembership membership : memberships.findByStudentId(actor.userId())) {
            Timetable timetable = timetables.findPublishedBySemesterId(membership.semesterId()).orElse(null);
            if (timetable == null) continue;
            for (Session session : sessions.findByTimetableId(timetable.timetableId())) {
                TeachingAssignment assignment = assignmentForGroup(session.assignmentGroupId());
                if (assignment == null || assignment.status() != AssignmentStatus.Approved
                        || assignment.groups().stream().noneMatch(g -> g.groupId() == membership.groupId())) continue;
                for (SessionOccurrence occurrence : occurrences.findBySessionId(session.sessionId())) {
                    if (!membership.active() || occurrence.occurrenceDate().isBefore(membership.startDate())
                            || (membership.endDate() != null && occurrence.occurrenceDate().isAfter(membership.endDate()))) continue;
                    result.add(new PersonalSession(timetable, assignment, session, occurrence,
                            effectiveInstructor(occurrence, assignment.instructorId())));
                }
            }
        }
        return List.copyOf(result);
    }

    public List<TeachingAssignment> instructorApprovedAssignments() {
        User actor = requireInstructor();
        return assignments.findAll().stream().filter(a -> a.status() == AssignmentStatus.Approved
                && a.instructorId() == actor.userId()).toList();
    }

    public List<PersonalSession> instructorTimetable() {
        User actor = requireInstructor();
        List<PersonalSession> result = new ArrayList<>();
        for (Timetable timetable : timetables.findAll()) {
            if (timetable.status() != com.unical.model.TimetableStatus.Published) continue;
            List<OccurrenceInstructorAssignment> overrides = instructorOverrides
                    .findCurrentByTimetableId(timetable.timetableId());
            for (Session session : sessions.findByTimetableId(timetable.timetableId())) {
                TeachingAssignment assignment = assignmentForGroup(session.assignmentGroupId());
                if (assignment == null || assignment.status() != AssignmentStatus.Approved) continue;
                for (SessionOccurrence occurrence : occurrences.findBySessionId(session.sessionId())) {
                    if (effectiveInstructor(occurrence, assignment.instructorId()) == actor.userId()) {
                        result.add(new PersonalSession(timetable, assignment, session, occurrence,
                                effectiveInstructor(occurrence, assignment.instructorId())));
                    }
                }
            }
        }
        return List.copyOf(result);
    }

    private TeachingAssignment assignmentForGroup(int assignmentGroupId) {
        return assignments.findAll().stream().filter(a -> a.groups().stream()
                .anyMatch(g -> g.assignmentGroupId() == assignmentGroupId)).findFirst().orElse(null);
    }

    private int effectiveInstructor(SessionOccurrence occurrence, int baseInstructorId) {
        return instructorOverrides.findCurrentByOccurrenceId(occurrence.occurrenceId())
                .map(OccurrenceInstructorAssignment::instructorId).orElse(baseInstructorId);
    }

    private User requireInstructor() {
        User actor = authorization.requireOwnPermittedData();
        if (!(actor instanceof Instructor) || actor.userId() == null) {
            throw new SecurityException("Only a persisted instructor may view instructor timetable data");
        }
        return actor;
    }

    public record StudentAcademicRecord(Student student, List<StudentGroupMembership> memberships) {
        public StudentAcademicRecord { memberships = List.copyOf(memberships); }
    }
    public record PersonalSession(Timetable timetable, TeachingAssignment assignment, Session session,
                                  SessionOccurrence occurrence, int instructorId) { }
}
