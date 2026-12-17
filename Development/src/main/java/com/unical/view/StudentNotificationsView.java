package com.unical.view;

import com.unical.model.Notification;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Screen 29 — recipient-scoped notification list and persisted read state. */
public final class StudentNotificationsView {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.ENGLISH);
    private final VBox root = new VBox(12);
    private final TableView<Notification> table = new TableView<>();
    private final Label heading = new Label("Notification details");
    private final Label status = new Label("No selection");
    private final TextArea message = new TextArea();
    private final Label notice = new Label();
    private final TextField search = new TextField();
    private final Button all = new Button("All");
    private final Button unread = new Button("Unread");
    private final Button read = new Button("Read");
    private final Button markRead = new Button("Mark as read");
    private List<Notification> notifications = List.of();
    private String filter = "All";
    private Consumer<Integer> markReadAction = ignored -> { };

    public StudentNotificationsView() {
        root.getStyleClass().add("student-content");
        configureTable();
        search.setPromptText("Search by title or detail...");
        search.textProperty().addListener((observable, oldValue, newValue) -> filterItems());
        all.setOnAction(event -> setFilter("All"));
        unread.setOnAction(event -> setFilter("Unread"));
        read.setOnAction(event -> setFilter("Read"));
        HBox filters = new HBox(8, all, unread, read, search);
        filters.getStyleClass().add("dashboard-panel");
        filters.setPadding(new Insets(10, 14, 10, 14));
        filters.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(search, Priority.ALWAYS);

        heading.getStyleClass().add("dashboard-section-title");
        status.getStyleClass().add("student-muted");
        message.setEditable(false);
        message.setWrapText(true);
        message.setPrefRowCount(12);
        markRead.getStyleClass().add("student-primary");
        markRead.setOnAction(event -> {
            Notification selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.notificationId() != null && !selected.isRead()) {
                markReadAction.accept(selected.notificationId());
            }
        });
        VBox details = new VBox(10, new HBox(8, heading, status), message, markRead);
        details.getStyleClass().add("dashboard-panel");
        details.setPadding(new Insets(14));
        HBox content = new HBox(10, table, details);
        HBox.setHgrow(table, Priority.ALWAYS);
        HBox.setHgrow(details, Priority.ALWAYS);
        table.prefWidthProperty().bind(root.widthProperty().subtract(10).multiply(.59));
        details.prefWidthProperty().bind(root.widthProperty().subtract(10).multiply(.41));
        VBox.setVgrow(content, Priority.ALWAYS);
        notice.getStyleClass().add("student-muted");
        notice.setWrapText(true);
        root.getChildren().addAll(filters, notice, content);
        setSelected(null);
        setFilter("All");
    }

    private void configureTable() {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("No notification records are available for this account."));
        TableColumn<Notification, String> title = column("Notification", Notification::title);
        TableColumn<Notification, String> date = column("Date", item -> DATE.format(item.createdAt()));
        TableColumn<Notification, String> state = column("Status", item -> item.isRead() ? "Read" : "Unread");
        TableColumn<Notification, String> detail = column("Detail", Notification::message);
        table.getColumns().addAll(title, date, state, detail);
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) -> setSelected(selected));
    }

    private static TableColumn<Notification, String> column(String title,
                                                              java.util.function.Function<Notification, String> text) {
        TableColumn<Notification, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
        return column;
    }

    public Parent root() { return root; }
    public void onMarkAsRead(Consumer<Integer> action) { markReadAction = action; }

    public void setNotifications(List<Notification> values, long unreadCount) {
        notifications = List.copyOf(values);
        notice.setText(notifications.size() + " notifications · " + unreadCount + " unread");
        filterItems();
    }

    public void setLoading() {
        notifications = List.of();
        table.getItems().clear();
        notice.setText("Loading notifications…");
        setSelected(null);
    }

    public void setError(String value) {
        notifications = List.of();
        table.getItems().clear();
        notice.setText(value == null ? "Unable to load notifications." : value);
        message.setText("");
        setSelected(null);
    }

    private void setFilter(String value) {
        filter = value;
        all.getStyleClass().remove("student-filter-selected");
        unread.getStyleClass().remove("student-filter-selected");
        read.getStyleClass().remove("student-filter-selected");
        Button selected = switch (value) { case "Unread" -> unread; case "Read" -> read; default -> all; };
        selected.getStyleClass().add("student-filter-selected");
        filterItems();
    }

    private void filterItems() {
        String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        table.setItems(FXCollections.observableArrayList(notifications.stream()
                .filter(item -> "All".equals(filter) || ("Unread".equals(filter) && !item.isRead())
                        || ("Read".equals(filter) && item.isRead()))
                .filter(item -> query.isEmpty() || item.title().toLowerCase(Locale.ROOT).contains(query)
                        || item.message().toLowerCase(Locale.ROOT).contains(query))
                .toList()));
    }

    private void setSelected(Notification selected) {
        if (selected == null) {
            heading.setText("Notification details");
            status.setText("No selection");
            message.setText("Select a notification to view its details and read status.");
            markRead.setDisable(true);
            return;
        }
        heading.setText(selected.title());
        status.setText(selected.isRead() ? "Read" : "Unread");
        message.setText(selected.message() + "\n\nType: " + selected.notificationType()
                + "\nReceived: " + DATE.format(selected.createdAt()));
        markRead.setDisable(selected.isRead());
    }
}
