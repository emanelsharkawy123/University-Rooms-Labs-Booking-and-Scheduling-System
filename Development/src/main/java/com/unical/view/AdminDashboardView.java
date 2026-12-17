package com.unical.view;

import com.unical.model.Semester;
import com.unical.model.Timetable;
import com.unical.model.TimetableStatus;
import com.unical.model.User;
import com.unical.service.AdminDashboardService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.beans.binding.Bindings;
import javafx.scene.Parent;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.image.ImageView;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;

/** Screen 1 of Admin Phase 2, backed only by the authenticated dashboard read model. */
public final class AdminDashboardView {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy");
    private final BorderPane root = new BorderPane();
    private final VBox content = new VBox(22);
    private AdminSidebar sidebar;
    private final Label message = new Label();
    private final ComboBox<Semester> semesterPicker = new ComboBox<>();
    private final Label greetingTitle = new Label("Welcome back");
    private final Button notificationButton = new Button();
    private final Label notificationCount = new Label("0");
    private final Label profileAvatar = new Label("?");
    private final Label timetableValue = new Label("—");
    private final Label pendingValue = new Label("—");
    private final Label usersValue = new Label("—");
    private final Label resourcesValue = new Label("—");
    private final VBox chartPanel = new VBox(15);
    private final VBox requestPanel = new VBox(12);
    private final VBox activityPanel = new VBox(10);
    private final VBox quickPanel = new VBox(14);
    private final VBox promoPanel = new VBox();
    private AdminDashboardService.DashboardData data;
    private List<Node> dashboardSections = List.of();
    private Consumer<String> unavailableAction = ignored -> { };
    private Runnable addUserAction = () -> { };
    private Runnable logoutAction = () -> { };
    private Runnable openUserManagement = () -> { };

    public AdminDashboardView() {
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(AdminDashboardView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        sidebar = new AdminSidebar(root.widthProperty(), "Dashboard", this::navigate, () -> logoutAction.run());
        root.setLeft(sidebar);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("dashboard-scroll");
        content.setPadding(new Insets(32, 30, 28, 34));
        content.setFillWidth(true);
        root.setCenter(scroll);
        buildContent();
        setLoading();
    }

    private void navigate(String destination) {
        if ("User Management".equals(destination)) openUserManagement.run();
        else if (!"Dashboard".equals(destination)) unavailableAction.accept(destination);
    }

    private Label icon(String glyph, String styleClass) {
        Label label = new Label(glyph);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private void buildContent() {
        VBox greeting = new VBox(3);
        greetingTitle.getStyleClass().add("dashboard-title");
        Label subtitle = new Label("Manage your university scheduling system from one place."); subtitle.getStyleClass().add("dashboard-subtitle");
        greeting.getChildren().addAll(greetingTitle, subtitle); HBox.setHgrow(greeting, Priority.ALWAYS);
        HBox controls = new HBox(14); controls.setAlignment(Pos.CENTER_RIGHT);
        Label bell = icon("\uE7F4", "notification-glyph");
        notificationCount.getStyleClass().add("notification-count");
        notificationCount.setVisible(false);
        StackPane notificationGraphic = new StackPane(bell, notificationCount);
        StackPane.setAlignment(notificationCount, Pos.TOP_RIGHT);
        notificationButton.setGraphic(notificationGraphic);
        notificationButton.setAccessibleText("Notifications");
        notificationButton.getStyleClass().add("dashboard-icon-button");
        notificationButton.setOnAction(event -> unavailableAction.accept("Notifications"));
        Label divider = new Label("│"); divider.getStyleClass().add("header-divider");
        StackPane avatar = new StackPane(); avatar.getStyleClass().add("dashboard-avatar"); avatar.getChildren().add(profileAvatar);
        profileAvatar.getStyleClass().add("dashboard-avatar-letter");
        Button profileButton = new Button(); profileButton.setGraphic(avatar); profileButton.getStyleClass().add("profile-button");
        profileButton.setOnAction(event -> unavailableAction.accept("Profile options"));
        Label menuArrow = new Label("⌄"); menuArrow.getStyleClass().add("header-divider");
        semesterPicker.setPromptText("Active Semester"); semesterPicker.getStyleClass().add("semester-picker");
        semesterPicker.setCellFactory(list -> semesterCell()); semesterPicker.setButtonCell(semesterCell());
        semesterPicker.setOnAction(event -> refreshSemesterSections());
        controls.getChildren().addAll(notificationButton, divider, profileButton, menuArrow);
        HBox heading = new HBox(18, greeting, semesterPicker); heading.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(greeting, Priority.ALWAYS);
        VBox header = new VBox(8, controls, heading); header.setAlignment(Pos.CENTER_RIGHT);
        content.getChildren().add(header);

        HBox cards = new HBox(14,
                metricCard("\uE787", "Timetables", timetableValue, "In selected semester", "calendar"),
                metricCard("\uE715", "Pending Requests", pendingValue, "Awaiting review", "requests"),
                metricCard("\uE716", "Active Users", usersValue, "Active accounts", "users"),
                metricCard("\uE8F1", "Resources", resourcesValue, "Active records", "resources"));
        for (javafx.scene.Node card : cards.getChildren()) HBox.setHgrow(card, Priority.ALWAYS);
        content.getChildren().add(cards);

        HBox middle = new HBox(16);
        chartPanel.getStyleClass().addAll("dashboard-panel", "chart-panel");
        requestPanel.getStyleClass().addAll("dashboard-panel", "request-panel");
        middle.getChildren().addAll(chartPanel, requestPanel);
        chartPanel.prefWidthProperty().bind(content.widthProperty().subtract(16).multiply(.42));
        requestPanel.prefWidthProperty().bind(content.widthProperty().subtract(16).multiply(.58));
        HBox.setHgrow(chartPanel, Priority.ALWAYS); HBox.setHgrow(requestPanel, Priority.ALWAYS);
        content.getChildren().add(middle);

        HBox bottom = new HBox(12);
        quickPanel.getStyleClass().addAll("dashboard-panel", "quick-panel");
        activityPanel.getStyleClass().addAll("dashboard-panel", "activity-panel");
        promoPanel.getStyleClass().add("dashboard-promo");
        bottom.getChildren().addAll(quickPanel, activityPanel, promoPanel);
        quickPanel.prefWidthProperty().bind(content.widthProperty().subtract(24).multiply(.34));
        activityPanel.prefWidthProperty().bind(content.widthProperty().subtract(24).multiply(.36));
        promoPanel.prefWidthProperty().bind(content.widthProperty().subtract(24).multiply(.30));
        HBox.setHgrow(quickPanel, Priority.ALWAYS); HBox.setHgrow(activityPanel, Priority.ALWAYS); HBox.setHgrow(promoPanel, Priority.ALWAYS);
        content.getChildren().add(bottom);
        buildQuickActions();
        buildPromo();
        dashboardSections = List.copyOf(content.getChildren());
    }

    private javafx.scene.control.ListCell<Semester> semesterCell() {
        return new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(Semester item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : (item.active() ? "Active Semester: " : "") + item.semesterName());
            }
        };
    }

