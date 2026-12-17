package com.unical.service;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcTransactionManager;
import com.unical.model.*;
import com.unical.repository.*;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;

/** Admin-only creation of academic reference records; historical records are never deleted here. */
public final class AcademicAdministrationService {
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final DepartmentRepository departments;
    private final SemesterRepository semesters;
    private final AcademicLevelRepository levels;
    private final StudentGroupRepository groups;
    private final CourseRepository courses;
    private final StudentGroupMembershipRepository memberships;
    private final UserRepository users;
    private final AuditLogRepository audit;

    public AcademicAdministrationService(DatabaseConfig config, AuthorizationService authorization) {
        this(config, authorization, new JdbcTransactionManager(config));
    }

    public AcademicAdministrationService(DatabaseConfig config, AuthorizationService authorization,
                                         JdbcTransactionManager transactions) {
        this.authorization = Objects.requireNonNull(authorization);
        this.transactions = Objects.requireNonNull(transactions);
        departments = new DepartmentRepository(config); semesters = new SemesterRepository(config);
        levels = new AcademicLevelRepository(config); groups = new StudentGroupRepository(config);
        courses = new CourseRepository(config); memberships = new StudentGroupMembershipRepository(config);
        users = new UserRepository(config); audit = new AuditLogRepository(config);
    }

    public int createDepartment(String name, String description) {
        Admin admin = requireAdmin(); requireText(name, "departmentName");
        return transactions.execute(() -> {
            int id = departments.insert(new Department(null, name.trim(), description, true));
            record(admin, "CreateDepartment", "Department", id, "departmentName=" + name.trim());
            return id;
        });
    }

    public int createSemester(String name, java.time.LocalDate start, java.time.LocalDate end) {
        Admin admin = requireAdmin(); requireText(name, "semesterName");
        if (start == null || end == null || end.isBefore(start)) throw new IllegalArgumentException("Semester dates must define a non-empty inclusive range");
        return transactions.execute(() -> {
            int id = semesters.insert(new Semester(null, name.trim(), start, end, true));
            record(admin, "CreateSemester", "Semester", id, "semesterName=" + name.trim());
            return id;
        });
    }

    public int createAcademicLevel(String name) {
        Admin admin = requireAdmin(); requireText(name, "levelName");
        return transactions.execute(() -> {
            int id = levels.insert(new AcademicLevel(null, name.trim(), true));
            record(admin, "CreateAcademicLevel", "AcademicLevel", id, "levelName=" + name.trim());
            return id;
        });
    }

    public int createStudentGroup(String name, int expectedStudents, int departmentId, int academicLevelId) {
        Admin admin = requireAdmin(); requireText(name, "groupName");
        if (expectedStudents <= 0 || departmentId <= 0 || academicLevelId <= 0)
            throw new IllegalArgumentException("Group size and academic reference IDs must be positive");
        return transactions.execute(() -> {
            if (departments.findById(departmentId).filter(Department::active).isEmpty()) throw new IllegalArgumentException("Active Department does not exist");
            if (levels.findById(academicLevelId).filter(AcademicLevel::active).isEmpty()) throw new IllegalArgumentException("Active Academic Level does not exist");
            int id = groups.insert(new StudentGroup(null, name.trim(), expectedStudents, departmentId, academicLevelId, true));
            record(admin, "CreateStudentGroup", "StudentGroup", id, "groupName=" + name.trim());
            return id;
        });
    }

    public int createCourse(String code, String name, String description, int departmentId) {
        Admin admin = requireAdmin(); requireText(code, "courseCode"); requireText(name, "courseName");
        if (departmentId <= 0) throw new IllegalArgumentException("departmentId must be positive");
        return transactions.execute(() -> {
            if (departments.findById(departmentId).filter(Department::active).isEmpty()) throw new IllegalArgumentException("Active Department does not exist");
            int id = courses.insert(new Course(null, code.trim(), name.trim(), description, departmentId, true));
            record(admin, "CreateCourse", "Course", id, "courseCode=" + code.trim());
            return id;
        });
    }

    public int assignStudentToGroup(int studentId, int groupId, int semesterId,
                                    java.time.LocalDate start, java.time.LocalDate end) {
        Admin admin = requireAdmin();
        if (studentId <= 0 || groupId <= 0 || semesterId <= 0 || start == null
                || (end != null && end.isBefore(start))) throw new IllegalArgumentException("Invalid student membership values");
        return transactions.execute(() -> {
            User student = users.findById(studentId).orElseThrow(() -> new IllegalArgumentException("Student does not exist"));
            if (!(student instanceof Student)) throw new IllegalArgumentException("Membership owner must be a Student");
            if (groups.findById(groupId).filter(StudentGroup::active).isEmpty()) throw new IllegalArgumentException("Active Student Group does not exist");
            Semester semester = semesters.findById(semesterId).filter(Semester::active)
                    .orElseThrow(() -> new IllegalArgumentException("Active Semester does not exist"));
            if (start.isBefore(semester.startDate()) || start.isAfter(semester.endDate())
                    || (end != null && end.isAfter(semester.endDate()))) throw new IllegalArgumentException("Membership dates must fall within the Semester");
            int id = memberships.insert(new StudentGroupMembership(null, studentId, groupId, semesterId, start, end, true));
            record(admin, "AssignStudentToGroup", "StudentGroupMembership", id,
                    "studentId=" + studentId + ";groupId=" + groupId + ";semesterId=" + semesterId);
            return id;
        });
    }

    private Admin requireAdmin() {
        User user = authorization.requireAdminForUserManagement();
        if (!(user instanceof Admin admin) || admin.userId() == null) throw new SecurityException("Admin required");
        return admin;
    }
    private void record(Admin admin, String action, String type, int id, String values) {
        audit.insert(new AuditLog(null, admin.userId(), action, type, id, null, values, LocalDateTime.now(CAIRO)));
    }
    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
    }
}
