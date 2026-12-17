package com.unical.controller;

import com.unical.model.Doctor;
import com.unical.model.LabSupervisor;
import com.unical.model.Notification;
import com.unical.model.Request;
import com.unical.model.RequestStatusHistory;
import com.unical.model.RequestValidationRecord;
import com.unical.model.Semester;
import com.unical.model.User;
import com.unical.repository.SemesterRepository;
import com.unical.service.AuthorizationService;
import com.unical.service.NotificationService;
import com.unical.service.RequestQueryService;
import com.unical.service.RequestWorkflowService;
import com.unical.view.MyRequestsNotificationsView;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** Owns the authenticated instructor's request and notification history screen. */
public final class MyRequestsNotificationsController {
    private static final Logger LOG = Logger.getLogger(MyRequestsNotificationsController.class.getName());
    private final Stage stage;
    private final AuthorizationService authorization;
    private final RequestQueryService requestQueries;
    private final RequestWorkflowService requestWorkflow;
    private final NotificationService notifications;
    private final SemesterRepository semesters;
    private final Runnable dashboard;
    private final Runnable schedule;
    private final Runnable sessionRequests;
    private final Runnable weeklyAvailability;
    private final Runnable availabilityChange;
    private final Runnable logout;
    private final Runnable login;
    private MyRequestsNotificationsView view;
    private Scene scene;
    private long generation;
    private long selectionGeneration;
    private boolean notificationWriteInProgress;

    public MyRequestsNotificationsController(Stage stage, AuthorizationService authorization,
                                             RequestQueryService requestQueries,
                                             RequestWorkflowService requestWorkflow,
                                             NotificationService notifications,
                                             SemesterRepository semesters, Runnable dashboard,
                                             Runnable logout, Runnable login) {
        this(stage, authorization, requestQueries, requestWorkflow, notifications, semesters,
                dashboard, dashboard, dashboard, dashboard, dashboard, logout, login);
    }

    public MyRequestsNotificationsController(Stage stage, AuthorizationService authorization,
                                             RequestQueryService requestQueries,
                                             RequestWorkflowService requestWorkflow,
                                             NotificationService notifications,
                                             SemesterRepository semesters, Runnable dashboard,
                                             Runnable schedule, Runnable sessionRequests,
                                             Runnable weeklyAvailability, Runnable availabilityChange,
                                             Runnable logout, Runnable login) {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.requestQueries = Objects.requireNonNull(requestQueries, "requestQueries");
        this.requestWorkflow = Objects.requireNonNull(requestWorkflow, "requestWorkflow");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.semesters = Objects.requireNonNull(semesters, "semesters");
        this.dashboard = Objects.requireNonNull(dashboard, "dashboard");
        this.schedule = Objects.requireNonNull(schedule, "schedule");
        this.sessionRequests = Objects.requireNonNull(sessionRequests, "sessionRequests");
        this.weeklyAvailability = Objects.requireNonNull(weeklyAvailability, "weeklyAvailability");
        this.availabilityChange = Objects.requireNonNull(availabilityChange, "availabilityChange");
        this.logout = Objects.requireNonNull(logout, "logout");
        this.login = Objects.requireNonNull(login, "login");
    }