    private VBox metricCard(String icon, String title, Label value, String detail, String styleClass) {
        Label badge = icon(icon, "metric-icon");
        Label heading = new Label(title); heading.getStyleClass().add("metric-title");
        value.getStyleClass().add("metric-value");
        Label caption = new Label(detail); caption.getStyleClass().add("metric-caption"); caption.setWrapText(true);
        VBox labels = new VBox(4, heading, value, caption);
        HBox row = new HBox(16, badge, labels); row.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(row); card.getStyleClass().addAll("dashboard-panel", "metric-card", styleClass);
        card.setPadding(new Insets(17)); HBox.setHgrow(labels, Priority.ALWAYS); return card;
    }

    private void buildQuickActions() {
        Label title = sectionTitle("\uE753", "Quick Actions");
        quickPanel.getChildren().setAll(title);
        GridPane actions = new GridPane(); actions.setHgap(10); actions.setVgap(10);
        ColumnConstraints col = new ColumnConstraints(); col.setPercentWidth(50); col.setHgrow(Priority.ALWAYS);
        ColumnConstraints col2 = new ColumnConstraints(); col2.setPercentWidth(50); col2.setHgrow(Priority.ALWAYS);
        actions.getColumnConstraints().setAll(col, col2);
        Button create = actionButton("\uE787", "Create Timetable Draft", () -> unavailableAction.accept("Create Timetable Draft"));
        Button add = actionButton("\uE716", "Add User Account", () -> addUserAction.run());
        Button review = actionButton("\uE715", "Review Requests", () -> unavailableAction.accept("Requests Management"));
        Button settings = actionButton("\uE713", "Configure Settings", () -> unavailableAction.accept("Scheduling Configuration"));
        actions.add(create, 0, 0); actions.add(add, 1, 0); actions.add(review, 0, 1); actions.add(settings, 1, 1);
        quickPanel.getChildren().add(actions);
    }

