package com.unical.controller;

import com.unical.model.User;
import com.unical.service.SessionManager;
import com.unical.service.UserManagementService;
import com.unical.view.CreateUserView;
import com.unical.view.UserManagementView;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.function.Supplier;
import java.util.function.Consumer;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.input.InputEvent;
import javafx.stage.Stage;

/** Admin-only account management using the existing authorization-backed service. */
public final class UserManagementController {
    private static final Logger LOG = Logger.getLogger(UserManagementController.class.getName());
    private final Stage stage;
    private final Supplier<UserManagementService> services;
    private final SessionManager sessions;
    private final Runnable backAction;
    private final UserManagementView view = new UserManagementView();
    private Scene userManagementScene;
    private CreateUserView createUserView;
    private long loadGeneration;
    private boolean mutationInProgress;

    public UserManagementController(Stage stage, SessionManager sessions,
                                    Supplier<UserManagementService> services, Runnable backAction) {
        this(stage, sessions, services, backAction, null);
    }

    public UserManagementController(Stage stage, SessionManager sessions,
                                    Supplier<UserManagementService> services, Runnable backAction,
                                    Consumer<String> navigationAction) {
        this.stage = stage; this.sessions = sessions; this.services = services; this.backAction = backAction;
        view.onCreate(this::create); view.onEdit(this::edit); view.onDeactivate(this::deactivate); view.onBack(backAction);
        view.onNavigate(navigationAction);
        view.onLogout(() -> { sessions.logout(); backAction.run(); });
    }

    public void show() {
        try {
            view.setAdmin(sessions.requireCurrentUser());
            stage.setTitle("UniCal - User Management");
            stage.setScene(userManagementScene());
            stage.show();
            refresh();
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Admin user-management access was denied", e);
            showError("Unable to load user accounts. Check database configuration and availability.");
        }
    }

    private boolean isCurrent(long requestGeneration) {
        return requestGeneration == loadGeneration && stage.getScene() == userManagementScene;
    }

    private Scene userManagementScene() {
        if (userManagementScene == null) {
            Scene current = stage.getScene();
            double width = current == null || current.getWidth() <= 0 ? 1440 : current.getWidth();
            double height = current == null || current.getHeight() <= 0 ? 1024 : current.getHeight();
            userManagementScene = new Scene(view.root(), width, height);
        }
        return userManagementScene;
    }

    private void returnToUserManagement() {
        stage.setTitle("UniCal - User Management");
        stage.setScene(userManagementScene());
    }

    private void refresh() { refresh(""); }

