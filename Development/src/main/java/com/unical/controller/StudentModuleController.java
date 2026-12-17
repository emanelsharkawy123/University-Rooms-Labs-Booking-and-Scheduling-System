package com.unical.controller;

import com.unical.model.Notification;
import com.unical.model.User;
import com.unical.service.AuthorizationService;
import com.unical.service.StudentModuleService;
import com.unical.view.StudentDashboardView;
import com.unical.view.StudentModuleView;
import com.unical.view.StudentNotificationsView;
import com.unical.view.StudentSessionDetailsView;
import com.unical.view.StudentTimetableView;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** Owns Student module navigation and reuses one decorated application Scene across Screens 26–29. */
public final class StudentModuleController {
    private static final Logger LOG = Logger.getLogger(StudentModuleController.class.getName());
    private static final String DASHBOARD = "Student Dashboard";
    private static final String TIMETABLE = "My Group Timetable";
    private static final String DETAILS = "Session Details";
    private static final String NOTIFICATIONS = "Notifications";
    private final Stage stage;
    private final AuthorizationService authorization;
    private final StudentModuleService students;
    private final Runnable logoutAction;
    private final Runnable loginAction;
    private final StudentDashboardView dashboard = new StudentDashboardView();
    private final StudentTimetableView timetable = new StudentTimetableView();
    private final StudentSessionDetailsView details = new StudentSessionDetailsView();
    private final StudentNotificationsView notifications = new StudentNotificationsView();
    private final StudentModuleView shell;
    private Scene scene;
    private String screen = DASHBOARD;
    private Integer selectedOccurrenceId;
    private long screenGeneration;

    public StudentModuleController(Stage stage, AuthorizationService authorization,
                                   StudentModuleService students, Runnable logoutAction,
                                   Runnable loginAction) {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.students = Objects.requireNonNull(students, "students");
        this.logoutAction = Objects.requireNonNull(logoutAction, "logoutAction");
        this.loginAction = Objects.requireNonNull(loginAction, "loginAction");
        this.shell = new StudentModuleView(this::navigate, logoutAction);
        dashboard.setActions(this::showDetails, this::showTimetable, this::showNotifications);
        timetable.onOpenSession(this::showDetails);
        details.onBack(this::showTimetable);
        notifications.onMarkAsRead(this::markNotificationAsRead);
    }

    public void show() {
        User actor;
        try {
            actor = authorization.requireStudentReadOwnAcademicData();
        } catch (RuntimeException denied) {
            LOG.log(Level.WARNING, "Student module access was denied", denied);
            loginAction.run();
            return;
        }
        shell.setStudentName(actor.fullName());
        stage.setTitle("UniCal - Student Dashboard");
        if (scene == null) {
            Scene current = stage.getScene();
            double width = current == null || current.getWidth() <= 0 ? 1440 : current.getWidth();
            double height = current == null || current.getHeight() <= 0 ? 1024 : current.getHeight();
            scene = new Scene(shell.root(), width, height);
        }
        stage.setScene(scene);
        stage.show();
        showDashboard();
    }

    private void navigate(String destination) {
        switch (destination) {
            case DASHBOARD -> showDashboard();
            case TIMETABLE -> showTimetable();
            case DETAILS -> {
                if (selectedOccurrenceId == null) showDetailsUnavailable();
                else showDetails(selectedOccurrenceId);
            }
            case NOTIFICATIONS -> showNotifications();
            default -> { }
        }
    }

    private void showDashboard() {
        screen = DASHBOARD;
        long generation = beginScreen(DASHBOARD, "Student Dashboard",
                "Courses, group timetable, upcoming sessions, and notifications.",
                dashboard.root());
        Task<StudentModuleService.DashboardData> task = new Task<>() {
            @Override protected StudentModuleService.DashboardData call() { return students.dashboard(); }
        };
        task.setOnSucceeded(event -> {
            if (!current(generation, DASHBOARD)) return;
            StudentModuleService.DashboardData data = task.getValue();
            shell.setStudentName(data.student().fullName());
            shell.setSemester(data.semester() == null ? null : data.semester().semesterName());
            dashboard.setData(data);
        });
        task.setOnFailed(event -> failed("Unable to load Student dashboard", task.getException(), generation));
        start(task, "unical-student-dashboard", generation);
    }