    private Button actionButton(String icon, String text, Runnable action) {
        Label glyph = icon(icon, "quick-action-icon");
        Label caption = new Label(text); caption.getStyleClass().add("quick-action-label");
        caption.setWrapText(true);
        Label arrow = new Label("\uE72A"); arrow.getStyleClass().add("quick-action-arrow");
        HBox graphic = new HBox(10, glyph, caption, arrow); graphic.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(caption, Priority.ALWAYS);
        Button button = new Button("", graphic); button.getStyleClass().add("quick-action");
        button.setAccessibleText(text); button.setMaxWidth(Double.MAX_VALUE); button.setMinHeight(56);
        button.setOnAction(event -> action.run());
        return button;
    }

    private void buildPromo() {
        HBox promoHeader = new HBox(8); promoHeader.setAlignment(Pos.TOP_RIGHT);
        VBox words = new VBox(3); words.setAlignment(Pos.CENTER_RIGHT);
        Label brand = new Label("UniCal"); brand.getStyleClass().add("promo-brand");
        Label subtitle = new Label("Building a smarter\nacademic experience"); subtitle.getStyleClass().add("promo-subtitle"); subtitle.setWrapText(true);
        words.getChildren().addAll(brand, subtitle); promoHeader.getChildren().add(words);
        ImageView campus = new ImageView(new javafx.scene.image.Image(
                WelcomeView.class.getResource("/com/unical/assets/unical-welcome-illustration.png").toExternalForm()));
        campus.setPreserveRatio(true); campus.setSmooth(true); campus.setFitWidth(340); campus.setFitHeight(185);
        campus.fitWidthProperty().bind(promoPanel.widthProperty().subtract(24).multiply(.78));
        campus.setMouseTransparent(true);
        StackPane composition = new StackPane(campus, promoHeader);
        composition.setMinHeight(190); composition.setPrefHeight(205);
        StackPane.setAlignment(campus, Pos.BOTTOM_LEFT);
        StackPane.setAlignment(promoHeader, Pos.TOP_RIGHT);
        promoPanel.getChildren().setAll(composition);
        promoPanel.setPadding(new Insets(14)); promoPanel.setAlignment(Pos.CENTER);
    }

    private Label sectionTitle(String icon, String value) {
        Label label = new Label(value, icon(icon, "section-icon"));
        label.setGraphicTextGap(12);
        label.getStyleClass().add("dashboard-section-title");
        return label;
    }

    public Parent root() { return root; }
    public void setActions(Runnable addUserAction, Runnable openUserManagement, Runnable logoutAction,
                           Consumer<String> unavailableAction) {
        this.addUserAction = addUserAction; this.openUserManagement = openUserManagement;
        this.logoutAction = logoutAction; this.unavailableAction = unavailableAction;
    }
    public void setLoading() {
        message.setText("Loading dashboard data…"); message.getStyleClass().setAll("dashboard-loading");
        content.getChildren().setAll(message);
    }
    public void setError(String text) {
        message.setText(text); message.getStyleClass().setAll("dashboard-error");
        content.getChildren().setAll(message);
    }
    public void setData(AdminDashboardService.DashboardData value) {
        data = value; content.getChildren().setAll(dashboardSections);
        titleFrom(value.admin());
        usersValue.setText(Integer.toString(value.activeUsers()));
        resourcesValue.setText(Integer.toString(value.activeResources()));
        pendingValue.setText(Long.toString(value.pendingRequests()));
        notificationCount.setText(Integer.toString(value.unreadNotifications()));
        notificationCount.setVisible(value.unreadNotifications() > 0);
        notificationButton.setAccessibleText("Notifications: " + value.unreadNotifications() + " unread");
        semesterPicker.getItems().setAll(value.semesters());
        List<Semester> active = value.semesters().stream().filter(Semester::active).toList();
        if (active.size() == 1) semesterPicker.setValue(active.get(0));
        else if (active.isEmpty()) semesterPicker.setPromptText("Select Semester");
        else semesterPicker.setPromptText("Choose Active Semester");
        rebuildRequests(value.pendingRows()); rebuildActivity(value.recentActivity()); refreshSemesterSections();
        sidebar.setAdmin(value.admin().fullName());
        String firstName = value.admin().fullName().trim();
        String initial = firstName.isBlank() ? "A" : firstName.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
        profileAvatar.setText(initial);
    }

    private void titleFrom(User admin) {
        greetingTitle.setText("Welcome back, " + admin.fullName() + "!");
    }