    private void refresh(String resultMessage) {
        long requestGeneration = ++loadGeneration;
        view.setUsers(List.of());
        view.setMessage("Loading user accounts...", false);
        Task<List<User>> task = new Task<>() {
            @Override protected List<User> call() { return services.get().findAll(); }
        };
        task.setOnSucceeded(event -> {
            if (!isCurrent(requestGeneration)) return;
            view.setUsers(task.getValue());
            view.setMessage(resultMessage, false);
        });
        task.setOnFailed(event -> {
            if (!isCurrent(requestGeneration)) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, "Unable to load Admin user accounts", failure);
            view.setUsers(List.of());
            view.setMessage(resultMessage.isBlank()
                    ? "Unable to load user accounts. Check database configuration and availability."
                    : resultMessage + " The user list could not be refreshed.", true);
        });
        Thread worker = new Thread(task, "unical-admin-user-management-load");
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            LOG.log(Level.SEVERE, "Could not start Admin user list load", failure);
            if (isCurrent(requestGeneration)) view.setMessage("Unable to start loading user accounts.", true);
        }
    }

    private void runMutation(Task<Void> task, String threadName, String operation, String successMessage,
                             String failureMessage) {
        if (mutationInProgress) return;
        mutationInProgress = true;
        view.setMessage(operation, false);
        task.setOnSucceeded(event -> {
            mutationInProgress = false;
            if (stage.getScene() == userManagementScene) refresh(successMessage);
        });
        task.setOnFailed(event -> {
            mutationInProgress = false;
            if (stage.getScene() != userManagementScene) return;
            Throwable failure = task.getException();
            LOG.log(Level.SEVERE, operation, failure);
            String detail = failure instanceof IllegalArgumentException && failure.getMessage() != null
                    ? failure.getMessage() : failureMessage;
            view.setMessage(detail, true);
        });
        Thread worker = new Thread(task, threadName);
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            mutationInProgress = false;
            LOG.log(Level.SEVERE, "Could not start " + operation, failure);
            if (stage.getScene() == userManagementScene) view.setMessage(failureMessage, true);
        }
    }

    private void create() {
        createUserView = new CreateUserView();
        createUserView.onCancel(this::returnToUserManagement);
        createUserView.onCreate(this::submitCreate);
        stage.setTitle("UniCal - Create User");
        Scene userScene = userManagementScene();
        stage.setScene(new Scene(createUserView.root(), userScene.getWidth(), userScene.getHeight()));
    }

    private void submitCreate(CreateUserView.Form data) {
        String username = trim(data.username()), fullName = trim(data.fullName()), email = trim(data.email());
        char[] password = data.password();
        if (data.role() == null || username.isBlank() || fullName.isBlank() || email.isBlank() || password.length == 0) {
            Arrays.fill(password, '\0');
            createUserView.clearPassword();
            createUserView.setMessage("Complete the required account fields before continuing.", true);
            return;
        }
        createUserView.setBusy(true); createUserView.setMessage("Creating account…", false);
        Task<Integer> task = new Task<>() {
            @Override protected Integer call() {
                return services.get().createAccount(data.role(), username, fullName, email,
                        emptyToNull(data.phone()), password);
            }
        };
        task.setOnSucceeded(event -> {
            Arrays.fill(password, '\0'); createUserView.clearPassword(); createUserView.setBusy(false);
            try {
                returnToUserManagement();
                refresh("User account created successfully.");
            } catch (RuntimeException e) {
                showError("The account was created, but the user list could not be refreshed.");
                returnToUserManagement();
            }
        });
        task.setOnFailed(event -> {
            Arrays.fill(password, '\0'); createUserView.setBusy(false);
            Throwable cause = task.getException();
            String error = cause instanceof IllegalArgumentException ? cause.getMessage()
                    : "Unable to create account. Check database availability and account constraints.";
            createUserView.setMessage(error, true); createUserView.clearPassword();
        });
        Thread worker = new Thread(task, "unical-create-user");
        worker.setDaemon(true);
        try { worker.start(); }
        catch (RuntimeException failure) {
            Arrays.fill(password, '\0');
            createUserView.clearPassword();
            createUserView.setBusy(false);
            createUserView.setMessage("Unable to start account creation. Please retry.", true);
            LOG.log(Level.SEVERE, "Could not start Admin user creation", failure);
        }
    }

    private void edit() {
        User selected = view.selectedUser();
        if (selected == null) { showError("Select a user account first."); return; }
        if (selected.role() == com.unical.model.UserRole.ADMIN) { showError("Admin accounts are not managed here."); return; }
        javafx.scene.control.Dialog<User> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Update user account");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        javafx.scene.control.TextField username = new javafx.scene.control.TextField(selected.username());
        javafx.scene.control.TextField name = new javafx.scene.control.TextField(selected.fullName());
        javafx.scene.control.TextField email = new javafx.scene.control.TextField(selected.email() == null ? "" : selected.email());
        javafx.scene.control.TextField phone = new javafx.scene.control.TextField(selected.phone() == null ? "" : selected.phone());
        javafx.scene.control.ComboBox<com.unical.model.UserRole> role = new javafx.scene.control.ComboBox<>();
        role.getItems().setAll(com.unical.model.UserRole.DOCTOR, com.unical.model.UserRole.LAB_SUPERVISOR,
                com.unical.model.UserRole.STUDENT); role.setValue(selected.role()); role.setDisable(true);
        javafx.scene.layout.GridPane form = new javafx.scene.layout.GridPane(); form.setHgap(10); form.setVgap(10);
        addRow(form, 0, "Username", username); addRow(form, 1, "Full name", name);
        addRow(form, 2, "University Email", email); addRow(form, 3, "Phone (optional)", phone); addRow(form, 4, "Role", role);
        dialog.getDialogPane().setContent(form); trackDialogActivity(dialog);
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? makeUser(selected, username.getText(), name.getText(), emptyToNull(email.getText()), emptyToNull(phone.getText()))
                : null);
        dialog.showAndWait().ifPresent(user -> {
            Task<Void> task = new Task<>() {
                @Override protected Void call() { services.get().update(user); return null; }
            };
            runMutation(task, "unical-admin-update-user", "Updating user account...", "User account updated.",
                    "Unable to update account. Check the entered values and database constraints.");
        });
    }

    private void deactivate() {
        User selected = view.selectedUser();
        if (selected == null) { showError("Select a user account first."); return; }
        if (selected.role() == com.unical.model.UserRole.ADMIN) { showError("Admin accounts are not managed here."); return; }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Deactivate " + selected.username() + "? Future Published Sessions must be handled first.",
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText("Deactivate user account"); trackDialogActivity(confirm);
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
            Task<Void> task = new Task<>() {
                @Override protected Void call() { services.get().deactivate(selected.userId()); return null; }
            };
            runMutation(task, "unical-admin-deactivate-user", "Deactivating user account...",
                    "User account deactivated.",
                    "Unable to deactivate account. Handle future Published Sessions first, then retry.");
        }
    }

    private static User makeUser(User source, String username, String name, String email, String phone) {
        String emailChange = java.util.Objects.equals(email, source.email()) ? null : email;
        return switch (source.role()) {
            case ADMIN -> throw new IllegalArgumentException("Admin accounts are not managed here.");
            case DOCTOR -> new com.unical.model.Doctor(source.userId(), trim(username), trim(name), emailChange, phone,
                    source.accountStatus(), source.createdAt(), source.lastLoginAt());
            case LAB_SUPERVISOR -> new com.unical.model.LabSupervisor(source.userId(), trim(username), trim(name), emailChange, phone,
                    source.accountStatus(), source.createdAt(), source.lastLoginAt());
            case STUDENT -> new com.unical.model.Student(source.userId(), trim(username), trim(name), emailChange, phone,
                    source.accountStatus(), source.createdAt(), source.lastLoginAt());
        };
    }

    private static void addRow(javafx.scene.layout.GridPane pane, int row, String label, javafx.scene.Node control) {
        pane.add(new javafx.scene.control.Label(label), 0, row); pane.add(control, 1, row);
    }
    private void trackDialogActivity(javafx.scene.control.Dialog<?> dialog) {
        dialog.setOnShown(event -> dialog.getDialogPane().getScene().addEventFilter(InputEvent.ANY, e -> sessions.recordActivity()));
    }
    private static String trim(String value) { return value == null ? "" : value.trim(); }
    private static String emptyToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private void showError(String text) {
        Alert alert = new Alert(Alert.AlertType.ERROR, text, ButtonType.OK);
        alert.setHeaderText("User management"); trackDialogActivity(alert); alert.showAndWait();
    }
}
