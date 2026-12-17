package com.unical.controller;

import com.unical.model.Admin;
import com.unical.model.AuditLog;
import com.unical.model.Notification;
import com.unical.model.Semester;
import com.unical.model.User;
import com.unical.repository.SemesterRepository;
import com.unical.repository.UserRepository;
import com.unical.service.AuditLogService;
import com.unical.service.AuthorizationService;
import com.unical.service.NotificationService;
import com.unical.view.AdminNotificationsHistoryView;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** Owns the Admin notification and audit-history screen and its asynchronous read model. */
public final class AdminNotificationsHistoryController {
    private static final Logger LOG = Logger.getLogger(AdminNotificationsHistoryController.class.getName());
    private final Stage stage;
    private final AuthorizationService authorization;
    private final NotificationService notifications;
    private final AuditLogService auditLogs;
    private final UserRepository users;
    private final SemesterRepository semesters;
    private final Runnable logout;
    private final Runnable login;
    private final Consumer<String> navigation;
    private AdminNotificationsHistoryView notificationsView;
    private AdminNotificationsHistoryView auditHistoryView;
    private AdminNotificationsHistoryView view;
    private Scene notificationsScene;
    private Scene auditHistoryScene;
    private Scene scene;
    private long generation;
    private String currentScreen = "notifications";
    private boolean notificationWriteInProgress;

    public AdminNotificationsHistoryController(Stage stage, AuthorizationService authorization,
                                               NotificationService notifications, AuditLogService auditLogs,
                                               UserRepository users, SemesterRepository semesters,
                                               Runnable logout, Runnable login,
                                               Consumer<String> navigation) {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.auditLogs = Objects.requireNonNull(auditLogs, "auditLogs");
        this.users = Objects.requireNonNull(users, "users");
        this.semesters = Objects.requireNonNull(semesters, "semesters");
        this.logout = Objects.requireNonNull(logout, "logout");
        this.login = Objects.requireNonNull(login, "login");
        this.navigation = Objects.requireNonNull(navigation, "navigation");
    }

    public void show(String initialTab) {
        currentScreen = "history".equals(initialTab) ? "history" : "notifications";
        User actor;
        try {
            actor = authorization.requireAdminForUserManagement();
            if (!(actor instanceof Admin) || actor.userId() == null) {
                throw new SecurityException("An authenticated Admin account is required");
            }
        } catch (RuntimeException denied) {
            LOG.log(Level.WARNING, "Admin notifications/history access was denied", denied);
            login.run();
            return;
        }

        boolean historyScreen = "history".equals(currentScreen);
        if (historyScreen) {
            if (auditHistoryView == null) auditHistoryView = new AdminNotificationsHistoryView(
                    actor.fullName(), "history", logout, navigation, this::markAsRead);
            view = auditHistoryView;
        } else {
            if (notificationsView == null) notificationsView = new AdminNotificationsHistoryView(
                    actor.fullName(), "notifications", logout, navigation, this::markAsRead);
            view = notificationsView;
        }
        view.showTab(currentScreen);
        view.showLoading();
        Scene screenScene = historyScreen ? auditHistoryScene : notificationsScene;
        if (screenScene == null) {
            Scene current = stage.getScene();
            double width = current == null || current.getWidth() <= 0 ? 1440 : current.getWidth();
            double height = current == null || current.getHeight() <= 0 ? 1024 : current.getHeight();
            screenScene = new Scene(view.root(), width, height);
            if (historyScreen) auditHistoryScene = screenScene;
            else notificationsScene = screenScene;
        }
        scene = screenScene;
        stage.setTitle("UniCal - " + ("history".equals(currentScreen) ? "Audit History" : "Notifications Management"));
        stage.setScene(scene);
        stage.show();

        long requestGeneration = ++generation;
        boolean loadHistory = "history".equals(currentScreen);
        Task<ScreenData> task = new Task<>() {
            @Override protected ScreenData call() {
                User persisted = users.findById(actor.userId()).orElse(null);
                if (!(persisted instanceof Admin currentAdmin)
                        || currentAdmin.accountStatus() != com.unical.model.AccountStatus.ACTIVE) {
                    throw new SecurityException("The authenticated Admin account is no longer active");
                }
                List<Notification> notificationRows = loadHistory ? List.of()
                        : notifications.findHistoryForCurrentUser();
                List<AuditLog> auditRows = loadHistory ? auditLogs.findAccessibleForCurrentUser() : List.of();
                Map<Integer, String> actorNames = loadHistory ? users.findAll().stream()
                        .filter(user -> user.userId() != null)
                        .collect(Collectors.toMap(User::userId, User::fullName, (first, ignored) -> first)) : Map.of();
                List<Semester> active = semesters.findAll().stream().filter(Semester::active).toList();
                String activeName = active.size() == 1 ? active.getFirst().semesterName() : null;
                return new ScreenData(activeName, notificationRows, auditRows, actorNames);
            }
        };
        task.setOnSucceeded(event -> {
            if (isCurrent(requestGeneration)) view.setData(task.getValue());
        });
        task.setOnFailed(event -> {
            if (!isCurrent(requestGeneration)) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to load Admin notifications and audit history", failure);
            if (failure instanceof SecurityException) login.run();
            else view.showError(message(failure, loadHistory
                    ? "Unable to load audit history." : "Unable to load your notifications."));
        });
        start(task, requestGeneration);
    }

    private void markAsRead(int notificationId) {
        if (notificationWriteInProgress || !"notifications".equals(currentScreen)) return;
        notificationWriteInProgress = true;
        view.showLoading();
        long actionGeneration = ++generation;
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                notifications.markAsRead(notificationId);
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            notificationWriteInProgress = false;
            if (isCurrent(actionGeneration)) {
                show("notifications");
            }
        });
        task.setOnFailed(event -> {
            notificationWriteInProgress = false;
            if (!isCurrent(actionGeneration)) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to mark Admin notification as read", failure);
            if (failure instanceof SecurityException) login.run();
            else view.showError(message(failure, "Unable to update notification read status."));
        });
        start(task, actionGeneration);
    }

    private void start(Task<?> task, long requestGeneration) {
        Thread worker = new Thread(task, "unical-admin-notifications-history");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start Admin notifications/history load", failure);
            notificationWriteInProgress = false;
            if (isCurrent(requestGeneration)) view.showError(message(failure, "Unable to start this screen's data load."));
        }
    }

    private static String message(Throwable failure, String fallback) {
        return failure == null || failure.getMessage() == null || failure.getMessage().isBlank()
                ? fallback : failure.getMessage();
    }

    private boolean isCurrent(long requestGeneration) {
        return requestGeneration == generation && scene != null && stage.getScene() == scene;
    }

    public record ScreenData(String activeSemester, List<Notification> notifications,
                             List<AuditLog> auditEntries, Map<Integer, String> actorNames) {
        public ScreenData {
            notifications = List.copyOf(notifications);
            auditEntries = List.copyOf(auditEntries);
            actorNames = Map.copyOf(actorNames);
        }
    }
}
