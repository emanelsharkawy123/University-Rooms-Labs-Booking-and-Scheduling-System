package com.unical.service;

import com.unical.model.User;
import com.unical.model.UserRole;
import com.unical.repository.UserRepository;

/** Central service-layer authorization checks; identity comes only from the active session. */
public final class AuthorizationService {
    private final SessionManager sessions;
    private final UserRepository users;
    public AuthorizationService(SessionManager sessions,UserRepository users) { this.sessions=sessions; this.users=users; }
    public User requireAdminForUserManagement() { return requireRole(UserRole.ADMIN); }
    public User requireAdminForRequestDecision() { return requireRole(UserRole.ADMIN); }
    public User requireDoctorForLectureRequestSubmission() { return requireRole(UserRole.DOCTOR); }
    public User requireLabSupervisorForPracticalRequestSubmission() { return requireRole(UserRole.LAB_SUPERVISOR); }

    /** Use the returned session identity as the owner filter in the service's database query. */
    public User requireOwnPermittedData() { return sessions.requireCurrentUser(); }
    /** Use the returned student id as the sole owner filter; never accept one from the screen. */
    public User requireStudentReadOwnAcademicData() { return requireRole(UserRole.STUDENT); }
    /** Group ownership is resolved from the active student's membership, never a screen-supplied user id. */
    public User requireStudentForPublishedGroupTimetable(int groupId,int semesterId) {
        User actor=requireRole(UserRole.STUDENT);
        if(actor.userId()==null || !users.isAssignedToPublishedGroup(actor.userId(),groupId,semesterId))
            throw new SecurityException("Students may view only their assigned group's Published timetable");
        return actor;
    }
    private User requireRole(UserRole... allowed) {
        User actor=sessions.requireCurrentUser();
        for(UserRole role:allowed) if(actor.role()==role) return actor;
        throw new SecurityException("The signed-in role is not permitted to perform this operation");
    }
}
