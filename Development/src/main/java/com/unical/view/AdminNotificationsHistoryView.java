package com.unical.view;

import com.unical.controller.AdminNotificationsHistoryController.ScreenData;
import com.unical.model.AuditLog;
import com.unical.model.Notification;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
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
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Admin Notifications or Audit History presentation, selected by the Admin controller. */
public final class AdminNotificationsHistoryView {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm");
    private final BorderPane root = new BorderPane();
    private final AdminSidebar sidebar;
    private final VBox page = new VBox(18);
    private final String adminName;
    private final String initialTab;
    private final Parent headerNode;
    private final Label pageTitle = new Label();
    private final Label pageSubtitle = new Label();
    private final Label semester = new Label("Loading...");
    private final Label feedback = new Label();
    private final VBox notificationsContent = new VBox(12);
    private final VBox historyContent = new VBox(12);
    private final VBox notificationList = new VBox(10);
    private final VBox notificationDetails = new VBox(10);
    private final TableView<AuditRow> auditTable = new TableView<>();
    private final Label notificationEmpty = new Label("Loading notifications...");
    private final Label auditEmpty = new Label("Loading audit history...");
    private final TextField notificationSearch = new TextField();
    private final ToggleGroup notificationStateGroup = new ToggleGroup();
    private final TextField auditSearch = new TextField();
    private final DatePicker dateFrom = new DatePicker();
    private final DatePicker dateTo = new DatePicker();
    private final ComboBox<String> actorFilter = new ComboBox<>();
    private final ComboBox<String> actionFilter = new ComboBox<>();
    private final Label auditFilterMessage = new Label();
    private final Label recentEventsValue = new Label("—");
    private final Label actorsValue = new Label("—");
    private final Label entityTypesValue = new Label("—");
    private final Consumer<String> navigation;
    private final IntConsumer markAsRead;
    private final VBox auditDetails = new VBox(8);
    private final Label notificationCount = new Label("0 notifications for your account");
    private List<Notification> allNotifications = List.of();
    private List<AuditLog> allAuditEntries = List.of();
    private Map<Integer, String> actorNames = Map.of();
    private Map<String, Integer> actorIdsByOption = Map.of();
    private boolean loaded;
    private boolean failed;

