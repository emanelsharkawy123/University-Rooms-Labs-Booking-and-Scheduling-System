package com.unical.controller;

import com.unical.model.Request;
import com.unical.service.AuthorizationService;
import com.unical.service.FinalValidationResult;
import com.unical.service.RequestQueryService;
import com.unical.service.RequestWorkflowService;
import com.unical.view.RequestsManagementView;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** Owns Screen 15 navigation and asynchronous calls into the existing request services. */
public final class RequestsManagementController {
    private static final Logger LOG = Logger.getLogger(RequestsManagementController.class.getName());
    private final Stage stage;
    private final AuthorizationService authorization;
    private final RequestQueryService requestQueries;
    private final RequestWorkflowService requestWorkflow;
    private final Consumer<String> adminNavigation;
    private final Runnable logoutAction;
    private final Runnable loginAction;
    private final Supplier<String> activeSemesterName;
    private final RequestsManagementView view = new RequestsManagementView();
    private Scene scene;
    private Request selectedRequest;
    private long loadGeneration;
    private long detailGeneration;

    public RequestsManagementController(Stage stage, AuthorizationService authorization,
                                        RequestQueryService requestQueries,
                                        RequestWorkflowService requestWorkflow,
                                        Consumer<String> adminNavigation,
                                        Runnable logoutAction, Runnable loginAction,
                                        Supplier<String> activeSemesterName) {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.requestQueries = Objects.requireNonNull(requestQueries, "requestQueries");
        this.requestWorkflow = Objects.requireNonNull(requestWorkflow, "requestWorkflow");
        this.adminNavigation = Objects.requireNonNull(adminNavigation, "adminNavigation");
        this.logoutAction = Objects.requireNonNull(logoutAction, "logoutAction");
        this.loginAction = Objects.requireNonNull(loginAction, "loginAction");
        this.activeSemesterName = Objects.requireNonNull(activeSemesterName, "activeSemesterName");
        view.setActions(this::navigate, logoutAction, this::loadDetails,
                this::validate, this::approve, this::reject);
    }

    public void show() {
        com.unical.model.User admin;
        try {
            admin = authorization.requireAdminForRequestDecision();
        } catch (RuntimeException denied) {
            LOG.log(Level.WARNING, "Admin request screen access was denied", denied);
            loginAction.run();
            return;
        }
        view.setAdminName(admin.fullName());
        try {
            view.setActiveSemesterName(activeSemesterName.get());
        } catch (RuntimeException unavailable) {
            LOG.log(Level.WARNING, "Active semester context is unavailable on the Requests screen", unavailable);
            view.setActiveSemesterName(null);
        }
        loadGeneration++;
        stage.setTitle("UniCal - Requests Management");
        if (scene == null) {
            Scene current = stage.getScene();
            double width = current == null || current.getWidth() <= 0 ? 1440 : current.getWidth();
            double height = current == null || current.getHeight() <= 0 ? 1024 : current.getHeight();
            scene = new Scene(view.root(), width, height);
        }
        stage.setScene(scene);
        stage.show();
        refreshRequests(null, "");
    }

    private void navigate(String destination) {
        if ("Refresh Requests".equals(destination)) refreshRequests(selectedId(), "");
        else adminNavigation.accept(destination);
    }

    private void refreshRequests(Integer retainRequestId, String resultMessage) {
        view.setRequestsLoading();
        long generation = ++loadGeneration;
        Task<List<Request>> task = new Task<>() {
            @Override protected List<Request> call() { return requestQueries.findVisibleRequests(); }
        };
        task.setOnSucceeded(event -> {
            if (!isShowing() || generation != loadGeneration) return;
            List<Request> loaded = task.getValue();
            view.setRequests(loaded);
            view.setMessage(resultMessage.isBlank()
                    ? (loaded.isEmpty() ? "No requests found." : "") : resultMessage);
            final Integer requestedId = retainRequestId;
            boolean requestedIdIsPresent = requestedId != null
                    && loaded.stream().anyMatch(request -> requestedId.equals(request.requestId()));
            Integer target = requestedIdIsPresent ? requestedId
                    : loaded.isEmpty() ? null : loaded.getFirst().requestId();
            if (target != null) view.selectRequest(target);
        });
        task.setOnFailed(event -> {
            if (isShowing() && generation == loadGeneration) {
                handleLoadFailure("Unable to load requests", task.getException(), resultMessage);
            }
        });
        start(task, "unical-admin-requests-load");
    }

