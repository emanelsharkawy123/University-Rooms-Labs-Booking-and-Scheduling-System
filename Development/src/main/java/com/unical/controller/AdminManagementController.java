package com.unical.controller;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcTransactionManager;
import com.unical.model.*;
import com.unical.repository.*;
import com.unical.service.*;
import com.unical.view.AdminManagementView;
import com.unical.view.AdminManagementView.FilterSpec;
import com.unical.view.AdminManagementView.Metric;
import com.unical.view.AdminManagementView.ScreenData;
import com.unical.view.AdminManagementView.TableData;
import com.unical.view.AdminManagementView.TableRowData;
import com.unical.view.AdminManagementView.WeekEntry;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Supplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.stage.Stage;
import javafx.util.StringConverter;

/** Coordinates the existing Admin services for Screens 07–10. */
public final class AdminManagementController {
    private static final Logger LOG = Logger.getLogger(AdminManagementController.class.getName());
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final Stage stage;
    private final SessionManager sessions;
    private final AuthorizationService authorization;
    private final Runnable dashboardAction, usersAction, requestsAction, logoutAction;
    private final AdminManagementView view;
    private final DepartmentRepository departments;
    private final AcademicLevelRepository levels;
    private final SemesterRepository semesters;
    private final StudentGroupRepository groups;
    private final CourseRepository courses;
    private final StudentGroupMembershipRepository memberships;
    private final UserRepository users;
    private final TeachingAssignmentRepository assignmentRepository;
    private final TimetableRepository timetableRepository;
    private final SessionRepository sessionRepository;
    private final SessionOccurrenceRepository occurrenceRepository;
    private final ResourceAllocationRepository allocationRepository;
    private final OccurrenceInstructorAssignmentRepository instructorOverrides;
    private final ResourceRepository resourceRepository;
    private final MaintenancePeriodRepository maintenanceRepository;
    private final AcademicAdministrationService academicService;
    private final TeachingAssignmentService teachingService;
    private final TimetableService timetableService;
    private final DraftSessionCreationService draftSessionCreationService;
    private final SessionService sessionService;
    private final ResourceManagementService resourceService;
    private final MaintenanceManagementService maintenanceService;
    private final SchedulingConfigurationRepository configurationRepository;
    private final SchedulingConfigurationService configurationService;
    private final SchedulingConfigurationSaveRecovery schedulingSaveRecovery =
            new SchedulingConfigurationSaveRecovery();
    private final Supplier<String> activeSemesterName;
    private final Consumer<String> adminNavigation;
    private Scene scene;
    private String screen = AdminManagementView.ACADEMIC;
    private long loadGeneration;
    private Integer selectedSemesterId;
    private Integer selectedTimetableId;
    private List<Semester> semestersCache = List.of();
    private List<Resource> resourcesCache = List.of();
    private List<Timetable> timetablesCache = List.of();
    private boolean timetableCreationInProgress;
    private boolean sessionCreationInProgress;

    public AdminManagementController(Stage stage, SessionManager sessions, AuthorizationService authorization,
                                     DatabaseConfig config, Runnable dashboardAction, Runnable usersAction,
                                     Runnable logoutAction) {
        this(stage, sessions, authorization, config, dashboardAction, usersAction, null, logoutAction, () -> null);
    }

    public AdminManagementController(Stage stage, SessionManager sessions, AuthorizationService authorization,
                                     DatabaseConfig config, Runnable dashboardAction, Runnable usersAction,
                                     Runnable logoutAction, Supplier<String> activeSemesterName) {
        this(stage, sessions, authorization, config, dashboardAction, usersAction,
                null, logoutAction, activeSemesterName);
    }

    public AdminManagementController(Stage stage, SessionManager sessions, AuthorizationService authorization,
                                     DatabaseConfig config, Runnable dashboardAction, Runnable usersAction,
                                     Runnable requestsAction, Runnable logoutAction,
                                     Supplier<String> activeSemesterName) {
        this(stage, sessions, authorization, config, dashboardAction, usersAction, requestsAction,
                logoutAction, activeSemesterName, null);
    }

    public AdminManagementController(Stage stage, SessionManager sessions, AuthorizationService authorization,
                                     DatabaseConfig config, Runnable dashboardAction, Runnable usersAction,
                                     Runnable requestsAction, Runnable logoutAction,
                                     Supplier<String> activeSemesterName,
                                     Consumer<String> adminNavigation) {
        this.stage = stage; this.sessions = sessions; this.authorization = authorization;
        this.dashboardAction = dashboardAction; this.usersAction = usersAction;
        this.requestsAction = requestsAction; this.logoutAction = logoutAction;
        this.activeSemesterName = Objects.requireNonNull(activeSemesterName, "activeSemesterName");
        this.adminNavigation = adminNavigation;
        this.view = new AdminManagementView(this::navigate, logoutAction);
        view.onAction(this::handleAction);
        view.onSaveConfiguration(this::saveSchedulingConfiguration);
        departments = new DepartmentRepository(config); levels = new AcademicLevelRepository(config);
        semesters = new SemesterRepository(config); groups = new StudentGroupRepository(config);
        courses = new CourseRepository(config); memberships = new StudentGroupMembershipRepository(config);
        users = new UserRepository(config); assignmentRepository = new TeachingAssignmentRepository(config);
        timetableRepository = new TimetableRepository(config); sessionRepository = new SessionRepository(config);
        occurrenceRepository = new SessionOccurrenceRepository(config); resourceRepository = new ResourceRepository(config);
        allocationRepository = new ResourceAllocationRepository(config);
        instructorOverrides = new OccurrenceInstructorAssignmentRepository(config);
        maintenanceRepository = new MaintenancePeriodRepository(config);
        configurationRepository = new SchedulingConfigurationRepository(config);
        academicService = new AcademicAdministrationService(config, authorization);
        teachingService = new TeachingAssignmentService(assignmentRepository, authorization);
        timetableService = new TimetableService(timetableRepository, authorization);
        draftSessionCreationService = new DraftSessionCreationService(config, authorization);
        sessionService = new SessionService(sessionRepository, occurrenceRepository, authorization);
        resourceService = new ResourceManagementService(resourceRepository, new AuditLogRepository(config), authorization);
        maintenanceService = new MaintenanceManagementService(maintenanceRepository, resourceRepository,
                new ResourceAllocationRepository(config), occurrenceRepository, sessionRepository,
                new AuditLogRepository(config), authorization);
        configurationService = new SchedulingConfigurationService(configurationRepository, authorization);
    }

    public void show(String destination) {
        if (!isSupported(destination)) { view.showUnavailable(destination); return; }
        screen = destination;
        try {
            User currentUser = sessions.requireCurrentUser();
            if (!(currentUser instanceof Admin)) throw new SecurityException("Admin role required");
            view.setAdminName(currentUser.fullName());
        } catch (RuntimeException e) { dashboardAction.run(); return; }
        stage.setTitle("UniCal - " + destination);
        if (scene == null) {
            Scene current = stage.getScene();
            double width = current == null || current.getWidth() <= 0 ? 1440 : current.getWidth();
            double height = current == null || current.getHeight() <= 0 ? 1024 : current.getHeight();
            scene = new Scene(view.root(), width, height);
        }
        stage.setScene(scene); stage.show(); load();
    }

    private boolean isSupported(String value) {
        return supportsScreen(value);
    }
    static boolean supportsScreen(String value) {
        return AdminManagementView.ACADEMIC.equals(value) || AdminManagementView.TEACHING.equals(value)
                || AdminManagementView.TIMETABLE.equals(value) || AdminManagementView.RESOURCES.equals(value)
                || AdminManagementView.SCHEDULING_CONFIGURATION.equals(value);
    }
    static boolean supportsNavigationDestination(String destination) {
        return "Dashboard".equals(destination) || "User Management".equals(destination)
                || "Requests Management".equals(destination) || "Notifications".equals(destination)
                || "Audit History".equals(destination)
                || supportsScreen(destination);
    }
    private void navigate(String destination) {
        if (!supportsNavigationDestination(destination)) { view.showUnavailable(destination); return; }
        if (adminNavigation != null) {
            adminNavigation.accept(destination);
            return;
        }
        if ("Requests Management".equals(destination) && requestsAction == null) {
            view.showUnavailable(destination);
            return;
        }
        switch (destination) {
            case "Dashboard" -> dashboardAction.run();
            case "User Management" -> usersAction.run();
            case "Requests Management" -> requestsAction.run();
            case AdminManagementView.ACADEMIC, AdminManagementView.TEACHING,
                    AdminManagementView.TIMETABLE, AdminManagementView.RESOURCES,
                    AdminManagementView.SCHEDULING_CONFIGURATION -> show(destination);
            default -> view.showUnavailable(destination);
        }
    }