    private void refreshSemesterSections() {
        if (data == null) return;
        Semester selected = semesterPicker.getValue();
        List<Timetable> selectedRows = selected == null ? List.of() : data.timetables().stream()
                .filter(value -> value.semester().semesterId().equals(selected.semesterId())).toList();
        timetableValue.setText(selected == null ? "—" : Integer.toString(selectedRows.size()));
        rebuildChart(selected, selectedRows);
    }

    private void rebuildChart(Semester selected, List<Timetable> rows) {
        chartPanel.getChildren().clear();
        HBox heading = new HBox(10, sectionTitle("\uE787", "Timetable Overview"));
        Region spacer = new Region(); HBox.setHgrow(spacer, Priority.ALWAYS);
        Button manage = new Button("Manage Timetables   →"); manage.getStyleClass().add("outline-action"); manage.setOnAction(event -> unavailableAction.accept("Timetable Management"));
        heading.getChildren().addAll(spacer, manage); chartPanel.getChildren().add(heading);
        if (selected == null) {
            Label empty = new Label("Select a semester to view timetable status."); empty.getStyleClass().add("dashboard-empty");
            chartPanel.getChildren().add(empty); return;
        }
        Map<TimetableStatus, Integer> counts = new EnumMap<>(TimetableStatus.class);
        for (TimetableStatus status : TimetableStatus.values()) counts.put(status, 0);
        rows.forEach(row -> counts.compute(row.status(), (key, count) -> count + 1));
        int total = rows.size();
        StackPane donut = donut(counts, total);
        VBox legend = new VBox(11);
        for (TimetableStatus status : TimetableStatus.values()) {
            HBox line = new HBox(10); line.setAlignment(Pos.CENTER_LEFT);
            Label dot = new Label("●"); dot.setTextFill(chartColor(status));
            Label name = new Label(status.name()); name.getStyleClass().add("chart-legend"); HBox.setHgrow(name, Priority.ALWAYS);
            Label count = new Label(Integer.toString(counts.get(status))); count.getStyleClass().add("chart-count");
            double percent = total == 0 ? 0 : 100.0 * counts.get(status) / total;
            Label value = new Label(String.format(java.util.Locale.ROOT, "%.1f%%", percent)); value.getStyleClass().add("chart-percent");
            line.getChildren().addAll(dot, name, count, value); legend.getChildren().add(line);
        }
        HBox chartBody = new HBox(16, donut, legend); chartBody.setAlignment(Pos.CENTER); HBox.setHgrow(legend, Priority.ALWAYS);
        chartPanel.getChildren().add(chartBody);
    }

    private StackPane donut(Map<TimetableStatus, Integer> counts, int total) {
        double diameter = 165, center = diameter / 2, radius = 68, inner = 44;
        StackPane pane = new StackPane(); pane.setMinSize(diameter, diameter); pane.setPrefSize(diameter, diameter); pane.setMaxSize(diameter, diameter);
        javafx.scene.layout.Pane arcs = new javafx.scene.layout.Pane(); arcs.setPrefSize(diameter, diameter); arcs.setMinSize(diameter, diameter);
        if (total > 0) {
            double start = 90;
            for (TimetableStatus status : TimetableStatus.values()) {
                int count = counts.get(status); if (count == 0) continue;
                double length = -360.0 * count / total;
                Arc arc = new Arc(center, center, radius, radius, start, length);
                arc.setType(ArcType.OPEN); arc.setFill(Color.TRANSPARENT); arc.setStroke(chartColor(status)); arc.setStrokeWidth(radius - inner); arcs.getChildren().add(arc);
                start += length;
            }
        } else {
            Arc arc = new Arc(center, center, radius, radius, 0, 360); arc.setType(ArcType.OPEN);
            arc.setFill(Color.TRANSPARENT); arc.setStroke(Color.web("#dce5f2")); arc.setStrokeWidth(radius - inner); arcs.getChildren().add(arc);
        }
        VBox centerText = new VBox(-2, new Label(Integer.toString(total)), new Label("Total")); centerText.setAlignment(Pos.CENTER);
        centerText.getChildren().get(0).getStyleClass().add("donut-total"); centerText.getChildren().get(1).getStyleClass().add("donut-caption");
        pane.getChildren().addAll(arcs, centerText); return pane;
    }

    private Color chartColor(TimetableStatus status) {
        return switch (status) { case Draft -> Color.web("#0868f7"); case Published -> Color.web("#00a77d"); case Archived -> Color.web("#a8b8ce"); };
    }

