package com.unical.view;

import com.unical.model.AccountStatus;
import com.unical.model.User;
import com.unical.model.UserRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Admin-only account list and actions backed by UserManagementService. */
public final class UserManagementView {
    private final TableView<User> table = new TableView<>();
    private final Button create = new Button("+  Add New User");
    private final BorderPane root = new BorderPane();
    private final VBox content = new VBox(22);
    private AdminSidebar sidebar;
    private final Label message = new Label();
    private final Label headerInitial = new Label("A");
    private final Label totalUsers = new Label("0 total users");
    private final Label showingRows = new Label("Showing 0 of 0 users");
    private final Label totalValue = new Label("0");
    private final Label adminValue = new Label("0");
    private final Label doctorValue = new Label("0");
    private final Label labValue = new Label("0");
    private final TextField search = new TextField();
    private final ComboBox<String> roleFilter = new ComboBox<>();
    private final ComboBox<String> statusFilter = new ComboBox<>();
    private final ComboBox<Integer> pageSize = new ComboBox<>();
    private final HBox pageControls = new HBox(7);
    private final List<User> allUsers = new ArrayList<>();
    private Runnable createAction = () -> { };
    private Runnable editAction = () -> { };
    private Runnable deactivateAction = () -> { };
    private Runnable dashboardAction = () -> { };
    private Runnable logoutAction = () -> { };
    private Consumer<String> navigationAction = this::showUnavailable;
    private int currentPage = 1;

    public UserManagementView() {
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(UserManagementView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        root.getStylesheets().add(UserManagementView.class.getResource("/com/unical/user-management.css").toExternalForm());

        sidebar = new AdminSidebar(root.widthProperty(), "User Management", this::handleNavigation, () -> logoutAction.run());
        root.setLeft(sidebar);

        content.setPadding(new Insets(32, 30, 28, 34));
        content.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true); scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("dashboard-scroll");
        root.setCenter(scroll);
        buildContent();
        setUsers(List.of());
        setMessage("", false);
    }

    private void handleNavigation(String destination) {
        if ("Dashboard".equals(destination)) dashboardAction.run();
        else if (!"User Management".equals(destination)) navigationAction.accept(destination);
    }

