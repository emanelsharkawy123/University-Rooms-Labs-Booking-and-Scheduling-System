package com.unical.view;

import com.unical.controller.MyRequestsNotificationsController.ScreenData;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.Notification;
import com.unical.model.Request;
import com.unical.model.RequestStatusHistory;
import com.unical.model.RequestValidationRecord;
import com.unical.model.RequestStatus;
import com.unical.model.SessionRequest;
import com.unical.model.UserRole;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Shared read-only request and notification history for authenticated instructors. */
public final class MyRequestsNotificationsView {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy");
    private final UserRole role;
    private final String fullName;
    private final BorderPane root = new BorderPane();
    private final VBox page = new VBox(16);
    private final Label semester = new Label("Loading...");
    private final Label feedback = new Label();
    private final VBox requestPanel = new VBox(12);
    private final VBox notificationPanel = new VBox(12);
    private final TableView<RequestRow> requestTable = new TableView<>();
    private final VBox notificationList = new VBox(8);
    private final Label requestEmpty = new Label("Loading requests...");
    private final Label notificationEmpty = new Label("Loading notifications...");
    private final VBox requestHistory = new VBox(8);
    private final Consumer<Integer> requestSelection;
    private final IntConsumer markAsRead;
    private Integer selectedRequestId;
    private final TextField search = new TextField();
    private final ToggleGroup activityGroup = new ToggleGroup();
    private final ToggleGroup notificationGroup = new ToggleGroup();
    private List<Request> allRequests = List.of();
    private List<Notification> allNotifications = List.of();
    private boolean loaded;
    private boolean failed;