    private void rebuildRequests(List<AdminDashboardService.PendingRequestRow> rows) {
        requestPanel.getChildren().clear();
        HBox heading = new HBox(10, sectionTitle("\uE715", "Pending Requests"));
        Region spacer = new Region(); HBox.setHgrow(spacer, Priority.ALWAYS);
        Button viewAll = new Button("View All   →"); viewAll.getStyleClass().add("outline-action"); viewAll.setOnAction(event -> unavailableAction.accept("Requests Management"));
        heading.getChildren().addAll(spacer, viewAll); requestPanel.getChildren().add(heading);
        GridPane table = new GridPane(); table.getStyleClass().add("request-table");
        double[] widths = {10, 17, 22, 15, 13, 23};
        for (int i = 0; i < widths.length; i++) { ColumnConstraints c = new ColumnConstraints(); c.setPercentWidth(widths[i]); c.setHgrow(Priority.ALWAYS); table.getColumnConstraints().add(c); }
        String[] headers = {"Request ID", "Type", "Submitted By", "Date", "Status", "Action"};
        for (int col = 0; col < headers.length; col++) { Label h = new Label(headers[col]); h.getStyleClass().add("request-header"); table.add(h, col, 0); }
        if (rows.isEmpty()) {
            Label empty = new Label("No pending requests."); empty.getStyleClass().add("dashboard-empty"); table.add(empty, 0, 1, 6, 1);
        } else {
            int shown = Math.min(4, rows.size());
            for (int i = 0; i < shown; i++) {
                var request = rows.get(i); int row = i + 1;
                Label id = cell("#" + request.requestId(), true); Label type = cell(request.type(), false);
                Label submitted = cell(request.submittedBy(), false); Label date = cell(DATE.format(request.submittedAt()), false);
                Label status = new Label("Pending"); status.getStyleClass().add("status-pill");
                Button review = new Button("Review"); review.getStyleClass().add("review-request");
                review.setOnAction(event -> unavailableAction.accept("Requests Management"));
                table.addRow(row, id, type, submitted, date, status, review);
            }
        }
        requestPanel.getChildren().add(table);
    }

    private Label cell(String value, boolean strong) {
        Label label = new Label(value); label.setWrapText(true); label.getStyleClass().add(strong ? "request-cell-strong" : "request-cell"); return label;
    }

    private void rebuildActivity(List<AdminDashboardService.AuditActivity> events) {
        activityPanel.getChildren().clear();
        HBox heading = new HBox(8, sectionTitle("\uE81C", "Recent Activity"));
        Region spacer = new Region(); HBox.setHgrow(spacer, Priority.ALWAYS);
        Button viewAll = new Button("View All →"); viewAll.getStyleClass().add("small-outline-action"); viewAll.setOnAction(event -> unavailableAction.accept("Audit History"));
        heading.getChildren().addAll(spacer, viewAll); activityPanel.getChildren().add(heading);
        if (events.isEmpty()) {
            Label empty = new Label("No recorded activity yet."); empty.getStyleClass().add("dashboard-empty"); activityPanel.getChildren().add(empty); return;
        }
        for (var event : events) {
            Label title = new Label(readableAction(event.action())); title.getStyleClass().add("activity-title");
            String entity = event.entityType() + (event.entityId() == null ? "" : " #" + event.entityId());
            Label details = new Label(entity + " · " + event.actor()); details.getStyleClass().add("activity-detail"); details.setWrapText(true);
            Label time = new Label(relativeTime(event.performedAt())); time.getStyleClass().add("activity-time");
            VBox text = new VBox(3, title, details); HBox row = new HBox(10, timelineDot(), text, time);
            row.setAlignment(Pos.TOP_LEFT); HBox.setHgrow(text, Priority.ALWAYS); activityPanel.getChildren().add(row);
        }
    }

    private Label timelineDot() { Label dot = new Label("●"); dot.getStyleClass().add("activity-dot"); return dot; }
    private String readableAction(String action) { return action.replaceAll("([a-z])([A-Z])", "$1 $2"); }
    private String relativeTime(LocalDateTime time) {
        Duration duration = Duration.between(time, LocalDateTime.now());
        if (duration.isNegative() || duration.toMinutes() < 1) return "Just now";
        if (duration.toHours() < 1) return duration.toMinutes() + " min ago";
        if (duration.toDays() < 1) return duration.toHours() + " hours ago";
        if (duration.toDays() < 30) return duration.toDays() + " days ago";
        return DATE.format(time);
    }

    public void showUnavailable(String destination) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION,
                destination + " is not implemented in this Phase 2 dashboard scope.");
        alert.setHeaderText("Not available yet"); alert.showAndWait();
    }
}