    private void buildContent() {
        Button notification = new Button("", icon("\uE7F4", "um-header-icon"));
        notification.getStyleClass().add("um-header-button");
        notification.setAccessibleText("Notifications");
        notification.setOnAction(event -> navigationAction.accept("Notifications"));
        headerInitial.getStyleClass().add("dashboard-avatar-letter");
        StackPane profileCircle = new StackPane(headerInitial); profileCircle.getStyleClass().add("dashboard-avatar");
        Button profile = new Button("", profileCircle); profile.getStyleClass().add("profile-button");
        profile.setAccessibleText("Administrator profile");
        profile.setOnAction(event -> showUnavailable("Profile options"));
        Label profileArrow = new Label("⌄"); profileArrow.getStyleClass().add("header-divider");
        Separator divider = new Separator(Orientation.VERTICAL); divider.setPrefHeight(24);
        HBox topControls = new HBox(14, notification, divider, profile, profileArrow);
        topControls.setAlignment(Pos.CENTER_RIGHT); topControls.getStyleClass().add("um-top-controls");

        Label title = new Label("User Management"); title.getStyleClass().add("dashboard-title");
        Label subtitle = new Label("Manage university system accounts and user roles.");
        subtitle.getStyleClass().add("dashboard-subtitle"); subtitle.setWrapText(true);
        VBox headingText = new VBox(3, title, subtitle);
        HBox heading = new HBox(20, headingText, create);
        heading.setAlignment(Pos.CENTER_LEFT); HBox.setHgrow(headingText, Priority.ALWAYS);
        create.getStyleClass().add("um-primary-button"); create.setOnAction(event -> createAction.run());
        content.getChildren().addAll(topControls, heading);

        HBox metrics = new HBox(14,
                metricCard("\uE716", "Total Users", totalValue, "All university accounts"),
                metricCard("\uE8D7", "Admins", adminValue, "System administrators"),
                metricCard("\uE8D9", "Doctors", doctorValue, "Teaching staff"),
                metricCard("\uE8F1", "Lab Supervisors", labValue, "Laboratory staff"));
        metrics.getChildren().forEach(node -> HBox.setHgrow(node, Priority.ALWAYS));
        content.getChildren().add(metrics);

        VBox usersPanel = new VBox(14);
        usersPanel.getStyleClass().addAll("dashboard-panel", "users-panel");
        HBox tableHeading = new HBox(12);
        Label allUsersTitle = new Label("All Users"); allUsersTitle.getStyleClass().add("users-section-title");
        Region spacer = new Region(); HBox.setHgrow(spacer, Priority.ALWAYS);
        totalUsers.getStyleClass().add("users-total");
        tableHeading.getChildren().addAll(allUsersTitle, spacer, totalUsers);

        HBox filters = new HBox(14);
        search.setPromptText("⌕   Search by name or email..."); search.getStyleClass().add("users-search");
        search.textProperty().addListener((observable, oldValue, newValue) -> { currentPage = 1; refreshTable(); });
        HBox.setHgrow(search, Priority.ALWAYS);
        Region filterSpacer = new Region(); HBox.setHgrow(filterSpacer, Priority.ALWAYS);
        roleFilter.getItems().setAll("All Roles", "Admin", "Doctor", "Lab Supervisor", "Student");
        roleFilter.setValue("All Roles"); roleFilter.getStyleClass().add("users-filter");
        statusFilter.getItems().setAll("All Statuses", "Active", "Inactive");
        statusFilter.setValue("All Statuses"); statusFilter.getStyleClass().add("users-filter");
        roleFilter.setOnAction(event -> { currentPage = 1; refreshTable(); });
        statusFilter.setOnAction(event -> { currentPage = 1; refreshTable(); });
        filters.getChildren().addAll(search, filterSpacer, roleFilter, statusFilter);

        configureTable();
        message.getStyleClass().add("um-message"); message.setWrapText(true);
        HBox footer = new HBox(12);
        footer.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(showingRows, Priority.ALWAYS);
        Label rowsLabel = new Label("Rows per page:"); rowsLabel.getStyleClass().add("pagination-caption");
        pageSize.getItems().setAll(6, 10, 20); pageSize.setValue(6); pageSize.getStyleClass().add("page-size-picker");
        pageSize.setOnAction(event -> { currentPage = 1; refreshTable(); });
        footer.getChildren().addAll(showingRows, pageControls, rowsLabel, pageSize);
        usersPanel.getChildren().addAll(tableHeading, filters, table, message, footer);
        VBox.setVgrow(table, Priority.ALWAYS);
        content.getChildren().add(usersPanel);
    }