    public void show() {
        User instructor;
        try {
            instructor = authorization.requireOwnPermittedData();
            if (!(instructor instanceof Doctor) && !(instructor instanceof LabSupervisor)) {
                throw new SecurityException("Only Doctors and Lab Supervisors may open this screen");
            }
            if (instructor.userId() == null) throw new SecurityException("A persisted instructor account is required");
        } catch (RuntimeException denied) {
            LOG.log(Level.WARNING, "Instructor request/notification access was denied", denied);
            login.run();
            return;
        }

        if (view == null) {
            view = new MyRequestsNotificationsView(instructor.role(), instructor.fullName(), dashboard,
                    schedule, sessionRequests, weeklyAvailability, availabilityChange, logout, this::loadRequestHistory,
                    this::markAsRead);
        }
        view.showLoading();
        if (scene == null) {
            Scene current = stage.getScene();
            double width = current == null || current.getWidth() <= 0 ? 1440 : current.getWidth();
            double height = current == null || current.getHeight() <= 0 ? 1024 : current.getHeight();
            scene = new Scene(view.root(), width, height);
        }
        stage.setTitle("UniCal - My Requests & Notifications");
        stage.setScene(scene);
        stage.show();

        long requestGeneration = ++generation;
        Task<ScreenData> task = new Task<>() {
            @Override protected ScreenData call() {
                List<Request> requests = requestQueries.findVisibleRequests();
                List<Notification> notificationRows = notifications.findHistoryForCurrentUser();
                List<Semester> active = semesters.findAll().stream().filter(Semester::active).toList();
                String activeName = active.size() == 1 ? active.getFirst().semesterName() : null;
                return new ScreenData(activeName, requests, notificationRows);
            }
        };
        task.setOnSucceeded(event -> {
            if (isCurrent(requestGeneration)) view.setData(task.getValue());
        });
        task.setOnFailed(event -> {
            if (!isCurrent(requestGeneration)) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to load instructor requests and notifications", failure);
            if (failure instanceof SecurityException) login.run();
            else view.showError(message(failure, "Unable to load your requests and notifications."));
        });
        start(task, requestGeneration);
    }

    private void markAsRead(int notificationId) {
        if (notificationWriteInProgress) return;
        notificationWriteInProgress = true;
        long screenGeneration = generation;
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                notifications.markAsRead(notificationId);
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            notificationWriteInProgress = false;
            if (scene != null && stage.getScene() == scene) show();
        });
        task.setOnFailed(event -> {
            notificationWriteInProgress = false;
            if (!isCurrent(screenGeneration)) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to mark instructor notification as read", failure);
            if (failure instanceof SecurityException) login.run();
            else view.showError(message(failure, "Unable to update notification read status."));
        });
        start(task, screenGeneration);
    }

    private void loadRequestHistory(Integer requestId) {
        long requestGeneration = ++selectionGeneration;
        if (requestId == null) return;
        long screenGeneration = generation;
        view.showRequestHistoryLoading(requestId);
        Task<RequestHistoryData> task = new Task<>() {
            @Override protected RequestHistoryData call() {
                return new RequestHistoryData(requestId,
                        requestWorkflow.findStatusHistoryByRequestId(requestId),
                        requestWorkflow.findValidationRecordsByRequestId(requestId));
            }
        };
        task.setOnSucceeded(event -> {
            if (isCurrent(screenGeneration) && requestGeneration == selectionGeneration
                    && Objects.equals(view.selectedRequestId(), requestId)) {
                RequestHistoryData result = task.getValue();
                view.setRequestHistory(result.requestId(), result.history(), result.validations());
            }
        });
        task.setOnFailed(event -> {
            if (!isCurrent(screenGeneration) || requestGeneration != selectionGeneration
                    || !Objects.equals(view.selectedRequestId(), requestId)) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to load instructor request history", failure);
            if (failure instanceof SecurityException) login.run();
            else view.showRequestHistoryError(requestId, message(failure,
                    "Unable to load this request's status history and validation records."));
        });
        start(task, screenGeneration);
    }

    private void start(Task<?> task, long requestGeneration) {
        Thread worker = new Thread(task, "unical-instructor-request-history");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start instructor history load", failure);
            notificationWriteInProgress = false;
            if (isCurrent(requestGeneration)) view.showError(message(failure, "Unable to start the history load."));
        }
    }

    private static String message(Throwable failure, String fallback) {
        return failure == null || failure.getMessage() == null || failure.getMessage().isBlank()
                ? fallback : failure.getMessage();
    }

    private boolean isCurrent(long requestGeneration) {
        return requestGeneration == generation && scene != null && stage.getScene() == scene;
    }

    private record RequestHistoryData(int requestId, List<RequestStatusHistory> history,
                                      List<RequestValidationRecord> validations) { }

    public record ScreenData(String activeSemester, List<Request> requests,
                             List<Notification> notifications) {
        public ScreenData {
            requests = List.copyOf(requests);
            notifications = List.copyOf(notifications);
        }
    }
}
