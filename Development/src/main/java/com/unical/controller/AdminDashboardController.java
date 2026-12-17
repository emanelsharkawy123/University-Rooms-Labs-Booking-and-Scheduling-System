package com.unical.controller;

import com.unical.service.AdminDashboardService;
import com.unical.service.SessionManager;
import com.unical.service.UserManagementService;
import com.unical.config.DatabaseConfig;
import com.unical.repository.UserRepository;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.NotificationRepository;
import com.unical.repository.SemesterRepository;
import com.unical.repository.AvailabilityChangeRequestRepository;
import com.unical.repository.RequestWorkflowRepository;
import com.unical.repository.SessionRequestRepository;
import com.unical.service.AuthorizationService;
import com.unical.service.AuditLogService;
import com.unical.service.NotificationService;
import com.unical.service.RequestQueryService;
import com.unical.service.RequestWorkflowService;
import com.unical.view.AdminDashboardView;
import com.unical.model.Semester;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.stage.Stage;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Loads and routes the Admin Dashboard without blocking the JavaFX Application Thread. */
public final class AdminDashboardController {
    private static final Logger LOGGER = Logger.getLogger(AdminDashboardController.class.getName());
    private final Stage stage;
    private final SessionManager sessions;
    private final Supplier<AdminDashboardService> dashboardServices;
    private final Supplier<UserManagementService> userManagementServices;
    private final Runnable loginAction;
    private final Runnable logoutAction;
    private final AdminDashboardView view = new AdminDashboardView();
    private Scene dashboardScene;
    private UserManagementController userManagementController;
    private AdminManagementController managementController;
    private RequestsManagementController requestsManagementController;
    private AdminNotificationsHistoryController notificationsHistoryController;
    private AdminDashboardService.DashboardData currentDashboardData;
    private long loadGeneration;

    public AdminDashboardController(Stage stage, SessionManager sessions,
                                    Supplier<AdminDashboardService> dashboardServices,
                                    Supplier<UserManagementService> userManagementServices,
                                    Runnable logoutAction, Runnable loginAction) {
        this.stage = stage; this.sessions = sessions; this.dashboardServices = dashboardServices;
        this.userManagementServices = userManagementServices;
        this.logoutAction = logoutAction;
        this.loginAction = loginAction;
        view.setActions(this::openUserManagement, this::openUserManagement, logoutAction, this::routeAdmin);
    }

    public void show() {
        stage.setTitle("UniCal - Admin Dashboard");
        currentDashboardData = null;
        if (dashboardScene == null) {
            double width = stage.getScene() == null ? 1440 : stage.getScene().getWidth();
            double height = stage.getScene() == null ? 1024 : stage.getScene().getHeight();
            dashboardScene = new Scene(view.root(), width, height);
        }
        stage.setMinWidth(1100); stage.setMinHeight(760);
        stage.setScene(dashboardScene);
        stage.show();
        view.setLoading();
        long requestGeneration = ++loadGeneration;
        Task<AdminDashboardService.DashboardData> task = new Task<>() {
            @Override protected AdminDashboardService.DashboardData call() {
                return dashboardServices.get().load();
            }
        };
        task.setOnSucceeded(event -> {
            if (requestGeneration != loadGeneration || stage.getScene() != dashboardScene) return;
            currentDashboardData = task.getValue();
            view.setData(currentDashboardData);
        });
        task.setOnFailed(event -> {
            if (requestGeneration != loadGeneration || stage.getScene() != dashboardScene) return;
            Throwable cause = task.getException();
            LOGGER.log(cause instanceof SecurityException ? Level.WARNING : Level.SEVERE,
                    "Admin dashboard data load failed", cause);
            if (cause instanceof SecurityException) loginAction.run();
            else view.setError("Unable to load dashboard data. Check database configuration and availability, then sign in again if the session has expired.");
        });
        Thread worker = new Thread(task, "unical-admin-dashboard");
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            LOGGER.log(Level.SEVERE, "Could not start Admin dashboard load", failure);
            if (requestGeneration == loadGeneration && stage.getScene() == dashboardScene) {
                view.setError("Unable to start dashboard data loading.");
            }
        }
    }

    private void openUserManagement() {
        if (userManagementController == null) {
            userManagementController = new UserManagementController(stage, sessions,
                    userManagementServices, this::show, this::routeAdmin);
        }
        userManagementController.show();
    }

    private void routeAdmin(String destination) {
        if ("Dashboard".equals(destination)) { show(); return; }
        if ("User Management".equals(destination)) { openUserManagement(); return; }
        if ("Requests Management".equals(destination)) { openRequestsManagement(); return; }
        if ("Notifications".equals(destination)) { openNotificationsHistory("notifications"); return; }
        if ("Audit History".equals(destination)) { openNotificationsHistory("history"); return; }
        if (!supportsManagementDestination(destination)) {
            view.showUnavailable(destination);
            return;
        }
        if (managementController == null) {
            DatabaseConfig config = DatabaseConfig.localWindowsIntegrated();
            UserRepository users = new UserRepository(config);
            AuthorizationService authorization = new AuthorizationService(sessions, users);
            managementController = new AdminManagementController(stage, sessions, authorization,
                    config, this::show, this::openUserManagement, this::openRequestsManagement,
                    logoutAction, this::activeSemesterName, this::routeAdmin);
        }
        managementController.show(destination);
    }

    private void openNotificationsHistory(String initialTab) {
        if (notificationsHistoryController == null) {
            DatabaseConfig config = DatabaseConfig.localWindowsIntegrated();
            UserRepository users = new UserRepository(config);
            AuthorizationService authorization = new AuthorizationService(sessions, users);
            notificationsHistoryController = new AdminNotificationsHistoryController(stage, authorization,
                    new NotificationService(new NotificationRepository(config), authorization),
                    new AuditLogService(new AuditLogRepository(config), authorization), users,
                    new SemesterRepository(config), logoutAction, loginAction, this::routeAdmin);
        }
        notificationsHistoryController.show(initialTab);
    }

    private void openRequestsManagement() {
        if (requestsManagementController == null) {
            DatabaseConfig config = DatabaseConfig.localWindowsIntegrated();
            UserRepository users = new UserRepository(config);
            AuthorizationService authorization = new AuthorizationService(sessions, users);
            SessionRequestRepository sessionRequests = new SessionRequestRepository(config);
            AvailabilityChangeRequestRepository availabilityRequests =
                    new AvailabilityChangeRequestRepository(config);
            requestsManagementController = new RequestsManagementController(stage, authorization,
                    new RequestQueryService(sessionRequests, availabilityRequests, authorization),
                    new RequestWorkflowService(new RequestWorkflowRepository(config), sessionRequests,
                            availabilityRequests, authorization),
                    this::routeAdmin, logoutAction, loginAction, this::activeSemesterName);
        }
        requestsManagementController.show();
    }

    static boolean supportsManagementDestination(String destination) {
        return java.util.Set.of("Academic Management", "Teaching Assignments", "Timetable Management",
                "Resources Management", "Scheduling Configuration").contains(destination);
    }

    private String activeSemesterName() {
        if (currentDashboardData == null) return null;
        var active = currentDashboardData.semesters().stream().filter(Semester::active).toList();
        return active.size() == 1 ? active.get(0).semesterName() : null;
    }
}