    private void configureTable() {
        table.getStyleClass().add("users-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("No matching user accounts."));
        TableColumn<User, String> id = new TableColumn<>("User ID");
        id.setCellValueFactory(cell -> new ReadOnlyStringWrapper("#U" + cell.getValue().userId()));
        id.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty); setText(empty ? null : value); setGraphic(null);
                if (!empty && !getStyleClass().contains("user-id-cell")) getStyleClass().add("user-id-cell");
                if (empty) getStyleClass().remove("user-id-cell");
            }
        });
        TableColumn<User, String> name = new TableColumn<>("Full Name");
        name.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().fullName()));
        TableColumn<User, String> email = new TableColumn<>("Email");
        email.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().email() == null ? "" : cell.getValue().email()));
        email.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty); setText(empty ? null : value);
                if (!empty && !getStyleClass().contains("user-email-cell")) getStyleClass().add("user-email-cell");
                if (empty) getStyleClass().remove("user-email-cell");
            }
        });
        TableColumn<User, String> role = new TableColumn<>("Role");
        role.setCellValueFactory(cell -> new ReadOnlyStringWrapper(roleLabel(cell.getValue().role())));
        role.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                if (empty) { setGraphic(null); setText(null); }
                else {
                    Label pill = new Label(value); pill.getStyleClass().addAll("user-pill", roleClass(value));
                    setGraphic(pill); setText(null);
                }
            }
        });
        TableColumn<User, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().accountStatus().databaseValue()));
        status.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                if (empty) { setGraphic(null); setText(null); }
                else {
                    Label pill = new Label(value); pill.getStyleClass().addAll("user-pill", value.equals("Active") ? "user-active" : "user-inactive");
                    setGraphic(pill); setText(null);
                }
            }
        });
        TableColumn<User, User> actions = new TableColumn<>("Actions");
        actions.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        actions.setCellFactory(column -> new TableCell<>() {
            private final Button view = actionButton("\uE8A7", "View account details");
            private final Button edit = actionButton("\uE70F", "Edit account");
            private final Button deactivate = actionButton("\uE711", "Deactivate account");
            private final HBox buttons = new HBox(13, view, edit, deactivate);
            {
                buttons.setAlignment(Pos.CENTER_LEFT);
                view.setOnAction(event -> {
                    User user = getItem(); if (user == null) return;
                    table.getSelectionModel().select(user); showDetails(user);
                });
                edit.setOnAction(event -> {
                    User user = getItem(); if (user == null) return;
                    table.getSelectionModel().select(user); editAction.run();
                });
                deactivate.setOnAction(event -> {
                    User user = getItem(); if (user == null) return;
                    table.getSelectionModel().select(user); deactivateAction.run();
                });
            }
            @Override protected void updateItem(User user, boolean empty) {
                super.updateItem(user, empty);
                setGraphic(empty ? null : buttons);
                if (!empty && user != null) {
                    boolean manageable = user.role() != UserRole.ADMIN;
                    edit.setDisable(!manageable);
                    deactivate.setDisable(!manageable || user.accountStatus() == AccountStatus.INACTIVE);
                }
            }
        });
        id.setPrefWidth(130); name.setPrefWidth(225); email.setPrefWidth(330);
        role.setPrefWidth(190); status.setPrefWidth(175); actions.setPrefWidth(190);
        table.getColumns().setAll(id, name, email, role, status, actions);
    }

    private Button actionButton(String glyph, String tooltip) {
        Button button = new Button("", icon(glyph, "user-action-icon"));
        button.getStyleClass().add("user-action-button"); button.setAccessibleText(tooltip);
        button.setTooltip(new Tooltip(tooltip));
        return button;
    }

    private VBox metricCard(String glyph, String title, Label value, String caption) {
        Label badge = icon(glyph, "metric-icon");
        Label heading = new Label(title); heading.getStyleClass().add("metric-title");
        value.getStyleClass().add("metric-value");
        Label detail = new Label(caption); detail.getStyleClass().add("metric-caption");
        VBox labels = new VBox(4, heading, value, detail);
        HBox row = new HBox(18, badge, labels); row.setAlignment(Pos.CENTER_LEFT); HBox.setHgrow(labels, Priority.ALWAYS);
        VBox card = new VBox(row); card.getStyleClass().addAll("dashboard-panel", "metric-card", "um-metric-card");
        card.setPadding(new Insets(17));
        return card;
    }

    private Label icon(String glyph, String styleClass) {
        Label label = new Label(glyph); label.getStyleClass().add(styleClass); return label;
    }

    private String roleLabel(UserRole role) {
        return role == UserRole.LAB_SUPERVISOR ? "Lab Supervisor" : role.databaseValue();
    }

    private String roleClass(String role) {
        return switch (role) {
            case "Admin" -> "role-admin";
            case "Doctor" -> "role-doctor";
            case "Lab Supervisor" -> "role-lab";
            default -> "role-student";
        };
    }

    private void showDetails(User user) {
        String email = user.email() == null || user.email().isBlank() ? "Not provided" : user.email();
        String phone = user.phone() == null || user.phone().isBlank() ? "Not provided" : user.phone();
        Alert details = new Alert(Alert.AlertType.INFORMATION);
        details.setTitle("User account details"); details.setHeaderText(user.fullName());
        details.setContentText("User ID: U" + user.userId()
                + "\nUsername: " + user.username()
                + "\nUniversity Email: " + email
                + "\nRole: " + roleLabel(user.role())
                + "\nStatus: " + user.accountStatus().databaseValue()
                + "\nPhone: " + phone);
        details.showAndWait();
    }

    private void showUnavailable(String destination) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION,
                destination + " is not implemented in this Phase 2 dashboard scope.");
        alert.setHeaderText("Not available yet"); alert.showAndWait();
    }

    public Parent root() { return root; }
    public User selectedUser() { return table.getSelectionModel().getSelectedItem(); }
    public void setUsers(List<User> users) {
        allUsers.clear(); allUsers.addAll(users);
        totalValue.setText(Integer.toString(allUsers.size()));
        adminValue.setText(Long.toString(allUsers.stream().filter(user -> user.role() == UserRole.ADMIN).count()));
        doctorValue.setText(Long.toString(allUsers.stream().filter(user -> user.role() == UserRole.DOCTOR).count()));
        labValue.setText(Long.toString(allUsers.stream().filter(user -> user.role() == UserRole.LAB_SUPERVISOR).count()));
        totalUsers.setText(allUsers.size() + " total users");
        refreshTable();
    }

    private void refreshTable() {
        if (pageSize.getValue() == null) return;
        String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        String selectedRole = roleFilter.getValue();
        String selectedStatus = statusFilter.getValue();
        List<User> filtered = allUsers.stream()
                .filter(user -> query.isEmpty()
                        || contains(user.fullName(), query)
                        || contains(user.email(), query)
                        || contains(user.username(), query))
                .filter(user -> selectedRole == null || selectedRole.equals("All Roles") || selectedRole.equals(roleLabel(user.role())))
                .filter(user -> selectedStatus == null || selectedStatus.equals("All Statuses") || selectedStatus.equals(user.accountStatus().databaseValue()))
                .toList();
        int limit = pageSize.getValue();
        int pageCount = Math.max(1, (filtered.size() + limit - 1) / limit);
        currentPage = Math.min(currentPage, pageCount);
        int from = Math.min((currentPage - 1) * limit, filtered.size());
        int to = Math.min(from + limit, filtered.size());
        table.getItems().setAll(filtered.subList(from, to));
        showingRows.setText(filtered.isEmpty() ? "Showing 0 of 0 users"
                : "Showing " + (from + 1) + "–" + to + " of " + filtered.size() + " users");
        rebuildPageControls(pageCount);
    }

    private boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private void rebuildPageControls(int pageCount) {
        pageControls.getChildren().clear();
        if (!pageControls.getStyleClass().contains("page-controls")) pageControls.getStyleClass().add("page-controls");
        Button previous = pageButton("‹", "Previous page"); previous.setDisable(currentPage <= 1);
        previous.setOnAction(event -> { currentPage--; refreshTable(); }); pageControls.getChildren().add(previous);
        List<Integer> pages = visiblePages(pageCount);
        int last = 0;
        for (int page : pages) {
            if (last != 0 && page > last + 1) {
                Label ellipsis = new Label("…"); ellipsis.getStyleClass().add("pagination-caption"); pageControls.getChildren().add(ellipsis);
            }
            Button pageButton = pageButton(Integer.toString(page), "Page " + page);
            if (page == currentPage) pageButton.getStyleClass().add("current-page");
            pageButton.setOnAction(event -> { currentPage = page; refreshTable(); });
            pageControls.getChildren().add(pageButton); last = page;
        }
        Button next = pageButton("›", "Next page"); next.setDisable(currentPage >= pageCount);
        next.setOnAction(event -> { currentPage++; refreshTable(); }); pageControls.getChildren().add(next);
    }

    private List<Integer> visiblePages(int pageCount) {
        if (pageCount <= 5) return java.util.stream.IntStream.rangeClosed(1, pageCount).boxed().toList();
        if (currentPage <= 3) return List.of(1, 2, 3, pageCount);
        if (currentPage >= pageCount - 2) return List.of(1, pageCount - 2, pageCount - 1, pageCount);
        return List.of(1, currentPage - 1, currentPage, currentPage + 1, pageCount);
    }

    private Button pageButton(String text, String accessibleText) {
        Button button = new Button(text); button.getStyleClass().add("page-button");
        button.setAccessibleText(accessibleText); return button;
    }

    public void setAdmin(User user) {
        if (user == null) return;
        sidebar.setAdmin(user.fullName());
        String name = user.fullName() == null ? "" : user.fullName().trim();
        String initial = name.isEmpty() ? "A" : name.substring(0, 1).toUpperCase(Locale.ROOT);
        headerInitial.setText(initial);
    }

    public void setMessage(String value, boolean error) {
        message.setText(value == null ? "" : value);
        message.getStyleClass().removeAll("success-message", "error-message");
        if (value != null && !value.isBlank()) message.getStyleClass().add(error ? "error-message" : "success-message");
    }
    public void onCreate(Runnable action) { createAction = action; }
    public void onEdit(Runnable action) { editAction = action; }
    public void onDeactivate(Runnable action) { deactivateAction = action; }
    public void onBack(Runnable action) { dashboardAction = action; }
    public void onLogout(Runnable action) { logoutAction = action; }
    public void onNavigate(Consumer<String> action) { navigationAction = action == null ? this::showUnavailable : action; }
}