    private void loadDetails(Request request) {
        selectedRequest = request;
        long generation = ++detailGeneration;
        if (request == null || request.requestId() == null) return;
        int requestId = request.requestId();
        Task<RequestDetails> task = new Task<>() {
            @Override protected RequestDetails call() {
                return new RequestDetails(request,
                        requestWorkflow.findStatusHistoryByRequestId(requestId),
                        requestWorkflow.findValidationRecordsByRequestId(requestId));
            }
        };
        task.setOnSucceeded(event -> {
            if (isShowing() && generation == detailGeneration
                    && selectedId() != null && selectedId() == requestId) {
                RequestDetails result = task.getValue();
                view.setSelectedRequest(result.request(), result.history(), result.validations());
            }
        });
        task.setOnFailed(event -> {
            if (isShowing() && generation == detailGeneration
                    && selectedId() != null && selectedId() == requestId) {
                Throwable failure = task.getException();
                LOG.log(Level.SEVERE, "Unable to load request history", failure);
                if (failure instanceof SecurityException) loginAction.run();
                else view.showDetailLoadError(failure == null || failure.getMessage() == null
                        ? "Unable to load request history and validation records."
                        : "Unable to load request history and validation records: " + failure.getMessage());
            }
        });
        start(task, "unical-admin-request-details");
    }

    private void validate(int requestId) {
        Task<FinalValidationResult> task = new Task<>() {
            @Override protected FinalValidationResult call() {
                return requestWorkflow.validateBeforeApproval(requestId);
            }
        };
        task.setOnSucceeded(event -> {
            if (!isShowing()) return;
            FinalValidationResult result = task.getValue();
            view.showValidation(result);
            refreshRequests(requestId, validationMessage(result));
        });
        task.setOnFailed(event -> {
            if (isShowing()) handleOperationFailure("Validation failed", task.getException(), requestId);
        });
        start(task, "unical-admin-request-validate");
    }

    private void approve(int requestId, String notes) {
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                requestWorkflow.approve(requestId, notes);
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            if (isShowing()) refreshRequests(requestId, "Request approved and data refreshed.");
        });
        task.setOnFailed(event -> {
            if (isShowing()) handleOperationFailure("Approval failed", task.getException(), requestId);
        });
        start(task, "unical-admin-request-approve");
    }

    private void reject(int requestId, String notes) {
        Task<Integer> task = new Task<>() {
            @Override protected Integer call() { return requestWorkflow.reject(requestId, notes); }
        };
        task.setOnSucceeded(event -> {
            if (isShowing()) refreshRequests(requestId, "Request rejected and data refreshed.");
        });
        task.setOnFailed(event -> {
            if (isShowing()) handleOperationFailure("Rejection failed", task.getException(), requestId);
        });
        start(task, "unical-admin-request-reject");
    }

    private void handleOperationFailure(String operation, Throwable failure, int requestId) {
        LOG.log(Level.SEVERE, operation, failure);
        String text = failure == null || failure.getMessage() == null ? operation : operation + ": " + failure.getMessage();
        if (failure instanceof SecurityException) {
            loginAction.run();
            return;
        }
        refreshRequests(requestId, text + ". Displayed request data was refreshed from the services.");
    }

    private void handleLoadFailure(String operation, Throwable failure) {
        handleLoadFailure(operation, failure, "");
    }

    private void handleLoadFailure(String operation, Throwable failure, String priorMessage) {
        LOG.log(Level.SEVERE, operation, failure);
        if (failure instanceof SecurityException) loginAction.run();
        else if (isShowing()) {
            String loadError = operation + (failure == null || failure.getMessage() == null
                    ? ". Check database availability and sign-in status." : ": " + failure.getMessage());
            view.showError(priorMessage == null || priorMessage.isBlank()
                    ? loadError : priorMessage + " " + loadError);
        }
    }

    private void start(Task<?> task, String threadName) {
        Thread worker = new Thread(task, threadName);
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start " + threadName, failure);
            if (isShowing()) view.showError("Could not start request operation: " + failure.getMessage());
        }
    }

    private Integer selectedId() {
        return selectedRequest == null ? null : selectedRequest.requestId();
    }

    private boolean isShowing() { return scene != null && stage.getScene() == scene; }

    private static String validationMessage(FinalValidationResult result) {
        return result.outcome() + (result.reasons().isEmpty() ? "" : ": " + String.join("; ", result.reasons()));
    }

    private record RequestDetails(Request request,
                                  List<com.unical.model.RequestStatusHistory> history,
                                  List<com.unical.model.RequestValidationRecord> validations) { }
}