    public AdminNotificationsHistoryView(String adminName, String initialTab, Runnable logout,
                                         Consumer<String> navigation, IntConsumer markAsRead) {
        this.adminName = adminName == null || adminName.isBlank() ? "Administrator" : adminName;
        this.initialTab = "history".equals(initialTab) ? "history" : "notifications";
        this.navigation = Objects.requireNonNull(navigation);
        this.markAsRead = Objects.requireNonNull(markAsRead);
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(AdminNotificationsHistoryView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        root.getStylesheets().add(AdminNotificationsHistoryView.class.getResource("/com/unical/admin-management.css").toExternalForm());
        String selectedNavigation = "history".equals(this.initialTab) ? "Audit History" : "Notifications";
        sidebar = new AdminSidebar(root.widthProperty(), selectedNavigation, this::navigate, logout);
        sidebar.setAdmin(this.adminName);
        ScrollPane sidebarScroll = new ScrollPane(sidebar);
        sidebarScroll.setFitToWidth(true);
        sidebarScroll.setFitToHeight(true);
        sidebarScroll.setPannable(true);
        sidebarScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sidebarScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        root.setLeft(sidebarScroll);
        page.setPadding(new Insets(28, 30, 28, 34)); page.setFillWidth(true); page.setMinHeight(Region.USE_PREF_SIZE);
        page.getStyleClass().add("admin-history-page");
        headerNode = header();
        Node notificationsNode = notificationsView();
        Node historyNode = historyView();
        page.getChildren().addAll(headerNode, "history".equals(this.initialTab) ? historyNode : notificationsNode, feedback);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("dashboard-scroll");
        root.setCenter(scroll);
        feedback.getStyleClass().add("admin-history-feedback");
        buildNotificationDetails(); buildAuditTable();
        notificationSearch.textProperty().addListener((observable, oldValue, newValue) -> renderNotifications());
        notificationStateGroup.selectedToggleProperty().addListener((observable, oldValue, newValue) -> renderNotifications());
        auditFilterMessage.getStyleClass().add("admin-history-filter-message");
        setSelectedTab(this.initialTab);
        showLoading();
    }

    private void navigate(String destination) {
        navigation.accept(destination);
    }

    private FlowPane header() {
        pageTitle.getStyleClass().add("dashboard-title");
        pageSubtitle.getStyleClass().add("dashboard-subtitle"); pageSubtitle.setWrapText(true);
        VBox heading = new VBox(4, pageTitle, pageSubtitle);
        Label caption = new Label("ACTIVE SEMESTER"); caption.getStyleClass().add("weekly-semester-caption");
        HBox active = new HBox(8, new Label("\u25C6"), new VBox(2, caption, semester));
        active.setAlignment(Pos.CENTER_LEFT); active.getStyleClass().add("weekly-semester");
        Label initial = new Label(adminName.substring(0, 1).toUpperCase(Locale.ROOT)); initial.getStyleClass().add("dashboard-avatar-letter");
        StackPane avatar = new StackPane(initial); avatar.getStyleClass().add("dashboard-avatar");
        HBox controls = new HBox(12, active, avatar); controls.setAlignment(Pos.CENTER_RIGHT);
        FlowPane row = new FlowPane(20, 10); row.setAlignment(Pos.CENTER_LEFT); row.getChildren().addAll(heading, controls);
        return row;
    }

    private void setSelectedTab(String value) {
        boolean notifications = "notifications".equals(value);
        sidebar.setSelected(notifications ? "Notifications" : "Audit History");
        pageTitle.setText(notifications ? "Notifications Management" : "Audit History");
        pageSubtitle.setText(notifications
                ? "Review notifications generated by scheduling and account activity."
                : "Review recorded activity across the university scheduling system.");
        notificationsContent.setVisible(notifications);
        notificationsContent.setManaged(notifications);
        historyContent.setVisible(!notifications);
        historyContent.setManaged(!notifications);
        page.getChildren().setAll(headerNode, notifications ? notificationsContent : historyContent, feedback);
    }

    public void showTab(String value) {
        setSelectedTab("history".equals(value) ? "history" : "notifications");
    }

    private VBox notificationsView() {
        notificationsContent.getStyleClass().add("admin-notifications-layout");
        notificationSearch.setPromptText("Search by title or message..."); notificationSearch.setPrefWidth(300);
        ToggleButton all = stateButton("All notifications", "all", true);
        ToggleButton unread = stateButton("Unread", "unread", false);
        ToggleButton read = stateButton("Read", "read", false);
        HBox bar = new HBox(8, notificationSearch, all, unread, read); bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().addAll("dashboard-panel", "admin-history-filter-bar");
        VBox listPanel = panel();
        notificationCount.getStyleClass().add("weekly-feedback");
        listPanel.getChildren().addAll(sectionTitle("Recent notifications", ""), notificationCount, notificationList);
        VBox detailPanel = panel();
        detailPanel.getChildren().addAll(sectionTitle("Notification details", "Selected"), notificationDetails);
        FlowPane content = new FlowPane(12, 12); content.setAlignment(Pos.TOP_LEFT); content.getChildren().addAll(listPanel, detailPanel);
        listPanel.prefWidthProperty().bind(Bindings.createDoubleBinding(() -> Math.max(480, (content.getWidth() - 14) * .58), content.widthProperty()));
        detailPanel.prefWidthProperty().bind(Bindings.createDoubleBinding(() -> Math.max(340, (content.getWidth() - 14) * .42), content.widthProperty()));
        listPanel.setMinWidth(360); detailPanel.setMinWidth(300);
        notificationsContent.getChildren().addAll(bar, notificationScopeNote(), content);
        return notificationsContent;
    }

    private ToggleButton stateButton(String text, String state, boolean selected) {
        ToggleButton button = new ToggleButton(text); button.setUserData(state); button.setToggleGroup(notificationStateGroup);
        button.getStyleClass().add("admin-history-filter");
        button.setSelected(selected);
        button.setOnAction(event -> button.setSelected(true));
        return button;
    }

    private Label notificationScopeNote() {
        Label note = new Label("Only notifications addressed to your account appear here.");
        note.getStyleClass().add("admin-history-scope-note"); note.setWrapText(true); return note;
    }

    private VBox historyView() {
        auditDetails.getStyleClass().addAll("dashboard-panel", "admin-history-panel", "admin-audit-details");
        showAuditDetails(null);
        historyContent.getChildren().addAll(metrics(), auditFilters(), auditTable, auditFilterMessage,
                auditDetails, text("Audit entries show their recorded actor, action, and affected record."));
        auditTable.setPrefHeight(400); auditTable.setMinHeight(260);
        historyContent.setVisible(false); historyContent.setManaged(false);
        return historyContent;
    }

    private FlowPane metrics() {
        VBox events = metric("\uE72C", "Audit entries", recentEventsValue, "Visible in this activity view");
        VBox actors = metric("\uE77B", "Actors", actorsValue, "Distinct recorded user IDs");
        VBox entities = metric("\uE71C", "Entity types", entityTypesValue, "Distinct recorded entity types");
        FlowPane row = new FlowPane(12, 12); row.setAlignment(Pos.TOP_LEFT); row.getChildren().addAll(events, actors, entities);
        for (VBox card : List.of(events, actors, entities)) card.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(190, (row.getWidth() - 24) / 3), row.widthProperty()));
        return row;
    }

    private FlowPane auditFilters() {
        auditSearch.setPromptText("Search by actor, action, or record..."); auditSearch.setPrefWidth(260);
        dateFrom.setPromptText("From date"); dateTo.setPromptText("To date");
        actorFilter.setPromptText("All actors"); actionFilter.setPromptText("All actions");
        Button apply = new Button("Apply filters"); apply.getStyleClass().add("am-secondary");
        apply.setOnAction(event -> renderAudit());
        FlowPane row = new FlowPane(8, 8); row.getChildren().addAll(auditSearch, dateFrom, dateTo, actorFilter, actionFilter, apply);
        row.setAlignment(Pos.CENTER_LEFT); row.getStyleClass().addAll("dashboard-panel", "admin-history-filter-bar");
        return row;
    }

    private void buildAuditTable() {
        TableColumn<AuditRow, String> time = new TableColumn<>("Time");
        time.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().time()));
        TableColumn<AuditRow, String> actor = new TableColumn<>("Actor");
        actor.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().actor()));
        TableColumn<AuditRow, String> action = new TableColumn<>("Action");
        action.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().action()));
        TableColumn<AuditRow, String> record = new TableColumn<>("Record");
        record.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().record()));
        TableColumn<AuditRow, String> details = new TableColumn<>("Details");
        details.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().details()));
        time.setPrefWidth(145); actor.setPrefWidth(180); action.setPrefWidth(180); record.setPrefWidth(165); details.setPrefWidth(260);
        auditTable.getColumns().addAll(time, actor, action, record, details);
        auditTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        auditTable.setEditable(false); auditTable.getStyleClass().add("admin-history-table"); auditTable.setPlaceholder(auditEmpty);
        auditTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) ->
                showAuditDetails(selected));
    }

    private void buildNotificationDetails() {
        notificationDetails.getChildren().add(text("Select a notification to view its details."));
    }

    private void showAuditDetails(AuditRow selected) {
        auditDetails.getChildren().clear();
        Label title = new Label("Audit record details"); title.getStyleClass().add("dashboard-section-title");
        auditDetails.getChildren().add(title);
        if (selected == null) {
            Label empty = text("Select an audit record to view its details.");
            empty.getStyleClass().add("admin-audit-empty-selection");
            auditDetails.getChildren().add(empty);
            return;
        }
        AuditLog record = selected.source();
        auditDetails.getChildren().addAll(detailLine("Timestamp", selected.time()),
                detailLine("Actor", selected.actor()), detailLine("Action", selected.action()),
                detailLine("Entity", selected.record()));
        appendAuditValues(record);
    }

    private void appendAuditValues(AuditLog record) {
        AuditValueFormatter.Parsed oldValues = AuditValueFormatter.parse(record.previousValues());
        AuditValueFormatter.Parsed newValues = AuditValueFormatter.parse(record.newValues());
        if (!oldValues.present() && !newValues.present()) {
            auditDetails.getChildren().add(text("No old or new values were recorded."));
            return;
        }

        if (!oldValues.fields().isEmpty() || !newValues.fields().isEmpty()) {
            GridPane values = new GridPane(); values.setHgap(12); values.setVgap(7);
            values.setMaxWidth(Double.MAX_VALUE);
            values.getStyleClass().add("admin-audit-value-grid");
            String[] headings = {"Field", "Old Value", "New Value"};
            for (int column = 0; column < headings.length; column++) {
                Label heading = new Label(headings[column]); heading.getStyleClass().add("admin-audit-value-heading");
                values.add(heading, column, 0);
            }
            List<String> names = new ArrayList<>();
            oldValues.fields().forEach(field -> { if (!names.contains(field.name())) names.add(field.name()); });
            newValues.fields().forEach(field -> { if (!names.contains(field.name())) names.add(field.name()); });
            int row = 1;
            for (String name : names) {
                List<String> oldFields = fieldValues(oldValues, name);
                List<String> newFields = fieldValues(newValues, name);
                for (int index = 0; index < Math.max(oldFields.size(), newFields.size()); index++) {
                    String displayName = oldFields.size() > 1 || newFields.size() > 1
                            ? name + " [" + (index + 1) + "]" : name;
                    addAuditValueCell(values, displayName, 0, row);
                    addAuditValueCell(values, index < oldFields.size()
                            ? AuditValueFormatter.display(oldFields.get(index)) : "", 1, row);
                    addAuditValueCell(values, index < newFields.size()
                            ? AuditValueFormatter.display(newFields.get(index)) : "", 2, row++);
                }
            }
            auditDetails.getChildren().add(values);
        }
        appendRawValue("Old Values", oldValues);
        appendRawValue("New Values", newValues);
    }

    private static List<String> fieldValues(AuditValueFormatter.Parsed values, String name) {
        return values.fields().stream().filter(field -> field.name().equals(name))
                .map(AuditValueFormatter.Field::value).toList();
    }

    private void addAuditValueCell(GridPane grid, String value, int column, int row) {
        Label cell = text(value); cell.getStyleClass().add("admin-audit-value-cell");
        cell.setMaxWidth(Double.MAX_VALUE); cell.setMinWidth(0);
        grid.add(cell, column, row); GridPane.setHgrow(cell, Priority.ALWAYS);
    }

    private void appendRawValue(String heading, AuditValueFormatter.Parsed values) {
        if (values.present() && (values.fields().isEmpty() || values.raw() != null)) {
            auditDetails.getChildren().add(detailLine(heading, AuditValueFormatter.displayRaw(values)));
        }
    }

    private VBox detailLine(String label, String value) {
        Label heading = new Label(label); heading.getStyleClass().add("weekly-summary-caption");
        return new VBox(3, heading, text(value));
    }

    private void renderNotifications() {
        if (!loaded || failed) return;
        String query = notificationSearch.getText() == null ? "" : notificationSearch.getText().trim().toLowerCase(Locale.ROOT);
        String status = notificationStateGroup.getSelectedToggle() == null ? "all"
                : String.valueOf(notificationStateGroup.getSelectedToggle().getUserData());
        List<Notification> results = allNotifications.stream().filter(item -> status.equals("all")
                || status.equals("unread") && !item.isRead() || status.equals("read") && item.isRead())
                .filter(item -> query.isEmpty() || (item.title() + " " + item.message() + " " + item.notificationType())
                        .toLowerCase(Locale.ROOT).contains(query))
                .toList();
        notificationList.getChildren().clear();
        notificationDetails.getChildren().setAll(text("Select a notification to view its details."));
        if (results.isEmpty()) {
            notificationEmpty.setText(allNotifications.isEmpty() ? "No notifications listed" : "No notifications match these filters");
            notificationList.getChildren().add(notificationEmpty);
        } else {
            for (Notification item : results) notificationList.getChildren().add(notificationCard(item));
            selectNotification(results.getFirst(), (VBox) notificationList.getChildren().getFirst());
        }
    }

    private VBox notificationCard(Notification item) {
        Label title = new Label(item.title()); title.getStyleClass().add("notification-card-title"); title.setWrapText(true);
        Label badge = new Label(item.isRead() ? "Read" : "Unread");
        badge.getStyleClass().addAll("instructor-status-badge", item.isRead() ? "instructor-status-approved" : "instructor-status-pending");
        HBox heading = new HBox(8, title, spacer(), badge); heading.setAlignment(Pos.CENTER_LEFT);
        Label message = text(item.message());
        Label recipient = text("Recipient: " + adminName + " · " + item.createdAt().format(DATE_TIME));
        recipient.getStyleClass().add("weekly-feedback");
        VBox card = new VBox(8, heading, message, recipient); card.getStyleClass().add("admin-notification-record");
        card.setOnMouseClicked(event -> selectNotification(item, card));
        card.setFocusTraversable(true);
        card.setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ENTER || event.getCode() == javafx.scene.input.KeyCode.SPACE) {
                selectNotification(item, card);
                event.consume();
            }
        });
        card.setAccessibleText(item.title() + ", " + (item.isRead() ? "Read" : "Unread"));
        return card;
    }

    private void selectNotification(Notification item, VBox card) {
        for (javafx.scene.Node child : notificationList.getChildren()) child.getStyleClass().remove("admin-notification-selected");
        card.getStyleClass().add("admin-notification-selected");
        notificationDetails.getChildren().clear();
        Label type = new Label(item.notificationType()); type.getStyleClass().add("instructor-request-type-name");
        Label message = new Label(item.message()); message.getStyleClass().add("notification-detail-message"); message.setWrapText(true);
        notificationDetails.getChildren().addAll(type, message, new Separator());
        addNotificationDetail("Recipient", adminName);
        addNotificationDetail("Created", item.createdAt().format(DATE_TIME));
        addNotificationDetail("Status", item.isRead() ? "Read" : "Unread");
        if (item.readAt() != null) addNotificationDetail("Read at", item.readAt().format(DATE_TIME));
        if (item.requestId() != null) addNotificationDetail("Request ID", item.requestId().toString());
        if (item.occurrenceId() != null) addNotificationDetail("Occurrence ID", item.occurrenceId().toString());
        if (!item.isRead()) {
            Button markRead = new Button("Mark as read"); markRead.getStyleClass().add("am-primary");
            markRead.setOnAction(event -> markAsRead.accept(item.notificationId()));
            notificationDetails.getChildren().add(markRead);
        }
    }

    private void addNotificationDetail(String title, String value) {
        Label label = new Label(title); label.getStyleClass().add("weekly-summary-caption");
        Label content = text(value); content.getStyleClass().add("notification-detail-message");
        notificationDetails.getChildren().add(new VBox(4, label, content));
    }

    public void setData(ScreenData data) {
        semester.setText(data.activeSemester() == null ? "Not available" : data.activeSemester());
        allNotifications = data.notifications().stream().sorted(Comparator.comparing(Notification::createdAt).reversed()).toList();
        notificationCount.setText(allNotifications.size() + (allNotifications.size() == 1
                ? " notification addressed to your account" : " notifications addressed to your account"));
        allAuditEntries = data.auditEntries().stream().sorted(Comparator.comparing(AuditLog::performedAt).reversed()).toList();
        actorNames = data.actorNames();
        Map<String, Integer> options = new LinkedHashMap<>();
        for (Integer id : allAuditEntries.stream().map(AuditLog::userId).distinct().sorted().toList()) {
            String name = actorNames.getOrDefault(id, "User #" + id);
            options.put(name + " · #" + id, id);
        }
        actorIdsByOption = Map.copyOf(options);
        actorFilter.setItems(FXCollections.observableArrayList(concat("All actors", options.keySet().stream().toList())));
        actionFilter.setItems(FXCollections.observableArrayList(concat("All actions",
                allAuditEntries.stream().map(AuditLog::action).distinct().sorted().toList())));
        actorFilter.getSelectionModel().selectFirst(); actionFilter.getSelectionModel().selectFirst();
        loaded = true; failed = false;
        feedback.getStyleClass().setAll("admin-history-feedback"); feedback.setText("");
        renderNotifications(); renderAudit();
        if (auditTable.getSelectionModel().getSelectedItem() == null) showAuditDetails(null);
    }

    private void renderAudit() {
        if (!loaded || failed) return;
        LocalDate from = dateFrom.getValue(); LocalDate to = dateTo.getValue();
        if (from != null && to != null && to.isBefore(from)) {
            auditFilterMessage.getStyleClass().setAll("admin-history-filter-message", "admin-history-error");
            auditFilterMessage.setText("End date must be on or after the start date.");
            auditEmpty.setText("Check the selected date range.");
            auditTable.getSelectionModel().clearSelection(); auditTable.getItems().clear();
            showAuditDetails(null); updateMetrics(List.of()); return;
        }
        String search = auditSearch.getText() == null ? "" : auditSearch.getText().trim().toLowerCase(Locale.ROOT);
        String actorOption = actorFilter.getValue(); String actionOption = actionFilter.getValue();
        Integer actorId = actorIdsByOption.get(actorOption);
        List<AuditLog> filtered = allAuditEntries.stream()
                .filter(item -> from == null || !item.performedAt().toLocalDate().isBefore(from))
                .filter(item -> to == null || !item.performedAt().toLocalDate().isAfter(to))
                .filter(item -> actorId == null || item.userId().equals(actorId))
                .filter(item -> actionOption == null || actionOption.equals("All actions") || item.action().equals(actionOption))
                .filter(item -> search.isEmpty() || auditSearchText(item).contains(search))
                .sorted(Comparator.comparing(AuditLog::performedAt).reversed()).toList();
        List<AuditRow> rows = filtered.stream().map(this::toAuditRow).toList();
        auditTable.getSelectionModel().clearSelection(); auditTable.getItems().setAll(rows);
        showAuditDetails(null); updateMetrics(filtered);
        if (rows.isEmpty()) auditEmpty.setText(allAuditEntries.isEmpty() ? "No audit history available" : "No audit entries match these filters");
        auditFilterMessage.getStyleClass().setAll("admin-history-filter-message"); auditFilterMessage.setText("");
    }

    private String auditSearchText(AuditLog log) {
        return (actorNames.getOrDefault(log.userId(), "User #" + log.userId()) + " " + log.action() + " "
                + log.entityType() + " " + log.entityId() + " " + log.previousValues() + " " + log.newValues())
                .toLowerCase(Locale.ROOT);
    }

    private AuditRow toAuditRow(AuditLog log) {
        String record = log.entityType() + (log.entityId() == null ? "" : " #" + log.entityId());
        List<String> values = new ArrayList<>();
        String previous = AuditValueFormatter.summary(log.previousValues());
        String next = AuditValueFormatter.summary(log.newValues());
        if (!previous.isBlank()) values.add("Previous: " + previous);
        if (!next.isBlank()) values.add("New: " + next);
        String details = String.join(" · ", values);
        return new AuditRow(log.performedAt().format(DATE_TIME),
                actorNames.getOrDefault(log.userId(), "User #" + log.userId()), log.action(), record, details, log);
    }

    private void updateMetrics(List<AuditLog> entries) {
        recentEventsValue.setText(Integer.toString(entries.size()));
        actorsValue.setText(Long.toString(entries.stream().map(AuditLog::userId).distinct().count()));
        entityTypesValue.setText(Long.toString(entries.stream().map(AuditLog::entityType).distinct().count()));
    }

    private VBox metric(String iconText, String title, Label value, String caption) {
        Label icon = new Label(iconText); icon.getStyleClass().add("admin-history-metric-icon");
        Label name = new Label(title); name.getStyleClass().add("admin-history-metric-title");
        value.getStyleClass().add("admin-history-metric-value");
        Label note = text(caption); note.getStyleClass().add("metric-caption");
        HBox top = new HBox(11, icon, new VBox(3, name, value)); top.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(5, top, note); card.getStyleClass().addAll("dashboard-panel", "admin-history-metric");
        return card;
    }

    private VBox panel() { VBox box = new VBox(12); box.getStyleClass().addAll("dashboard-panel", "admin-history-panel"); return box; }
    private HBox sectionTitle(String title, String note) {
        Label heading = new Label(title); heading.getStyleClass().add("dashboard-section-title");
        Label caption = text(note); caption.getStyleClass().add("weekly-feedback");
        HBox row = new HBox(8, heading, caption); row.setAlignment(Pos.CENTER_LEFT); return row;
    }
    private Label text(String value) { Label label = new Label(value); label.setWrapText(true); label.getStyleClass().add("am-detail-copy"); return label; }
    private Region spacer() { Region region = new Region(); HBox.setHgrow(region, Priority.ALWAYS); return region; }

    private List<String> concat(String first, List<String> rest) {
        List<String> result = new ArrayList<>(); result.add(first); result.addAll(rest); return result;
    }

    public Parent root() { return root; }

    public void showLoading() {
        loaded = false; failed = false;
        feedback.getStyleClass().setAll("admin-history-feedback");
        feedback.setText("history".equals(initialTab) ? "Loading audit history..." : "Loading your notifications...");
        notificationEmpty.setText("Loading notifications..."); auditEmpty.setText("Loading audit history...");
        allNotifications = List.of(); allAuditEntries = List.of();
        notificationCount.setText("Loading notifications for your account...");
        notificationList.getChildren().setAll(notificationEmpty);
        notificationDetails.getChildren().setAll(text("Select a notification to view its details."));
        auditTable.getSelectionModel().clearSelection(); auditTable.getItems().clear(); updateMetrics(List.of());
        auditDetails.getChildren().setAll(text("Loading audit record details..."));
    }

    public void showError(String message) {
        loaded = false; failed = true;
        notificationList.getChildren().setAll(text("Notification data is unavailable."));
        notificationDetails.getChildren().setAll(text("Notification details are unavailable."));
        auditTable.getSelectionModel().clearSelection(); auditTable.getItems().clear(); updateMetrics(List.of());
        notificationCount.setText("Notification data is unavailable.");
        auditDetails.getChildren().setAll(text("Audit history is unavailable."));
        auditEmpty.setText("Audit history is unavailable");
        feedback.getStyleClass().setAll("admin-history-feedback", "admin-history-error"); feedback.setText(message);
    }

    private record AuditRow(String time, String actor, String action, String record, String details,
                            AuditLog source) { }
}