    private void load() {
        long requestGeneration = ++loadGeneration;
        view.showLoading(screen);
        String target = screen;
        if (AdminManagementView.SCHEDULING_CONFIGURATION.equals(target)) {
            Task<Optional<SchedulingConfiguration>> task = new Task<>() {
                @Override protected Optional<SchedulingConfiguration> call() {
                    return configurationService.findActive();
                }
            };
            task.setOnSucceeded(e -> {
                if (isCurrentLoad(target, requestGeneration)) {
                    schedulingSaveRecovery.configurationLoaded();
                    view.displaySchedulingConfiguration(task.getValue().orElse(null), activeSemesterName.get());
                    view.setConfigurationSaving(schedulingSaveRecovery.editorDisabled());
                }
            });
            task.setOnFailed(e -> {
                Throwable failure = task.getException();
                LOG.log(Level.SEVERE, "Failed to load " + target, failure);
                if (isCurrentLoad(target, requestGeneration)) view.showError(target,
                        "Unable to load Scheduling Configuration. Check database availability and sign-in status.");
            });
            Thread worker = new Thread(task, "unical-admin-scheduling-configuration");
            worker.setDaemon(true);
            try { worker.start(); }
            catch (RuntimeException failure) {
                LOG.log(Level.SEVERE, "Could not start Scheduling Configuration load", failure);
                if (isCurrentLoad(target, requestGeneration)) view.showError(target,
                        "Unable to start Scheduling Configuration loading.");
            }
            return;
        }
        if (AdminManagementView.TIMETABLE.equals(target)) {
            loadTimetable(requestGeneration, target);
            return;
        }
        Task<ScreenData> task = new Task<>() { @Override protected ScreenData call() { return switch (target) {
            case AdminManagementView.ACADEMIC -> loadAcademic();
            case AdminManagementView.TEACHING -> loadTeaching();
            case AdminManagementView.TIMETABLE -> throw new IllegalStateException("Timetable loading requires selection state");
            default -> loadResources();
        }; } };
        task.setOnSucceeded(e -> { if (isCurrentLoad(target, requestGeneration)) view.display(task.getValue()); });
        task.setOnFailed(e -> {
            Throwable failure = task.getException(); LOG.log(Level.SEVERE, "Failed to load " + target, failure);
            if (isCurrentLoad(target, requestGeneration)) view.showError(target,
                    "Unable to load " + target + ". Check database configuration and availability, then sign in again if the session has expired.");
        });
        Thread worker = new Thread(task, "unical-admin-" + target.toLowerCase(Locale.ROOT).replace(' ', '-'));
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start " + target + " load", failure);
            if (isCurrentLoad(target, requestGeneration)) view.showError(target,
                    "Unable to start loading " + target + ".");
        }
    }

    private boolean isCurrentLoad(String target, long requestGeneration) {
        return requestGeneration == loadGeneration && screen.equals(target)
                && scene != null && stage.getScene() == scene;
    }

    private void saveSchedulingConfiguration(List<DayOfWeek> studyDays, List<java.time.LocalTime> startTimes) {
        if (!schedulingSaveRecovery.beginSave()) return;
        view.setConfigurationSaving(true);
        Task<Integer> task = new Task<>() {
            @Override protected Integer call() { return configurationService.saveActive(studyDays, startTimes); }
        };
        task.setOnSucceeded(e -> {
            schedulingSaveRecovery.saveSucceeded();
            view.setConfigurationSaving(false);
            view.showConfigurationSaved();
            load();
        });
        task.setOnFailed(e -> {
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Failed to save Scheduling Configuration", failure);
            boolean committed = failure instanceof JdbcTransactionManager.PostCommitCleanupException;
            String failureMessage = committed
                    ? "The configuration was committed, but closing the database connection failed: "
                            + failure.getCause().getMessage()
                    : failure != null && failure.getMessage() != null
                            ? failure.getMessage()
                            : "Could not save the configuration. Reloading the persisted configuration.";
            schedulingSaveRecovery.beginRecovery(failureMessage);
            view.setConfigurationSaving(schedulingSaveRecovery.editorDisabled());
            reloadAfterConfigurationSaveFailure(committed);
        });
        Thread worker = new Thread(task, "unical-admin-save-scheduling-configuration");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException startFailure) {
            schedulingSaveRecovery.saveStartFailed();
            view.setConfigurationSaving(false);
            view.showConfigurationSaveFailure("The save could not be started: " + startFailure.getMessage());
        }
    }

    private void reloadAfterConfigurationSaveFailure(boolean committed) {
        Task<Optional<SchedulingConfiguration>> reload = new Task<>() {
            @Override protected Optional<SchedulingConfiguration> call() {
                return configurationService.findActive();
            }
        };
        reload.setOnSucceeded(event -> {
            SchedulingConfigurationSaveRecovery.RecoveryResult result =
                    schedulingSaveRecovery.recoverySucceeded(reload.getValue());
            try {
                if (AdminManagementView.SCHEDULING_CONFIGURATION.equals(screen)) {
                    view.displaySchedulingConfiguration(result.configuration().orElse(null), activeSemesterName.get());
                    view.showConfigurationSaveFailure(result.message());
                    view.setConfigurationSaving(false);
                }
                schedulingSaveRecovery.finishRecovery();
            } catch (RuntimeException restoreFailure) {
                LOG.log(Level.SEVERE, "Failed to restore Scheduling Configuration after save failure", restoreFailure);
                SchedulingConfigurationSaveRecovery.RecoveryResult unavailable =
                        schedulingSaveRecovery.recoveryFailed("Persisted values could not be restored: "
                                + restoreFailure.getMessage());
                if (AdminManagementView.SCHEDULING_CONFIGURATION.equals(screen)) {
                    view.setConfigurationSaving(true);
                    view.showError(AdminManagementView.SCHEDULING_CONFIGURATION, unavailable.message());
                }
            }
        });
        reload.setOnFailed(event -> {
            Throwable reloadFailure = reload.getException();
            LOG.log(Level.SEVERE, "Failed to reload Scheduling Configuration after save failure", reloadFailure);
            SchedulingConfigurationSaveRecovery.RecoveryResult unavailable =
                    schedulingSaveRecovery.recoveryFailed(reloadFailure == null || reloadFailure.getMessage() == null
                            ? "Persisted configuration could not be reloaded."
                            : reloadFailure.getMessage());
            if (AdminManagementView.SCHEDULING_CONFIGURATION.equals(screen)) {
                view.setConfigurationSaving(true);
                view.showError(AdminManagementView.SCHEDULING_CONFIGURATION,
                        committed ? unavailable.message() + " The save committed despite the connection cleanup error."
                                : unavailable.message());
            }
        });
        Thread worker = new Thread(reload, "unical-admin-reload-scheduling-configuration");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException startFailure) {
            SchedulingConfigurationSaveRecovery.RecoveryResult unavailable =
                    schedulingSaveRecovery.recoveryFailed("Recovery task could not be started: "
                            + startFailure.getMessage());
            view.setConfigurationSaving(true);
            view.showError(AdminManagementView.SCHEDULING_CONFIGURATION, unavailable.message());
        }
    }

    private ScreenData loadAcademic() {
        authorization.requireAdminForUserManagement();
        List<Department> dept = departments.findAll(); List<Course> course = courses.findAll();
        List<AcademicLevel> level = levels.findAll(); List<Semester> semester = semesters.findAll(); semestersCache = semester;
        ensureSelectedSemester(semester);
        List<StudentGroup> group = groups.findAll();
        long activeDept = dept.stream().filter(Department::active).count();
        Map<Integer, Long> departmentCourses = course.stream().collect(java.util.stream.Collectors.groupingBy(Course::departmentId, java.util.stream.Collectors.counting()));
        Map<String, TableData> tables = new LinkedHashMap<>();
        tables.put("Departments", new TableData(List.of("ID", "Name", "Code", "Courses", "Status"), dept.stream().map(d ->
                new TableRowData(List.of(text(d.departmentId()), d.departmentName(), "—",
                        Long.toString(departmentCourses.getOrDefault(d.departmentId(), 0L)), d.active() ? "Active" : "Inactive"),
                        d.departmentId(), d.active() ? "Active" : "Inactive", "Department: " + d.departmentName() + "\nDescription: " + safe(d.description()))).toList()));
        tables.put("Courses", new TableData(List.of("ID", "Name", "Code", "Department", "Status"), course.stream().map(c ->
                new TableRowData(List.of(text(c.courseId()), c.courseName(), c.courseCode(), deptName(dept, c.departmentId()), c.active() ? "Active" : "Inactive"),
                        c.courseId(), c.active() ? "Active" : "Inactive", "Course: " + c.courseName() + "\nCode: " + c.courseCode() + "\nDepartment: " + deptName(dept, c.departmentId()))).toList()));
        tables.put("Academic Levels", new TableData(List.of("ID", "Name", "Courses", "Status"), level.stream().map(l ->
                new TableRowData(List.of(text(l.academicLevelId()), l.levelName(), "—", l.active() ? "Active" : "Inactive"),
                        l.academicLevelId(), l.active() ? "Active" : "Inactive", "Academic Level: " + l.levelName())).toList()));
        tables.put("Semesters", new TableData(List.of("ID", "Name", "Start Date", "End Date", "Status"), semester.stream().map(s ->
                new TableRowData(List.of(text(s.semesterId()), s.semesterName(), text(s.startDate()), text(s.endDate()), s.active() ? "Active" : "Inactive"),
                        s.semesterId(), s.active() ? "Active" : "Inactive", "Semester: " + s.semesterName() + "\n" + s.startDate() + " – " + s.endDate())).toList()));
        List<TableRowData> groupRows = new ArrayList<>();
        for (StudentGroup g : group) {
            long count = selectedSemesterId == null ? 0 : memberships.findByGroupIdAndSemesterId(g.groupId(), selectedSemesterId)
                    .stream().filter(StudentGroupMembership::active).count();
            groupRows.add(new TableRowData(List.of(text(g.groupId()), g.groupName(), deptName(dept, g.departmentId()), levelName(level, g.academicLevelId()),
                    Integer.toString(g.expectedStudentCount()), Long.toString(count), g.active() ? "Active" : "Inactive"),
                    g.groupId(), g.active() ? "Active" : "Inactive", "Student Group: " + g.groupName() + "\nExpected students: " + g.expectedStudentCount()));
        }
        tables.put("Student Groups", new TableData(List.of("ID", "Name", "Department", "Academic Level", "Capacity", "Members", "Status"), groupRows));
        return new ScreenData(AdminManagementView.ACADEMIC, "Academic Management", "Manage the academic structure and semester records.",
                List.of(new Metric("Departments", Integer.toString(dept.size()), activeDept + " active"),
                        new Metric("Courses", Integer.toString(course.size()), "Academic courses"),
                        new Metric("Academic Levels", Integer.toString(level.size()), "Configured levels"),
                        new Metric("Student Groups", Integer.toString(group.size()), "Across departments")), tables,
                "Search academic records…", List.of(new FilterSpec("status", "All Statuses", List.of("All Statuses", "Active", "Inactive"))),
                "Add New", semesterChoices(semester), selectedSemesterName(semester), null, null, List.of(), List.of(), List.of(), "", "", "");
    }

    private ScreenData loadTeaching() {
        authorization.requireAdminForUserManagement();
        List<TeachingAssignment> assignments = teachingService.findAll(); List<Course> courseRows = courses.findAll();
        List<Department> departmentsRows = departments.findAll(); List<AcademicLevel> levelRows = levels.findAll();
        List<Semester> semesterRows = semesters.findAll(); semestersCache = semesterRows; ensureSelectedSemester(semesterRows);
        List<StudentGroup> groupRows = groups.findAll();
        Map<Integer, Course> courseMap = index(courseRows, Course::courseId); Map<Integer, StudentGroup> groupMap = index(groupRows, StudentGroup::groupId);
        List<TableRowData> rows = assignments.stream().map(a -> {
            Course c = courseMap.get(a.courseId());
            String instructor = users.findById(a.instructorId()).map(User::fullName).orElse("User " + a.instructorId());
            String groupNames = a.groups().stream().map(g -> groupMap.get(g.groupId())).filter(Objects::nonNull).map(StudentGroup::groupName).collect(java.util.stream.Collectors.joining(", "));
            String dept = c == null ? "—" : deptName(departmentsRows, c.departmentId());
            String sem = semesterRows.stream().filter(s -> Objects.equals(s.semesterId(), a.semesterId())).map(Semester::semesterName).findFirst().orElse("—");
            String level = levelName(levelRows, a.academicLevelId());
            return new TableRowData(List.of(text(a.assignmentId()), instructor, dept, c == null ? "—" : c.courseName(), level,
                    sem, groupNames, a.sessionType().name(), a.status().name()), a.assignmentId(), a.status().name(),
                    "Assignment " + a.assignmentId() + "\nInstructor: " + instructor + "\nCourse: " + (c == null ? "—" : c.courseName()) + "\nGroups: " + groupNames,
                    Map.of("status", a.status().name(), "type", a.sessionType().name(), "semester", sem, "instructor", instructor));
        }).toList();
        Map<String, TableData> tables = Map.of("Assignments", new TableData(List.of("Assignment ID", "Instructor", "Department", "Course", "Academic Level", "Semester", "Groups", "Type", "Status"), rows));
        long pending = assignments.stream().filter(a -> a.status() == AssignmentStatus.Pending).count();
        long approved = assignments.stream().filter(a -> a.status() == AssignmentStatus.Approved).count();
        long rejected = assignments.stream().filter(a -> a.status() == AssignmentStatus.Rejected).count();
        return new ScreenData(AdminManagementView.TEACHING, "Teaching Assignments Management", "Review instructor assignments for courses, semesters, and student groups.",
                List.of(new Metric("Total Assignments", Integer.toString(assignments.size()), "All assignments"),
                        new Metric("Pending Review", Long.toString(pending), "Awaiting Admin decision"),
                        new Metric("Approved", Long.toString(approved), "Approved assignments"),
                        new Metric("Rejected", Long.toString(rejected), "Rejected assignments")), tables,
                "Search assignments…", List.of(new FilterSpec("semester", "All Semesters", prepend("All Semesters", semesterRows.stream().map(Semester::semesterName).toList())),
                        new FilterSpec("instructor", "All Instructors", prepend("All Instructors", rows.stream().map(r -> r.filterValues().get("instructor")).distinct().toList())),
                        new FilterSpec("type", "All Types", List.of("All Types", "Lecture", "Practical")),
                        new FilterSpec("status", "All Statuses", List.of("All Statuses", "Pending", "Approved", "Rejected"))),
                null, semesterChoices(semesterRows), selectedSemesterName(semesterRows), null, null, List.of(), List.of(), List.of(), "", "", "");
    }

    private void loadTimetable(long requestGeneration, String target) {
        Integer requestedSemesterId = selectedSemesterId;
        Integer requestedTimetableId = selectedTimetableId;
        Task<TimetableLoadResult> task = new Task<>() {
            @Override protected TimetableLoadResult call() {
                return loadTimetableData(requestedSemesterId, requestedTimetableId);
            }
        };
        task.setOnSucceeded(event -> {
            if (!isCurrentLoad(target, requestGeneration)) return;
            TimetableLoadResult result = task.getValue();
            semestersCache = result.semesters();
            timetablesCache = result.timetables();
            selectedSemesterId = result.semesterId();
            selectedTimetableId = result.timetableId();
            view.display(result.screenData());
        });
        task.setOnFailed(event -> {
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Failed to load " + target, failure);
            if (isCurrentLoad(target, requestGeneration)) view.showError(target,
                    "Unable to load " + target + ". Check database configuration and availability, then sign in again if the session has expired.");
        });
        Thread worker = new Thread(task, "unical-admin-timetable-selection");
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start " + target + " load", failure);
            if (isCurrentLoad(target, requestGeneration)) view.showError(target,
                    "Unable to start " + target + " loading.");
        }
    }

    private TimetableLoadResult loadTimetableData(Integer requestedSemesterId, Integer requestedTimetableId) {
        authorization.requireAdminForUserManagement();
        List<Semester> semesterRows = semesters.findAll();
        List<Timetable> timetableRows = timetableRepository.findAll();
        Integer semesterId = requestedSemesterId != null && semesterRows.stream()
                .anyMatch(s -> Objects.equals(s.semesterId(), requestedSemesterId))
                ? requestedSemesterId
                : semesterRows.stream().filter(Semester::active).map(Semester::semesterId).findFirst()
                        .orElse(semesterRows.isEmpty() ? null : semesterRows.get(0).semesterId());
        Integer resolvedSemesterId = semesterId;
        List<Timetable> options = timetableVersionsForSemester(timetableRows, resolvedSemesterId);
        Integer preferredTimetableId = Objects.equals(requestedSemesterId, resolvedSemesterId)
                ? requestedTimetableId : null;
        Timetable selected = chooseTimetableVersion(options, preferredTimetableId);
        List<TableRowData> versionRows = options.stream().map(t -> new TableRowData(
                List.of("Version " + t.versionNumber() + " · " + t.status()
                        + " · Timetable ID " + t.timetableId()), t.timetableId(), t.status().name(), ""))
                .toList();
        List<Session> sessionsRows = selected == null ? List.of() : sessionService.findSessionsByTimetableId(selected.timetableId());
        List<SessionOccurrence> occurrences = selected == null ? List.of() : occurrenceRepository.findByTimetableId(selected.timetableId());
        List<TeachingAssignment> assignments = teachingService.findAll(); List<Course> courseRows = courses.findAll();
        List<StudentGroup> groupRows = groups.findAll(); Map<Integer, Course> courseMap = index(courseRows, Course::courseId); Map<Integer, StudentGroup> groupMap = index(groupRows, StudentGroup::groupId);
        Map<Integer, TeachingAssignmentGroup> assignmentLinks = new HashMap<>(); Map<Integer, TeachingAssignment> assignmentsByGroupLink = new HashMap<>();
        for (TeachingAssignment a : assignments) for (TeachingAssignmentGroup link : a.groups()) { assignmentLinks.put(link.assignmentGroupId(), link); assignmentsByGroupLink.put(link.assignmentGroupId(), a); }
        long lectures = 0, practicals = 0;
        for (Session s : sessionsRows) {
            TeachingAssignment a = assignmentsByGroupLink.get(s.assignmentGroupId());
            if (a != null && a.sessionType() == SessionType.Lecture) lectures++; else if (a != null) practicals++;
        }
        List<String> days = List.of(); List<String> slots = List.of();
        var configuration = configurationRepository.findActive().orElse(null);
        if (configuration != null) {
            days = configuration.studyDays().stream().map(d -> titleCase(d.day().name())).toList();
            slots = configuration.startTimes().stream().map(t -> t.startTime().format(TIME)).sorted().toList();
        }
        List<WeekEntry> week = new ArrayList<>();
        Map<Integer, Integer> instructorByOccurrence = new HashMap<>();
        if (selected != null) instructorOverrides.findCurrentByTimetableId(selected.timetableId()).forEach(override ->
                instructorByOccurrence.put(override.occurrenceId(), override.instructorId()));
        Map<Integer, String> instructorNameCache = new HashMap<>();
        Map<Integer, Set<String>> roomsBySession = new HashMap<>();
        int missingAllocations = 0;
        for (SessionOccurrence occurrence : occurrences) {
            var allocation = allocationRepository.findActiveByOccurrenceId(occurrence.occurrenceId()).orElse(null);
            if (occurrence.status() == OccurrenceStatus.Scheduled && allocation == null) missingAllocations++;
            if (allocation != null) resourceRepository.findById(allocation.resourceId()).ifPresent(resource ->
                    roomsBySession.computeIfAbsent(occurrence.sessionId(), ignored -> new LinkedHashSet<>()).add(resource.resourceName()));
        }
        for (Session session : sessionsRows) {
            TeachingAssignment assignment = assignmentsByGroupLink.get(session.assignmentGroupId());
            TeachingAssignmentGroup link = assignmentLinks.get(session.assignmentGroupId());
            if (assignment == null || link == null) continue;
            Course course = courseMap.get(assignment.courseId()); StudentGroup group = groupMap.get(link.groupId());
            List<SessionOccurrence> sessionOccurrences = occurrences.stream().filter(o -> Objects.equals(o.sessionId(), session.sessionId())).toList();
            List<Integer> effectiveInstructorIds = sessionOccurrences.isEmpty() ? List.of(assignment.instructorId()) : sessionOccurrences.stream()
                    .map(o -> instructorByOccurrence.getOrDefault(o.occurrenceId(), assignment.instructorId())).distinct().toList();
            String instructorNames = effectiveInstructorIds.stream().map(id -> instructorNameCache.computeIfAbsent(id,
                    key -> users.findById(key).map(User::fullName).orElse("Instructor " + key))).collect(java.util.stream.Collectors.joining(", "));
            String label = (course == null ? "Course" : course.courseCode()) + " · " + (group == null ? "Group" : group.groupName()) + "\n" + instructorNames;
            Set<String> rooms = roomsBySession.getOrDefault(session.sessionId(), Set.of());
            label += rooms.isEmpty() ? "\nNo active resource allocation" : "\n" + String.join(", ", rooms);
            String details = "Session " + session.sessionId() + "\n" + (assignment.sessionType() == null ? "" : assignment.sessionType())
                    + " · " + (course == null ? "Course unavailable" : course.courseName()) + "\nGroup: "
                    + (group == null ? "Group unavailable" : group.groupName()) + "\nResponsible instructor(s): " + instructorNames + "\nRecurrence: " + session.recurrenceType()
                    + "\nOccurrences: " + sessionOccurrences.size() + "\nResources: "
                    + (rooms.isEmpty() ? "No active allocation" : String.join(", ", rooms));
            String assignmentType = assignment.sessionType() == null ? "" : assignment.sessionType().name();
            if (session.recurrenceType() == RecurrenceType.Weekly) week.add(new WeekEntry(titleCase(session.dayOfWeek().name()), session.weeklyStartTime().format(TIME), label, session.sessionId(), details, assignmentType));
            else for (SessionOccurrence occurrence : sessionOccurrences)
                week.add(new WeekEntry(titleCase(occurrence.occurrenceDate().getDayOfWeek().name()), occurrence.startTime().format(TIME),
                        label + "\n" + occurrence.occurrenceDate(), session.sessionId(), details + "\nDate: " + occurrence.occurrenceDate() + "\nStatus: " + occurrence.status(), assignmentType));
        }
        String choice = semesterRows.stream().filter(s -> Objects.equals(s.semesterId(), resolvedSemesterId)).map(Semester::semesterName).findFirst().orElse(null);
        String details = selected == null ? "No timetable version exists for the selected semester."
                : "Timetable " + selected.timetableId() + " · Version " + selected.versionNumber() + "\nStatus: " + selected.status()
                + "\nSessions: " + sessionsRows.size() + " · Occurrences: " + occurrences.size();
        String validation = selected == null ? "Create a Draft timetable to begin."
                : selected.status() == TimetableStatus.Draft ? "Scheduled occurrences without an active allocation: " + missingAllocations
                        + "\nFull publication checks run transactionally when Publish is selected. No separate read-only validation operation is exposed."
                : selected.status() == TimetableStatus.Published ? "Published timetable. Changes require a new Draft version." : "Archived timetable.";
        ScreenData data = new ScreenData(AdminManagementView.TIMETABLE, "Timetable Management", "Review timetable versions, sessions, and publication readiness.",
                List.of(new Metric("Total Sessions", Integer.toString(sessionsRows.size()), "Selected timetable"),
                        new Metric("Lecture Sessions", Long.toString(lectures), "Approved lecture assignments"),
                        new Metric("Practical Sessions", Long.toString(practicals), "Approved practical assignments"),
                        new Metric("Validation Issues", "—", "Checked atomically on publish")),
                Map.of("Timetable Versions", new TableData(List.of("Timetable version"), versionRows)), "", List.of(), null,
                semesterRows.stream().map(Semester::semesterName).toList(), choice,
                selected == null ? null : selected.status().name(), selected == null ? null : selected.timetableId(),
                days, slots, week, details, validation, "");
        return new TimetableLoadResult(data, resolvedSemesterId, selected == null ? null : selected.timetableId(),
                semesterRows, timetableRows);
    }

    static List<Timetable> timetableVersionsForSemester(List<Timetable> timetables, Integer semesterId) {
        if (semesterId == null) return List.of();
        return timetables.stream()
                .filter(t -> Objects.equals(t.semester().semesterId(), semesterId))
                .sorted(Comparator.comparingInt(Timetable::versionNumber).reversed())
                .toList();
    }

    static Timetable chooseTimetableVersion(List<Timetable> versions, Integer requestedTimetableId) {
        if (requestedTimetableId != null) {
            Timetable requested = versions.stream()
                    .filter(t -> Objects.equals(t.timetableId(), requestedTimetableId))
                    .findFirst().orElse(null);
            if (requested != null) return requested;
        }
        return versions.stream().filter(t -> t.status() == TimetableStatus.Draft)
                .max(Comparator.comparingInt(Timetable::versionNumber))
                .orElseGet(() -> versions.stream().max(Comparator.comparingInt(Timetable::versionNumber)).orElse(null));
    }

    private ScreenData loadResources() {
        authorization.requireAdminForUserManagement(); resourcesCache = resourceService.findAll();
        List<TableRowData> all = new ArrayList<>(); Map<Integer, List<Equipment>> equipment = new HashMap<>();
        Map<Integer, List<MaintenancePeriod>> maintenance = new HashMap<>();
        for (Resource resource : resourcesCache) {
            List<Equipment> equip = resourceService.findEquipment(resource.resourceId()); equipment.put(resource.resourceId(), equip);
            List<MaintenancePeriod> periods = maintenanceService.findByResourceId(resource.resourceId()); maintenance.put(resource.resourceId(), periods);
            String equipText = equip.stream().map(Equipment::equipmentName).collect(java.util.stream.Collectors.joining(", "));
            all.add(new TableRowData(List.of(text(resource.resourceId()), resource.resourceName(), resource.resourceType().name(),
                    safe(resource.location()), Integer.toString(resource.capacity()), resource.availabilityStatus().name(),
                    equipText.isBlank() ? "—" : equipText, resource.active() ? "Active" : "Inactive"), resource.resourceId(),
                    resource.active() ? "Active" : "Inactive", resourceDetails(resource, equip, periods),
                            Map.of("type", resource.resourceType().name(), "capacity", capacityBand(resource.capacity()),
                            "availability", resource.availabilityStatus().name(), "status", resource.active() ? "Active" : "Inactive")));
        }
        List<TableRowData> rooms = all.stream().filter(row -> Set.of("Classroom", "LectureHall").contains(row.filterValues().get("type"))).toList();
        List<TableRowData> halls = all.stream().filter(row -> "LectureHall".equals(row.filterValues().get("type"))).toList();
        List<TableRowData> labs = all.stream().filter(row -> "Laboratory".equals(row.filterValues().get("type"))).toList();
        Map<String, TableData> tabs = new LinkedHashMap<>();
        tabs.put("All Resources", resourceTable(all)); tabs.put("Classrooms", resourceTable(rooms));
        tabs.put("Lecture Halls", resourceTable(halls)); tabs.put("Labs", resourceTable(labs));
        long classrooms = resourcesCache.stream().filter(r -> r.resourceType() == ResourceType.Classroom).count();
        long lectureHalls = resourcesCache.stream().filter(r -> r.resourceType() == ResourceType.LectureHall).count();
        long laboratories = resourcesCache.stream().filter(r -> r.resourceType() == ResourceType.Laboratory).count();
        String selectedDetails = all.isEmpty() ? "Select a resource to view its details." : all.get(0).detail();
        semestersCache = semesters.findAll(); ensureSelectedSemester(semestersCache);
        return new ScreenData(AdminManagementView.RESOURCES, "Resources Management", "Manage rooms, equipment, availability, and maintenance periods.",
                List.of(new Metric("Total Resources", Integer.toString(resourcesCache.size()), "All resource records"),
                        new Metric("Classrooms", Long.toString(classrooms), "Classroom resources"),
                        new Metric("Lecture Halls", Long.toString(lectureHalls), "Lecture hall resources"),
                        new Metric("Laboratories", Long.toString(laboratories), "Laboratory resources")), tabs, "Search resources…",
                List.of(new FilterSpec("type", "All Types", prepend("All Types", Arrays.stream(ResourceType.values()).map(Enum::name).toList())),
                        new FilterSpec("capacity", "Any Capacity", List.of("Any Capacity", "1–30", "31–60", "61+")),
                        new FilterSpec("availability", "Any Availability", List.of("Any Availability", "Available", "Unavailable")),
                        new FilterSpec("status", "All Statuses", List.of("All Statuses", "Active", "Inactive"))),
                "Add Resource", semesterChoices(semestersCache), selectedSemesterName(semestersCache), null, null, List.of(), List.of(), List.of(), "", "", selectedDetails);
    }

    private TableData resourceTable(List<TableRowData> rows) {
        return new TableData(List.of("Resource ID", "Name", "Type", "Location", "Capacity", "Availability", "Equipment", "Status"), rows);
    }
    private String resourceDetails(Resource r, List<Equipment> equipment, List<MaintenancePeriod> maintenance) {
        String equip = equipment.isEmpty() ? "None recorded" : equipment.stream()
                .map(e -> e.equipmentName() + " × " + e.quantity() + (e.description() == null || e.description().isBlank() ? "" : " — " + e.description()))
                .collect(java.util.stream.Collectors.joining("\n"));
        String periods = maintenance.isEmpty() ? "None recorded" : maintenance.stream().map(p -> p.startDateTime() + " – " + p.endDateTime()).collect(java.util.stream.Collectors.joining("\n"));
        return "Resource " + r.resourceId() + " · " + r.resourceName() + "\n" + r.resourceType() + "\nLocation: " + safe(r.location())
                + "\nCapacity: " + r.capacity() + "\nAvailability: " + r.availabilityStatus() + "\nStatus: " + (r.active() ? "Active" : "Inactive")
                + "\n\nEquipment\n" + equip + "\n\nMaintenance periods\n" + periods;
    }

    private void handleAction(String key, TableRowData row) {
        try {
            if (key.startsWith("semester:")) {
                String name = key.substring("semester:".length());
                semestersCache.stream().filter(s -> Objects.equals(s.semesterName(), name)).findFirst().ifPresent(s -> {
                    if (AdminManagementView.TIMETABLE.equals(screen)
                            && !Objects.equals(selectedSemesterId, s.semesterId())) selectedTimetableId = null;
                    selectedSemesterId = s.semesterId();
                });
                load(); return;
            }
            if (key.startsWith("add-academic:")) { createAcademic(key.substring("add-academic:".length())); return; }
            switch (key) {
                case "select-resource" -> view.setResourceDetails(row);
                case "select-session" -> view.setSessionDetails(row == null ? "" : row.detail());
                case "select-timetable" -> selectTimetable(row);
                case "Add New" -> createAcademic("choose");
                case "add-resource" -> createResource();
                case "create-timetable" -> createTimetable();
                case "add-session" -> createDraftSession(row);
                case "publish-timetable" -> publish(row);
                case "toggle-availability" -> toggleAvailability(row);
                case "deactivate-resource" -> deactivateResource(row);
                case "manage-maintenance" -> manageMaintenance(row);
                case "edit-resource" -> editResource(row);
                case "assign-student" -> assignStudent(row);
                default -> {
                    if (key.startsWith("review:")) review(row);
                    else if (key.startsWith("view:")) showDetails(row);
                }
            }
        } catch (RuntimeException e) { showError(e); }
    }

    private void createAcademic(String kind) {
        if ("choose".equals(kind)) {
            ChoiceDialog<String> type = new ChoiceDialog<>("Departments", "Departments", "Courses", "Academic Levels", "Semesters", "Student Groups");
            type.setTitle("Add Academic Record"); type.setHeaderText("Select the record type to create.");
            type.showAndWait().ifPresent(this::createAcademic); return;
        }
        switch (kind) {
            case "Departments" -> {
                String[] f = form("Add Department", "Department name", "Description (optional)");
                if (f != null) academicService.createDepartment(f[0], blankNull(f[1]));
            }
            case "Courses" -> {
                String[] f = form("Add Course", "Course code", "Course name", "Description (optional)", "Department ID");
                if (f != null) academicService.createCourse(f[0], f[1], blankNull(f[2]), Integer.parseInt(f[3]));
            }
            case "Academic Levels" -> {
                String[] f = form("Add Academic Level", "Level name"); if (f != null) academicService.createAcademicLevel(f[0]);
            }
            case "Semesters" -> {
                String[] f = form("Add Semester", "Semester name", "Start date (yyyy-MM-dd)", "End date (yyyy-MM-dd)");
                if (f != null) academicService.createSemester(f[0], LocalDate.parse(f[1]), LocalDate.parse(f[2]));
            }
            case "Student Groups" -> {
                String[] f = form("Add Student Group", "Group name", "Expected student count", "Department ID", "Academic Level ID");
                if (f != null) academicService.createStudentGroup(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]));
            }
            default -> view.showUnavailable("This academic record type");
        }
        load();
    }

    private void assignStudent(TableRowData row) {
        if (row == null || row.id() == null) throw new IllegalArgumentException("Select a Student Group first.");
        String[] f = form("Assign Student Membership", "Student user ID", "Semester ID", "Start date (yyyy-MM-dd)", "End date (yyyy-MM-dd, optional)");
        if (f == null) return;
        academicService.assignStudentToGroup(Integer.parseInt(f[0]), row.id(), Integer.parseInt(f[1]),
                LocalDate.parse(f[2]), f[3].isBlank() ? null : LocalDate.parse(f[3]));
        load();
    }

    private void ensureSelectedSemester(List<Semester> values) {
        if (selectedSemesterId == null || values.stream().noneMatch(s -> Objects.equals(s.semesterId(), selectedSemesterId))) {
            selectedSemesterId = values.stream().filter(Semester::active).map(Semester::semesterId).findFirst()
                    .orElse(values.isEmpty() ? null : values.get(0).semesterId());
        }
    }
    private List<String> semesterChoices(List<Semester> values) { return values.stream().map(Semester::semesterName).toList(); }
    private String selectedSemesterName(List<Semester> values) {
        return values.stream().filter(s -> Objects.equals(s.semesterId(), selectedSemesterId)).map(Semester::semesterName).findFirst().orElse(null);
    }

    private void review(TableRowData row) {
        if (row == null || row.id() == null || !"Pending".equals(row.status())) throw new IllegalArgumentException("Only a Pending teaching assignment can be reviewed.");
        ChoiceDialog<String> decision = new ChoiceDialog<>("Approve", "Approve", "Reject"); decision.setTitle("Review assignment");
        decision.setHeaderText("Select the Admin decision for assignment " + row.id());
        decision.showAndWait().ifPresent(value -> {
            TextInputDialog notes = new TextInputDialog(); notes.setTitle("Decision notes"); notes.setHeaderText("Optional decision notes");
            String message = notes.showAndWait().orElse(null);
            if (message != null) { teachingService.review(row.id(), "Approve".equals(value), blankNull(message)); load(); }
        });
    }

    private void createTimetable() {
        if (timetableCreationInProgress) return;
        if (semestersCache.isEmpty()) semestersCache = semesters.findAll();
        if (semestersCache.isEmpty()) throw new IllegalStateException("Create a Semester before creating a timetable Draft.");
        List<Semester> active = semestersCache.stream().filter(Semester::active).toList();
        List<Semester> choices = active.isEmpty() ? semestersCache : active;
        Map<String, Semester> choicesByLabel = new LinkedHashMap<>();
        for (Semester semester : choices) choicesByLabel.put(semester.semesterName() + " [#" + semester.semesterId() + "]", semester);
        List<String> names = List.copyOf(choicesByLabel.keySet());
        ChoiceDialog<String> dialog = new ChoiceDialog<>(names.get(0), names); dialog.setTitle("Create timetable Draft");
        dialog.setHeaderText("Select a Semester for the new Draft timetable.");
        dialog.showAndWait().ifPresent(name -> {
            Semester semester = choicesByLabel.get(name);
            if (semester == null || semester.semesterId() == null) {
                throw new IllegalArgumentException("Select a valid Semester before creating a timetable Draft.");
            }
            createTimetableDraft(semester);
        });
    }

    private void selectTimetable(TableRowData row) {
        if (row == null || row.id() == null) throw new IllegalArgumentException("Select a timetable version.");
        Timetable selected = timetablesCache.stream()
                .filter(t -> Objects.equals(t.timetableId(), row.id()))
                .filter(t -> Objects.equals(t.semester().semesterId(), selectedSemesterId))
                .findFirst().orElseThrow(() -> new IllegalArgumentException(
                        "The selected timetable version is not available for this Semester. Refresh and try again."));
        selectedTimetableId = selected.timetableId();
        load();
    }

    private void createTimetableDraft(Semester semester) {
        if (timetableCreationInProgress) return;
        timetableCreationInProgress = true;
        String target = AdminManagementView.TIMETABLE;
        long requestGeneration = ++loadGeneration;
        view.showLoading(target);
        Task<Integer> task = new Task<>() {
            @Override protected Integer call() { return timetableService.createDraft(semester); }
        };
        task.setOnSucceeded(event -> {
            timetableCreationInProgress = false;
            selectedSemesterId = semester.semesterId();
            selectedTimetableId = task.getValue();
            if (!isCurrentLoad(target, requestGeneration)) return;
            Alert success = new Alert(Alert.AlertType.INFORMATION,
                    "Draft timetable #" + task.getValue() + " was created for " + semester.semesterName() + ".");
            success.setHeaderText("Draft created"); success.showAndWait();
            load();
        });
        task.setOnFailed(event -> {
            timetableCreationInProgress = false;
            Throwable failure = task.getException();
            if (failure instanceof JdbcTransactionManager.PostCommitCleanupException) {
                LOG.log(Level.SEVERE, "Draft timetable committed but connection cleanup failed", failure);
                selectedSemesterId = semester.semesterId();
                selectedTimetableId = null;
                if (isCurrentLoad(target, requestGeneration)) {
                    Alert committed = new Alert(Alert.AlertType.INFORMATION,
                            "The Draft was committed, but database connection cleanup reported an error. "
                                    + "The selected Semester will be refreshed.");
                    committed.setHeaderText("Draft committed"); committed.showAndWait();
                    load();
                }
                return;
            }
            LOG.log(Level.SEVERE, "Failed to create Draft timetable", failure);
            if (isCurrentLoad(target, requestGeneration)) {
                showError(failure instanceof RuntimeException runtime ? runtime
                        : new IllegalStateException("Unable to create the timetable Draft", failure));
                load();
            }
        });
        Thread worker = new Thread(task, "unical-admin-create-timetable-draft");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException failure) {
            timetableCreationInProgress = false;
            LOG.log(Level.SEVERE, "Could not start Draft timetable creation", failure);
            if (isCurrentLoad(target, requestGeneration)) {
                showError(new IllegalStateException("Unable to start timetable Draft creation", failure));
                load();
            }
        }
    }

    private void createDraftSession(TableRowData row) {
        if (sessionCreationInProgress) return;
        if (row == null || row.id() == null || !Objects.equals(row.id(), selectedTimetableId)) {
            throw new IllegalArgumentException("Select the current Draft timetable before adding a Session.");
        }
        Timetable selected = timetablesCache.stream()
                .filter(value -> Objects.equals(value.timetableId(), row.id()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException(
                        "The selected Draft is no longer available. Refresh and try again."));
        if (selected.status() != TimetableStatus.Draft || !"Draft".equals(row.status())) {
            throw new IllegalStateException("Sessions can be added only to a Draft timetable.");
        }
        sessionCreationInProgress = true;
        int timetableId = selected.timetableId();
        int semesterId = selected.semester().semesterId();
        long requestGeneration = ++loadGeneration;
        Task<DraftSessionChoices> task = new Task<>() {
            @Override protected DraftSessionChoices call() {
                authorization.requireAdminForUserManagement();
                SchedulingConfiguration configuration = configurationRepository.findActive()
                        .orElseThrow(() -> new IllegalStateException("An active Scheduling Configuration is required."));
                List<TeachingAssignment> approved = assignmentRepository.findAll().stream()
                        .filter(value -> value.status() == AssignmentStatus.Approved)
                        .filter(value -> value.semesterId() == selected.semester().semesterId())
                        .toList();
                List<DraftAssignmentChoice> assignmentsForDialog = new ArrayList<>();
                Map<Integer, Course> courseById = index(courses.findAll(), Course::courseId);
                Map<Integer, StudentGroup> groupById = index(groups.findAll(), StudentGroup::groupId);
                for (TeachingAssignment assignment : approved) {
                    Course course = courseById.get(assignment.courseId());
                    if (course == null || !course.active()
                            || levels.findById(assignment.academicLevelId()).filter(AcademicLevel::active).isEmpty()) continue;
                    String instructorName = users.findById(assignment.instructorId()).map(User::fullName)
                            .orElse("Instructor " + assignment.instructorId());
                    for (TeachingAssignmentGroup link : assignment.groups()) {
                        StudentGroup group = groupById.get(link.groupId());
                        if (group == null || !group.active() || group.academicLevelId() != assignment.academicLevelId()
                                || group.departmentId() != course.departmentId()) continue;
                        assignmentsForDialog.add(new DraftAssignmentChoice(link.assignmentGroupId(), assignment,
                                course.courseName(), instructorName, group));
                    }
                }
                List<Resource> availableResources = resourceRepository.findAll().stream()
                        .filter(Resource::active)
                        .filter(value -> value.availabilityStatus() == ResourceAvailability.Available)
                        .toList();
                return new DraftSessionChoices(List.copyOf(assignmentsForDialog), availableResources,
                        configuration, selected.semester());
            }
        };
        task.setOnSucceeded(event -> {
            if (!isCurrentLoad(AdminManagementView.TIMETABLE, requestGeneration)) {
                sessionCreationInProgress = false;
                return;
            }
            sessionCreationInProgress = false;
            try {
                DraftSessionSelection selection = showDraftSessionDialog(task.getValue());
                if (selection != null) submitDraftSession(timetableId, semesterId, selection);
            } catch (RuntimeException failure) {
                showError(failure);
            }
        });
        task.setOnFailed(event -> {
            sessionCreationInProgress = false;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to load Draft Session options", failure);
            if (isCurrentLoad(AdminManagementView.TIMETABLE, requestGeneration)) showError(
                    failure instanceof RuntimeException runtime ? runtime
                            : new IllegalStateException("Unable to load Draft Session options", failure));
        });
        Thread worker = new Thread(task, "unical-admin-load-draft-session-options");
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            sessionCreationInProgress = false;
            LOG.log(Level.SEVERE, "Unable to start Draft Session option loading", failure);
            showError(failure);
        }
    }

    private DraftSessionSelection showDraftSessionDialog(DraftSessionChoices choices) {
        if (choices.assignments().isEmpty()) {
            throw new IllegalStateException("No eligible Approved Teaching Assignment groups exist for this Draft Semester.");
        }
        ComboBox<DraftAssignmentChoice> assignmentChoice = new ComboBox<>();
        assignmentChoice.getItems().setAll(choices.assignments());
        assignmentChoice.getSelectionModel().selectFirst();
        ComboBox<DayOfWeek> dayChoice = new ComboBox<>();
        choices.configuration().studyDays().stream().map(ConfiguredStudyDay::day)
                .sorted(Comparator.comparingInt(Enum::ordinal)).forEach(dayChoice.getItems()::add);
        if (!dayChoice.getItems().isEmpty()) dayChoice.getSelectionModel().selectFirst();
        ComboBox<java.time.LocalTime> timeChoice = new ComboBox<>();
        choices.configuration().startTimes().stream().map(ConfiguredStartTime::startTime).sorted()
                .forEach(timeChoice.getItems()::add);
        if (!timeChoice.getItems().isEmpty()) timeChoice.getSelectionModel().selectFirst();
        ComboBox<Resource> resourceChoice = new ComboBox<>();
        Label resourceFeedback = new Label(); resourceFeedback.setWrapText(true);
        resourceFeedback.getStyleClass().add("dashboard-error");
        resourceChoice.setConverter(new StringConverter<>() {
            @Override public String toString(Resource value) {
                return value == null ? "" : value.resourceName() + " · " + value.resourceType()
                        + " · capacity " + value.capacity();
            }
            @Override public Resource fromString(String value) { return null; }
        });
        Runnable refreshResources = () -> {
            DraftAssignmentChoice selectedAssignment = assignmentChoice.getValue();
            if (selectedAssignment == null) { resourceChoice.getItems().clear(); return; }
            ResourceType requiredType = selectedAssignment.assignment().sessionType() == SessionType.Lecture
                    ? null : ResourceType.Laboratory;
            List<Resource> eligible = choices.resources().stream()
                    .filter(resource -> resource.capacity() >= selectedAssignment.group().expectedStudentCount())
                    .filter(resource -> requiredType == null
                            ? resource.resourceType() == ResourceType.Classroom
                                    || resource.resourceType() == ResourceType.LectureHall
                                    || resource.resourceType() == ResourceType.Auditorium
                            : resource.resourceType() == requiredType)
                    .toList();
            resourceChoice.getItems().setAll(eligible);
            resourceChoice.getSelectionModel().clearSelection();
            resourceFeedback.setText(eligible.isEmpty()
                    ? "No active, available resource of a suitable type and capacity is available for this assignment."
                    : "Choose a resource; none is selected automatically.");
        };
        assignmentChoice.setOnAction(event -> refreshResources.run());
        refreshResources.run();
        Label relationship = new Label(); relationship.setWrapText(true);
        relationship.getStyleClass().add("am-detail-copy");
        assignmentChoice.valueProperty().addListener((observable, oldValue, value) ->
                relationship.setText(value == null ? "" : value.summary()));
        if (assignmentChoice.getValue() != null) relationship.setText(assignmentChoice.getValue().summary());

        GridPane fields = new GridPane(); fields.setHgap(12); fields.setVgap(12);
        Label recurrenceInfo = new Label("Semester: " + choices.semester().startDate() + " through "
                + choices.semester().endDate() + " · Weekly recurrence · 120 minutes");
        recurrenceInfo.setWrapText(true);
        recurrenceInfo.getStyleClass().add("am-detail-copy");
        fields.add(recurrenceInfo, 0, 0, 2, 1);
        fields.addRow(1, new Label("Approved assignment / group"), assignmentChoice);
        fields.add(relationship, 1, 2);
        fields.addRow(3, new Label("Study day"), dayChoice);
        fields.addRow(4, new Label("Configured start time"), timeChoice);
        fields.addRow(5, new Label("Suitable resource"), resourceChoice);
        fields.add(resourceFeedback, 1, 6);
        if (dayChoice.getItems().isEmpty() || timeChoice.getItems().isEmpty()) {
            Label configurationFeedback = new Label("The active Scheduling Configuration has no selectable study days or start times.");
            configurationFeedback.setWrapText(true);
            configurationFeedback.getStyleClass().add("dashboard-error");
            fields.add(configurationFeedback, 0, 7, 2, 1);
        }
        fields.setPrefWidth(620);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(stage);
        dialog.setTitle("Add Session to Draft");
        dialog.setHeaderText("Create a weekly 120-minute Session in the selected Draft timetable.");
        dialog.getDialogPane().getButtonTypes().setAll(new ButtonType("Add Session", ButtonBar.ButtonData.OK_DONE), ButtonType.CANCEL);
        dialog.getDialogPane().setContent(fields);
        Button submit = (Button) dialog.getDialogPane().lookupButton(dialog.getDialogPane().getButtonTypes().getFirst());
        Runnable validateControls = () -> submit.setDisable(assignmentChoice.getValue() == null
                || dayChoice.getValue() == null || timeChoice.getValue() == null || resourceChoice.getValue() == null);
        validateControls.run();
        assignmentChoice.valueProperty().addListener((observable, oldValue, value) -> validateControls.run());
        dayChoice.valueProperty().addListener((observable, oldValue, value) -> validateControls.run());
        timeChoice.valueProperty().addListener((observable, oldValue, value) -> validateControls.run());
        resourceChoice.valueProperty().addListener((observable, oldValue, value) -> validateControls.run());
        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty() || result.get().getButtonData() != ButtonBar.ButtonData.OK_DONE) return null;
        DraftAssignmentChoice chosen = Objects.requireNonNull(assignmentChoice.getValue());
        return new DraftSessionSelection(chosen.assignmentGroupId(), dayChoice.getValue(),
                timeChoice.getValue(), resourceChoice.getValue().resourceId());
    }

    private void submitDraftSession(int timetableId, int semesterId, DraftSessionSelection selection) {
        if (sessionCreationInProgress) return;
        sessionCreationInProgress = true;
        long requestGeneration = ++loadGeneration;
        view.showLoading(AdminManagementView.TIMETABLE);
        Task<DraftSessionCreationService.CreatedSession> task = new Task<>() {
            @Override protected DraftSessionCreationService.CreatedSession call() {
                return draftSessionCreationService.createWeeklySession(timetableId,
                        semesterId, selection.assignmentGroupId(), selection.day(), selection.startTime(),
                        selection.resourceId());
            }
        };
        task.setOnSucceeded(event -> {
            sessionCreationInProgress = false;
            DraftSessionCreationService.CreatedSession created = task.getValue();
            if (!isCurrentLoad(AdminManagementView.TIMETABLE, requestGeneration)) return;
            Alert success = new Alert(Alert.AlertType.INFORMATION, "Session #" + created.sessionId()
                    + " and " + created.occurrenceCount() + " future occurrence(s) were added to the selected Draft.");
            success.setHeaderText("Session added"); success.showAndWait();
            load();
        });
        task.setOnFailed(event -> {
            sessionCreationInProgress = false;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Failed to add Session to Draft timetable " + timetableId, failure);
            if (failure instanceof JdbcTransactionManager.PostCommitCleanupException) {
                if (isCurrentLoad(AdminManagementView.TIMETABLE, requestGeneration)) {
                    Alert committed = new Alert(Alert.AlertType.INFORMATION,
                            "The Session was committed, but closing the database connection failed. "
                                    + "The selected Draft will be refreshed to confirm its persisted state.");
                    committed.setHeaderText("Session committed"); committed.showAndWait();
                    load();
                }
                return;
            }
            if (isCurrentLoad(AdminManagementView.TIMETABLE, requestGeneration)) {
                showError(failure instanceof RuntimeException runtime ? runtime
                        : new IllegalStateException("Unable to add the Session", failure));
                load();
            }
        });
        Thread worker = new Thread(task, "unical-admin-create-draft-session");
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            sessionCreationInProgress = false;
            LOG.log(Level.SEVERE, "Unable to start Draft Session creation", failure);
            if (isCurrentLoad(AdminManagementView.TIMETABLE, requestGeneration)) {
                showError(failure);
                load();
            }
        }
    }

    private record DraftSessionChoices(List<DraftAssignmentChoice> assignments, List<Resource> resources,
                                       SchedulingConfiguration configuration, Semester semester) { }
    private record DraftAssignmentChoice(int assignmentGroupId, TeachingAssignment assignment,
                                         String courseName, String instructorName, StudentGroup group) {
        @Override public String toString() { return courseName + " · " + group.groupName() + " · " + assignment.sessionType(); }
        String summary() { return "Course: " + courseName + "\nInstructor: " + instructorName
                + "\nGroup: " + group.groupName() + "\nSession type: " + assignment.sessionType(); }
    }
    private record DraftSessionSelection(int assignmentGroupId, DayOfWeek day,
                                         java.time.LocalTime startTime, int resourceId) { }

    private void publish(TableRowData row) {
        if (row == null || row.id() == null) throw new IllegalStateException("No timetable is selected.");
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Publication validates every required Session, occurrence, allocation, conflict, availability, capacity, and maintenance rule.", ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText("Publish timetable?");
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) { timetableService.publish(row.id()); load(); }
    }

    private void createResource() {
        String[] f = form("Add Resource", "Resource name", "Resource code", "Type (Classroom, LectureHall, Auditorium, Laboratory)", "Location", "Capacity");
        if (f == null) return;
        ResourceType type = ResourceType.valueOf(f[2].trim());
        resourceService.create(new Resource(null, f[0].trim(), f[1].trim(), type, blankNull(f[3]), Integer.parseInt(f[4]), ResourceAvailability.Available, true)); load();
    }

    private void editResource(TableRowData row) {
        Resource old = findResource(row);
        String[] f = formPrefilled("Edit Resource", new String[]{"Resource name", "Resource code", "Type", "Location", "Capacity"},
                new String[]{old.resourceName(), old.resourceCode(), old.resourceType().name(), old.location() == null ? "" : old.location(), Integer.toString(old.capacity())});
        if (f == null) return;
        resourceService.update(new Resource(old.resourceId(), f[0].trim(), f[1].trim(), ResourceType.valueOf(f[2].trim()), blankNull(f[3]),
                Integer.parseInt(f[4]), old.availabilityStatus(), old.active())); load();
    }
    private void toggleAvailability(TableRowData row) {
        Resource resource = findResource(row);
        ResourceAvailability next = resource.availabilityStatus() == ResourceAvailability.Available ? ResourceAvailability.Unavailable : ResourceAvailability.Available;
        resourceService.updateAvailability(resource.resourceId(), next); load();
    }
    private void deactivateResource(TableRowData row) {
        Resource resource = findResource(row);
        if (!resource.active()) return;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "The resource will be marked inactive. Historical allocations are preserved.", ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText("Deactivate resource?");
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) { resourceService.deactivate(resource.resourceId()); load(); }
    }
    private void manageMaintenance(TableRowData row) {
        Resource resource = findResource(row);
        List<MaintenancePeriod> periods = maintenanceService.findByResourceId(resource.resourceId());
        List<String> options = new ArrayList<>(); options.add("Create a maintenance period");
        periods.forEach(period -> options.add("Edit period " + period.maintenanceId() + " · " + period.startDateTime()));
        ChoiceDialog<String> choice = new ChoiceDialog<>(options.get(0), options);
        choice.setTitle("Manage maintenance"); choice.setHeaderText("Create or edit a recorded maintenance period.");
        Optional<String> selected = choice.showAndWait(); if (selected.isEmpty()) return;
        MaintenancePeriod current = periods.stream().filter(p -> selected.get().startsWith("Edit period " + p.maintenanceId() + " ·")).findFirst().orElse(null);
        String[] f = current == null
                ? form("Add Maintenance Period", "Start (yyyy-MM-ddTHH:mm)", "End (yyyy-MM-ddTHH:mm)", "Description")
                : formPrefilled("Edit Maintenance Period", new String[]{"Start (yyyy-MM-ddTHH:mm)", "End (yyyy-MM-ddTHH:mm)", "Description"},
                        new String[]{current.startDateTime().toString(), current.endDateTime().toString(), current.description() == null ? "" : current.description()});
        if (f == null) return;
        int id;
        if (current == null) id = maintenanceService.create(resource.resourceId(), LocalDateTime.parse(f[0]), LocalDateTime.parse(f[1]), blankNull(f[2]));
        else { maintenanceService.update(current.maintenanceId(), resource.resourceId(), LocalDateTime.parse(f[0]), LocalDateTime.parse(f[1]), blankNull(f[2])); id = current.maintenanceId(); }
        List<MaintenanceManagementService.AffectedSession> affected = maintenanceService.findAffectedSessions(id);
        Alert result = new Alert(Alert.AlertType.INFORMATION);
        result.setHeaderText("Maintenance period saved");
        result.setContentText(affected.isEmpty() ? "No scheduled Session allocations overlap this maintenance period."
                : "These scheduled Sessions need Admin review; none were automatically cancelled:\n" + affected.stream()
                        .map(a -> "Session " + a.session().sessionId() + " · occurrence " + a.occurrence().occurrenceId()).collect(java.util.stream.Collectors.joining("\n")));
        result.showAndWait(); load();
    }

    private void showDetails(TableRowData row) {
        if (row == null) return;
        if (screen.equals(AdminManagementView.RESOURCES)) {
            view.setResourceDetails(row); return;
        }
        Alert info = new Alert(Alert.AlertType.INFORMATION, row.detail(), ButtonType.OK);
        info.setHeaderText("Record details"); info.showAndWait();
    }
    private Resource findResource(TableRowData row) {
        if (row == null || row.id() == null) throw new IllegalArgumentException("Select a Resource first.");
        return resourceService.findById(row.id()).orElseThrow(() -> new IllegalArgumentException("Resource does not exist."));
    }

    private String[] form(String title, String... labels) {
        return formPrefilled(title, labels, new String[labels.length]);
    }
    private String[] formPrefilled(String title, String[] labels, String[] initial) {
        Dialog<String[]> dialog = new Dialog<>(); dialog.setTitle(title); dialog.setHeaderText(title);
        ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        GridPane grid = new GridPane(); grid.setHgap(12); grid.setVgap(10); grid.setPadding(new javafx.geometry.Insets(15));
        List<TextField> fields = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) { TextField input = new TextField(initial[i]); input.setPromptText(labels[i]); fields.add(input); grid.add(new Label(labels[i]), 0, i); grid.add(input, 1, i); }
        dialog.getDialogPane().setContent(grid);
        dialog.setResultConverter(button -> button == save ? fields.stream().map(TextField::getText).toArray(String[]::new) : null);
        Optional<String[]> result = dialog.showAndWait();
        if (result.isEmpty()) return null;
        for (int i = 0; i < result.get().length; i++) {
            if (result.get()[i] == null || result.get()[i].isBlank()) {
                if (!(title.equals("Add Department") && i == 1) && !(title.equals("Add Course") && i == 2)
                        && !(title.equals("Add Resource") && i == 3)
                        && !(title.equals("Edit Resource") && i == 3)
                        && !(title.equals("Assign Student Membership") && i == 3)
                        && !(title.equals("Add Maintenance Period") && i == 2)
                        && !(title.equals("Edit Maintenance Period") && i == 2)) throw new IllegalArgumentException(labels[i] + " is required.");
            }
        }
        return result.get();
    }

    private void showError(RuntimeException e) {
        LOG.log(Level.WARNING, "Admin screen action failed", e);
        String details = (e instanceof IllegalArgumentException || e instanceof IllegalStateException)
                && e.getMessage() != null ? e.getMessage()
                : "The operation could not be completed. Check the entered values and database availability.";
        Alert alert = new Alert(Alert.AlertType.ERROR, details);
        alert.setHeaderText("Admin management"); alert.showAndWait();
    }
    private String deptName(List<Department> list, int id) { return list.stream().filter(d -> Objects.equals(d.departmentId(), id)).map(Department::departmentName).findFirst().orElse("—"); }
    private String levelName(List<AcademicLevel> list, int id) { return list.stream().filter(l -> Objects.equals(l.academicLevelId(), id)).map(AcademicLevel::levelName).findFirst().orElse("—"); }
    private static String text(Object value) { return value == null ? "—" : value.toString(); }
    private static String safe(String value) { return value == null || value.isBlank() ? "—" : value; }
    private static String blankNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static List<String> prepend(String first, List<String> rest) { List<String> values = new ArrayList<>(); values.add(first); values.addAll(rest); return values.stream().distinct().toList(); }
    private static String titleCase(String value) { if (value == null || value.isBlank()) return ""; return value.substring(0,1).toUpperCase(Locale.ROOT) + value.substring(1).toLowerCase(Locale.ROOT); }
    private static String capacityBand(int capacity) { return capacity <= 30 ? "1–30" : capacity <= 60 ? "31–60" : "61+"; }
    private static <T> Map<Integer, T> index(List<T> values, java.util.function.Function<T, Integer> key) { Map<Integer,T> result = new HashMap<>(); for (T value : values) result.put(key.apply(value), value); return result; }
    private record TimetableLoadResult(ScreenData screenData, Integer semesterId, Integer timetableId,
                                       List<Semester> semesters, List<Timetable> timetables) {
        private TimetableLoadResult {
            semesters = List.copyOf(semesters);
            timetables = List.copyOf(timetables);
        }
    }
}