    private void showTimetable() {
        screen = TIMETABLE;
        long generation = beginScreen(TIMETABLE, "My Group Timetable",
                "Weekly sessions for your assigned student group.", timetable.root());
        Task<StudentModuleService.TimetableData> task = new Task<>() {
            @Override protected StudentModuleService.TimetableData call() { return students.timetable(); }
        };
        task.setOnSucceeded(event -> {
            if (!current(generation, TIMETABLE)) return;
            StudentModuleService.TimetableData data = task.getValue();
            shell.setStudentName(data.student().fullName());
            shell.setSemester(data.semester() == null ? null : data.semester().semesterName());
            timetable.setData(data);
        });
        task.setOnFailed(event -> failed("Unable to load your group timetable", task.getException(), generation));
        start(task, "unical-student-timetable", generation);
    }

    private void showDetails(Integer occurrenceId) {
        if (occurrenceId == null) { showDetailsUnavailable(); return; }
        selectedOccurrenceId = occurrenceId;
        screen = DETAILS;
        long generation = beginScreen(DETAILS, "Session Details",
                "Details for a session in your assigned group timetable.", details.root());
        details.setData(null);
        Task<java.util.Optional<StudentModuleService.StudentSession>> task = new Task<>() {
            @Override protected java.util.Optional<StudentModuleService.StudentSession> call() {
                return students.sessionDetails(occurrenceId);
            }
        };
        task.setOnSucceeded(event -> {
            if (!current(generation, DETAILS)) return;
            task.getValue().ifPresentOrElse(value -> {
                shell.setSemester(value.semester() == null ? null : value.semester().semesterName());
                details.setData(value);
            }, () -> details.setData(null));
        });
        task.setOnFailed(event -> failed("Unable to load this session", task.getException(), generation));
        start(task, "unical-student-session-details", generation);
    }

    private void showDetailsUnavailable() {
        screen = DETAILS;
        long generation = beginScreen(DETAILS, "Session Details",
                "Details for a session in your assigned group timetable.", details.root());
        selectedOccurrenceId = null;
        details.setData(null);
    }

    private void showNotifications() {
        screen = NOTIFICATIONS;
        long generation = beginScreen(NOTIFICATIONS, "Notifications",
                "View notification status and details for your Student account.", notifications.root());
        notifications.setLoading();
        Task<StudentModuleService.NotificationData> task = new Task<>() {
            @Override protected StudentModuleService.NotificationData call() { return students.notificationData(); }
        };
        task.setOnSucceeded(event -> {
            if (!current(generation, NOTIFICATIONS)) return;
            StudentModuleService.NotificationData data = task.getValue();
            shell.setSemester(data.semester() == null ? null : data.semester().semesterName());
            List<Notification> values = data.notifications();
            long unread = values.stream().filter(item -> !item.isRead()).count();
            notifications.setNotifications(values, unread);
        });
        task.setOnFailed(event -> {
            if (!current(generation, NOTIFICATIONS)) return;
            LOG.log(Level.SEVERE, "Unable to load Student notifications", task.getException());
            if (task.getException() instanceof SecurityException) loginAction.run();
            else notifications.setError(message(task.getException(), "Unable to load notifications."));
        });
        start(task, "unical-student-notifications", generation);
    }

    private void markNotificationAsRead(int notificationId) {
        long generation = screenGeneration;
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                students.markNotificationAsRead(notificationId);
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            if (current(generation, NOTIFICATIONS)) showNotifications();
        });
        task.setOnFailed(event -> {
            if (!current(generation, NOTIFICATIONS)) return;
            LOG.log(Level.SEVERE, "Unable to mark Student notification as read", task.getException());
            if (task.getException() instanceof SecurityException) loginAction.run();
            else notifications.setError(message(task.getException(), "Unable to update notification status."));
        });
        start(task, "unical-student-notification-read", generation);
    }

    private long beginScreen(String selected, String title, String description, javafx.scene.Parent content) {
        long generation = ++screenGeneration;
        shell.showScreen(selected, title, description, content);
        shell.setSemester(null);
        return generation;
    }

    private boolean current(long generation, String expectedScreen) {
        return generation == screenGeneration && expectedScreen.equals(screen) && scene != null
                && stage.getScene() == scene;
    }

    private void failed(String operation, Throwable failure, long generation) {
        if (!current(generation, screen)) return;
        LOG.log(Level.SEVERE, operation, failure);
        if (failure instanceof SecurityException) loginAction.run();
        else shell.showMessage(message(failure, operation + ". Check database availability."), true);
    }

    private void start(Task<?> task, String threadName, long generation) {
        Thread worker = new Thread(task, threadName);
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start " + threadName, failure);
            if (generation == screenGeneration) shell.showMessage(message(failure, "Unable to start screen operation."), true);
        }
    }

    private static String message(Throwable failure, String fallback) {
        return failure == null || failure.getMessage() == null || failure.getMessage().isBlank()
                ? fallback : failure.getMessage();
    }
}