    public MyRequestsNotificationsView(UserRole role, String fullName, Runnable dashboard, Runnable schedule,
            Runnable sessionRequests, Runnable weeklyAvailability, Runnable availabilityChange,
            Runnable logout, Consumer<Integer> requestSelection, IntConsumer markAsRead) {
        if (role != UserRole.DOCTOR && role != UserRole.LAB_SUPERVISOR) {
            throw new SecurityException("Instructor role required");
        }
        this.role = role;
        this.fullName = fullName == null || fullName.isBlank() ? "Instructor" : fullName;
        this.requestSelection = Objects.requireNonNull(requestSelection);
        this.markAsRead = Objects.requireNonNull(markAsRead);
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(MyRequestsNotificationsView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        root.getStylesheets().add(MyRequestsNotificationsView.class.getResource("/com/unical/admin-management.css").toExternalForm());
        root.setLeft(sidebar(dashboard, schedule, sessionRequests, weeklyAvailability, availabilityChange, logout));
        page.setPadding(new Insets(26, 30, 30, 22));
        page.setMinHeight(Region.USE_PREF_SIZE);
        page.setFillWidth(true);
        page.getStyleClass().add("instructor-history-page");
        page.getChildren().addAll(header(), filters(), activityPanels(), feedback);
        feedback.getStyleClass().add("instructor-request-feedback");
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("dashboard-scroll");
        root.setCenter(scroll);
        buildRequestTable();
        buildRequestPanel();
        buildNotificationPanel();
        search.textProperty().addListener((observable, oldValue, newValue) -> renderFiltered());
        activityGroup.selectedToggleProperty().addListener((observable, oldValue, newValue) -> renderFiltered());
        notificationGroup.selectedToggleProperty().addListener((observable, oldValue, newValue) -> renderFiltered());
        feedback.setText("Loading requests and notifications...");
    }

    private VBox sidebar(Runnable dashboard, Runnable schedule, Runnable sessionRequests,
                         Runnable weeklyAvailability, Runnable availabilityChange, Runnable logout) {
        VBox rail = new VBox(8);
        rail.getStyleClass().add("admin-sidebar");
        rail.setPadding(new Insets(24, 12, 18, 12));
        rail.setMinWidth(210); rail.setMaxWidth(280);
        rail.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(210, Math.min(280, root.getWidth() * .179)), root.widthProperty()));
        ImageView logo = WelcomeView.logo(68);
        Label brand = new Label("UniCal"); brand.getStyleClass().add("dashboard-logo-title");
        Label tagline = new Label("University Scheduling System"); tagline.getStyleClass().add("dashboard-logo-subtitle");
        HBox logoRow = new HBox(12, logo, new VBox(1, brand, tagline));
        logoRow.setAlignment(Pos.CENTER_LEFT); logoRow.setPadding(new Insets(4, 4, 15, 4)); rail.getChildren().add(logoRow);
        List<String> items = role == UserRole.DOCTOR
                ? List.of("Dashboard", "My Teaching Schedule", "Weekly Availability", "Availability Change Request", "Session Requests", "My Requests & Notifications")
                : List.of("Dashboard", "My Practical Schedule", "Weekly Availability", "Request Workflows", "My Requests & Notifications");
        for (String item : items) {
            Label icon = new Label(switch (item) {
                case "Dashboard" -> "\uE80F";
                case "Weekly Availability" -> "\uE713";
                case "My Teaching Schedule", "My Practical Schedule" -> "\uE787";
                case "Session Requests", "Request Workflows" -> "\uE715";
                default -> "\uE7F4";
            }); icon.getStyleClass().add("dashboard-nav-icon");
            Label caption = new Label(item); caption.getStyleClass().add("dashboard-nav-label"); caption.setWrapText(true);
            HBox graphic = new HBox(12, icon, caption); graphic.setAlignment(Pos.CENTER_LEFT);
            Button button = new Button("", graphic); button.setMaxWidth(Double.MAX_VALUE);
            button.setAlignment(Pos.CENTER_LEFT); button.setAccessibleText(item);
            button.getStyleClass().add(item.equals("My Requests & Notifications") ? "dashboard-nav-selected" : "dashboard-nav");
            if (item.equals("Dashboard")) button.setOnAction(event -> dashboard.run());
            else if (item.equals("My Teaching Schedule") || item.equals("My Practical Schedule")) button.setOnAction(event -> schedule.run());
            else if (item.equals("Weekly Availability")) button.setOnAction(event -> weeklyAvailability.run());
            else if (item.equals("Availability Change Request")) button.setOnAction(event -> availabilityChange.run());
            else if (item.equals("Session Requests") || item.equals("Request Workflows")) button.setOnAction(event -> sessionRequests.run());
            rail.getChildren().add(button);
        }
        Region spacer = new Region(); VBox.setVgrow(spacer, Priority.ALWAYS); rail.getChildren().add(spacer);
        rail.getChildren().add(new Separator());
        Label initial = new Label(fullName.substring(0, 1).toUpperCase(Locale.ROOT)); initial.getStyleClass().add("sidebar-avatar-letter");
        StackPane avatar = new StackPane(initial); avatar.getStyleClass().add("sidebar-avatar");
        Label name = new Label(fullName); name.getStyleClass().add("sidebar-name"); name.setWrapText(true);
        Label roleLabel = new Label(role == UserRole.DOCTOR ? "Doctor" : "Lab Supervisor"); roleLabel.getStyleClass().add("sidebar-role");
        HBox profile = new HBox(12, avatar, new VBox(4, name, roleLabel));
        profile.setAlignment(Pos.CENTER_LEFT); profile.setPadding(new Insets(2, 8, 0, 8)); rail.getChildren().add(profile);
        Label exit = new Label("\uE8AC"); exit.getStyleClass().add("sidebar-icon");
        Button signOut = new Button("Log Out", exit); signOut.getStyleClass().add("sidebar-logout");
        signOut.setMaxWidth(Double.MAX_VALUE); signOut.setOnAction(event -> logout.run()); rail.getChildren().add(signOut);
        return rail;
    }

    private FlowPane header() {
        Label title = new Label("My Requests & Notifications"); title.getStyleClass().add("dashboard-title");
        Label subtitle = new Label("Follow your submitted requests, decisions, and notifications.");
        subtitle.getStyleClass().add("dashboard-subtitle"); subtitle.setWrapText(true);
        VBox heading = new VBox(4, title, subtitle);
        Label activeCaption = new Label("ACTIVE SEMESTER"); activeCaption.getStyleClass().add("weekly-semester-caption");
        HBox active = new HBox(8, new Label("\u25C6"), new VBox(2, activeCaption, semester));
        active.setAlignment(Pos.CENTER_LEFT); active.getStyleClass().add("weekly-semester");
        Label initial = new Label(fullName.substring(0, 1).toUpperCase(Locale.ROOT)); initial.getStyleClass().add("dashboard-avatar-letter");
        StackPane avatar = new StackPane(initial); avatar.getStyleClass().add("dashboard-avatar");
        HBox controls = new HBox(12, active, avatar); controls.setAlignment(Pos.CENTER_RIGHT);
        FlowPane row = new FlowPane(20, 10); row.setAlignment(Pos.CENTER_LEFT); row.getChildren().addAll(heading, controls);
        return row;
    }

    private FlowPane filters() {
        HBox activity = new HBox(8);
        activity.getChildren().addAll(filterButton("All activity", "all", activityGroup, true),
                filterButton("Requests", "requests", activityGroup, false),
                filterButton("Notifications", "notifications", activityGroup, false));
        search.setPromptText("Search by request or notification...");
        search.getStyleClass().add("my-history-search"); search.setPrefWidth(375); search.setMaxWidth(480);
        FlowPane row = new FlowPane(8, 8); row.setAlignment(Pos.CENTER_LEFT); row.getStyleClass().addAll("dashboard-panel", "my-history-filter-bar");
        row.getChildren().addAll(activity, search); return row;
    }

    private ToggleButton filterButton(String label, String value, ToggleGroup group, boolean selected) {
        ToggleButton button = new ToggleButton(label); button.setUserData(value); button.setToggleGroup(group);
        button.getStyleClass().add("my-history-filter"); button.setSelected(selected);
        return button;
    }

    private FlowPane activityPanels() {
        requestPanel.getStyleClass().addAll("dashboard-panel", "my-history-panel");
        notificationPanel.getStyleClass().addAll("dashboard-panel", "my-history-panel");
        requestHistory.getStyleClass().addAll("dashboard-panel", "my-history-panel");
        requestHistory.getChildren().setAll(new Label("Select a request to view its history."));
        requestPanel.getChildren().addAll(sectionTitle("Submitted requests", "Status · decision"), requestTable,
                sectionTitle("Request history", "Persisted status and validation records"), requestHistory);
        notificationPanel.getChildren().addAll(sectionTitle("Notifications", "Read / unread"), notificationFilters(), notificationList);
        FlowPane row = new FlowPane(12, 12); row.setAlignment(Pos.TOP_LEFT); row.getChildren().addAll(requestPanel, notificationPanel);
        requestPanel.setMinWidth(540); notificationPanel.setMinWidth(350);
        requestPanel.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(540, (row.getWidth() - 14) * .62), row.widthProperty()));
        notificationPanel.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(350, (row.getWidth() - 14) * .38), row.widthProperty()));
        requestTable.setPrefHeight(420); requestTable.setMinHeight(280);
        return row;
    }

    private HBox sectionTitle(String name, String detail) {
        Label title = new Label(name); title.getStyleClass().add("dashboard-section-title");
        Label caption = new Label(detail); caption.getStyleClass().add("weekly-feedback");
        HBox row = new HBox(8, title, caption); row.setAlignment(Pos.CENTER_LEFT); return row;
    }

    private HBox notificationFilters() {
        HBox filters = new HBox(7);
        filters.getChildren().addAll(filterButton("All", "all", notificationGroup, true),
                filterButton("Unread", "unread", notificationGroup, false),
                filterButton("Read", "read", notificationGroup, false));
        return filters;
    }

    private void buildRequestTable() {
        TableColumn<RequestRow, String> request = new TableColumn<>("Request");
        request.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().request()));
        TableColumn<RequestRow, String> submitted = new TableColumn<>("Submitted");
        submitted.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().submitted()));
        TableColumn<RequestRow, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().status()));
        TableColumn<RequestRow, String> decision = new TableColumn<>("Decision");
        decision.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().decision()));
        request.setPrefWidth(225); submitted.setPrefWidth(120); status.setPrefWidth(95); decision.setPrefWidth(140);
        request.setMinWidth(130); submitted.setMinWidth(95); status.setMinWidth(75); decision.setMinWidth(95);
        requestTable.getColumns().addAll(request, submitted, status, decision);
        requestTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        requestTable.setEditable(false); requestTable.getStyleClass().add("my-history-table");
        requestTable.setPlaceholder(requestEmpty);
        requestTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) -> {
            selectedRequestId = selected == null ? null : selected.requestId();
            requestSelection.accept(selectedRequestId);
            if (selectedRequestId == null) requestHistory.getChildren().setAll(
                    new Label("Select a request to view its history."));
        });
    }

    private void buildRequestPanel() { requestEmpty.getStyleClass().add("my-history-empty"); }

    private void buildNotificationPanel() {
        notificationEmpty.getStyleClass().add("my-history-empty");
        notificationList.getChildren().setAll(notificationEmpty);
    }

    private void applyData(ScreenData data) {
        semester.setText(data.activeSemester() == null ? "Not available" : data.activeSemester());
        allRequests = data.requests().stream().sorted(Comparator.comparing(Request::submittedAt).reversed()).toList();
        allNotifications = data.notifications().stream().sorted(Comparator.comparing(Notification::createdAt).reversed()).toList();
        loaded = true; failed = false;
        feedback.getStyleClass().setAll("instructor-request-feedback"); feedback.setText("");
        renderFiltered();
    }

    private void renderFiltered() {
        if (!loaded || failed) return;
        String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        String activity = activityGroup.getSelectedToggle() == null ? "all" : String.valueOf(activityGroup.getSelectedToggle().getUserData());
        boolean showRequests = activity.equals("all") || activity.equals("requests");
        boolean showNotifications = activity.equals("all") || activity.equals("notifications");
        requestPanel.setVisible(showRequests); requestPanel.setManaged(showRequests);
        notificationPanel.setVisible(showNotifications); notificationPanel.setManaged(showNotifications);
        List<RequestRow> rows = allRequests.stream().filter(item -> matchesRequest(item, query)).map(this::toRow).toList();
        if (selectedRequestId != null && rows.stream().noneMatch(row -> Objects.equals(row.requestId(), selectedRequestId))) {
            requestTable.getSelectionModel().clearSelection();
        }
        requestTable.getItems().setAll(rows);
        if (rows.isEmpty()) requestEmpty.setText(allRequests.isEmpty()
                ? "No request records available" : "No requests match this search");
        String notificationFilter = notificationGroup.getSelectedToggle() == null ? "all"
                : String.valueOf(notificationGroup.getSelectedToggle().getUserData());
        List<Notification> visible = allNotifications.stream()
                .filter(item -> notificationFilter.equals("all")
                        || notificationFilter.equals("unread") && !item.isRead()
                        || notificationFilter.equals("read") && item.isRead())
                .filter(item -> matchesNotification(item, query)).toList();
        notificationList.getChildren().clear();
        if (visible.isEmpty()) {
            notificationEmpty.setText(allNotifications.isEmpty() ? "No notifications listed"
                    : "No notifications match this filter");
            notificationList.getChildren().add(notificationEmpty);
        } else {
            for (Notification notification : visible) notificationList.getChildren().add(notificationCard(notification));
        }
    }

    private VBox notificationCard(Notification item) {
        Label title = new Label(item.title()); title.getStyleClass().add("my-history-notification-title"); title.setWrapText(true);
        Label read = new Label(item.isRead() ? "Read" : "Unread");
        read.getStyleClass().addAll("instructor-status-badge", item.isRead() ? "instructor-status-approved" : "instructor-status-pending");
        HBox header = new HBox(8, title, spacer(), read); header.setAlignment(Pos.CENTER_LEFT);
        Label message = new Label(item.message()); message.getStyleClass().add("am-detail-copy"); message.setWrapText(true);
        String metadata = item.notificationType() + " · " + item.createdAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm"));
        if (item.requestId() != null) metadata += " · Request #" + item.requestId();
        if (item.occurrenceId() != null) metadata += " · Occurrence #" + item.occurrenceId();
        Label date = new Label(metadata); date.getStyleClass().add("weekly-feedback"); date.setWrapText(true);
        VBox card = new VBox(7, header, message, date); card.getStyleClass().add("my-history-notification-card");
        if (!item.isRead()) {
            Button markRead = new Button("Mark as read"); markRead.getStyleClass().add("am-secondary");
            markRead.setOnAction(event -> markAsRead.accept(item.notificationId()));
            card.getChildren().add(markRead);
        }
        return card;
    }

    private boolean matchesRequest(Request request, String query) {
        if (query.isEmpty()) return true;
        return (requestType(request) + " #" + request.requestId() + " " + request.status() + " "
                + request.submittedAt() + " " + request.reason() + " " + request.decisionNotes())
                .toLowerCase(Locale.ROOT).contains(query);
    }

    private boolean matchesNotification(Notification notification, String query) {
        if (query.isEmpty()) return true;
        return (notification.title() + " " + notification.message() + " " + notification.notificationType()
                + " " + notification.createdAt() + " " + notification.requestId() + " " + notification.occurrenceId())
                .toLowerCase(Locale.ROOT).contains(query);
    }

    private RequestRow toRow(Request request) {
        String decision = request.decisionNotes() == null ? "" : request.decisionNotes();
        return new RequestRow(request.requestId(), requestType(request) + " #" + request.requestId(),
                request.submittedAt().format(DATE), request.status().name(), decision);
    }

    private String requestType(Request request) {
        if (request instanceof SessionRequest session) {
            return switch (session.requestType()) {
                case AdditionalSession -> "Additional Session";
                case SessionModification -> "Session Modification";
                case ResourceChange -> "Resource Change";
                case OccurrenceCancellation -> "Occurrence Cancellation";
                case ReplacementSession -> "Replacement Session";
            };
        }
        if (request instanceof AvailabilityChangeRequest) return "Availability Change";
        return request.getClass().getSimpleName();
    }

    private Region spacer() { Region region = new Region(); HBox.setHgrow(region, Priority.ALWAYS); return region; }

    public Parent root() { return root; }

    public void showLoading() {
        loaded = false; failed = false;
        feedback.getStyleClass().setAll("instructor-request-feedback");
        feedback.setText("Loading your requests and notifications...");
        requestEmpty.setText("Loading requests..."); notificationEmpty.setText("Loading notifications...");
        allRequests = List.of(); allNotifications = List.of();
        requestTable.getItems().clear(); notificationList.getChildren().setAll(notificationEmpty);
        selectedRequestId = null; requestHistory.getChildren().setAll(new Label("Select a request to view its history."));
        requestSelection.accept(null);
    }

    public void showError(String message) {
        failed = true; loaded = false;
        requestTable.getItems().clear(); notificationList.getChildren().setAll(text("Notification records are unavailable."));
        selectedRequestId = null; requestHistory.getChildren().setAll(text("Request history is unavailable."));
        requestSelection.accept(null);
        requestEmpty.setText("Request records are unavailable");
        feedback.getStyleClass().setAll("instructor-request-feedback", "dashboard-error"); feedback.setText(message);
    }

    public void showNavigationUnavailable(String message) {
        feedback.getStyleClass().setAll("instructor-request-feedback");
        feedback.setText(message);
    }

    private Label text(String value) { Label label = new Label(value); label.setWrapText(true); return label; }

    public void setData(ScreenData data) {
        applyData(Objects.requireNonNull(data));
    }

    public void showRequestHistoryLoading(int requestId) {
        selectedRequestId = requestId;
        requestHistory.getChildren().setAll(new Label("Loading request history and validation records..."));
    }

    public Integer selectedRequestId() { return selectedRequestId; }

    public void setRequestHistory(int requestId, List<RequestStatusHistory> history,
                                  List<RequestValidationRecord> validations) {
        if (!Objects.equals(selectedRequestId, requestId)) return;
        requestHistory.getChildren().clear();
        if (history.isEmpty() && validations.isEmpty()) {
            requestHistory.getChildren().add(new Label("No status history or validation records are available."));
            return;
        }
        for (RequestStatusHistory entry : history) {
            String transition = (entry.oldStatus() == null ? "Submitted" : entry.oldStatus().name())
                    + " → " + entry.newStatus().name();
            String detail = entry.changedAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm"))
                    + " · User #" + entry.changedByUserId();
            if (entry.notes() != null && !entry.notes().isBlank()) detail += " · " + entry.notes();
            requestHistory.getChildren().add(historyEntry(transition, detail));
        }
        for (RequestValidationRecord entry : validations) {
            String detail = entry.checkedAt().format(DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm"))
                    + " · " + entry.validationResult().name();
            if (entry.details() != null && !entry.details().isBlank()) detail += " · " + entry.details();
            requestHistory.getChildren().add(historyEntry(entry.validationStage().name(), detail));
        }
    }

    public void showRequestHistoryError(int requestId, String message) {
        if (Objects.equals(selectedRequestId, requestId)) requestHistory.getChildren().setAll(text(message));
    }

    private VBox historyEntry(String title, String detail) {
        Label heading = new Label(title); heading.getStyleClass().add("my-history-notification-title");
        Label body = text(detail); body.getStyleClass().add("weekly-feedback");
        VBox entry = new VBox(4, heading, body); entry.getStyleClass().add("my-history-notification-card");
        return entry;
    }

    private record RequestRow(Integer requestId, String request, String submitted, String status, String decision) { }
}
