package com.unical.view;

import com.unical.service.StudentModuleService;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Screen 26 — authenticated Student dashboard. */
public final class StudentDashboardView {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final VBox root = new VBox(12);
    private final Label enrolledValue = new Label("Unavailable");
    private final Label groupValue = new Label("Not linked");
    private final Label upcomingValue = new Label("Unavailable");
    private final Label notificationsValue = new Label("0");
    private final VBox upcomingList = new VBox(8);
    private final VBox recentNotifications = new VBox(7);
    private Consumer<Integer> openSession = ignored -> { };
    private Runnable openTimetable = () -> { };
    private Runnable openNotifications = () -> { };

    public StudentDashboardView() {
        root.getStyleClass().add("student-content");
        HBox cards = new HBox(10,
                metric("Enrolled courses", enrolledValue, "Course enrollment is not provided by current Student services", "\uE787"),
                metric("Assigned group", groupValue, "Current authenticated assignment", "\uE716"),
                metric("Upcoming sessions", upcomingValue, "In your published group timetable", "\uE787"),
                metric("Notifications", notificationsValue, "Unread messages", "\uE7F4"));
        cards.getChildren().forEach(node -> HBox.setHgrow(node, Priority.ALWAYS));

        VBox courses = panel("Enrolled courses");
        Label unavailable = new Label("Course enrollment data is unavailable");
        unavailable.getStyleClass().add("student-empty-title");
        Label explanation = new Label("The existing Student services provide group timetable assignments, not an independent student-course enrollment record.");
        explanation.setWrapText(true);
        explanation.getStyleClass().add("student-muted");
        VBox courseState = emptyState(unavailable, explanation);
        VBox.setVgrow(courseState, Priority.ALWAYS);
        courses.getChildren().add(courseState);

        VBox upcoming = panel("Upcoming sessions");
        Button timetable = new Button("View timetable →");
        timetable.getStyleClass().add("outline-action");
        timetable.setOnAction(event -> openTimetable.run());
        HBox titleRow = new HBox(10, new Label(""), timetable);
        titleRow.setAlignment(Pos.CENTER_RIGHT);
        upcoming.getChildren().addAll(titleRow, upcomingList);
        VBox.setVgrow(upcoming, Priority.ALWAYS);

        HBox courseAndSessions = new HBox(10, courses, upcoming);
        courseAndSessions.setMinHeight(360);
        HBox.setHgrow(courses, Priority.ALWAYS);
        HBox.setHgrow(upcoming, Priority.ALWAYS);
        courses.prefWidthProperty().bind(root.widthProperty().subtract(10).multiply(.59));
        upcoming.prefWidthProperty().bind(root.widthProperty().subtract(10).multiply(.41));
        VBox notificationPanel = panel("Notifications");
        Button viewNotifications = new Button("View notifications");
        viewNotifications.getStyleClass().add("outline-action");
        viewNotifications.setOnAction(event -> openNotifications.run());
        HBox notificationRow = new HBox(12, recentNotifications, viewNotifications);
        notificationRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(recentNotifications, Priority.ALWAYS);
        notificationPanel.getChildren().add(notificationRow);
        notificationPanel.setPrefHeight(128);
        notificationPanel.setMinHeight(105);

        root.getChildren().addAll(cards, courseAndSessions, notificationPanel);
        VBox.setVgrow(courseAndSessions, Priority.ALWAYS);
    }

    private VBox metric(String title, Label value, String caption, String iconText) {
        Label icon = new Label(iconText);
        icon.getStyleClass().add("metric-icon");
        Label heading = new Label(title);
        heading.getStyleClass().add("metric-title");
        value.getStyleClass().add("metric-value");
        Label note = new Label(caption);
        note.getStyleClass().add("metric-caption");
        note.setWrapText(true);
        HBox row = new HBox(8, icon, new VBox(1, heading, value, note));
        row.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(row);
        card.getStyleClass().addAll("dashboard-panel", "student-metric");
        card.setPadding(new Insets(10));
        HBox.setHgrow(row.getChildren().get(1), Priority.ALWAYS);
        return card;
    }

    private static VBox panel(String title) {
        Label heading = new Label(title);
        heading.getStyleClass().add("dashboard-section-title");
        VBox panel = new VBox(10, heading);
        panel.getStyleClass().add("dashboard-panel");
        panel.setPadding(new Insets(14));
        return panel;
    }

    private static VBox emptyState(Label title, Label explanation) {
        VBox state = new VBox(8, title, explanation);
        state.getStyleClass().add("student-empty-state");
        state.setAlignment(Pos.CENTER);
        state.setPadding(new Insets(24));
        return state;
    }

    public Parent root() { return root; }
    public void setActions(Consumer<Integer> openSession, Runnable openTimetable, Runnable openNotifications) {
        this.openSession = openSession;
        this.openTimetable = openTimetable;
        this.openNotifications = openNotifications;
    }

    public void setData(StudentModuleService.DashboardData data) {
        groupValue.setText(data.group() == null ? "Not linked" : data.group().groupName());
        upcomingValue.setText(data.group() == null ? "Unavailable" : Integer.toString(data.upcomingSessions().size()));
        notificationsValue.setText(Long.toString(data.unreadNotificationCount()));
        upcomingList.getChildren().clear();
        if (data.group() == null) {
            upcomingList.getChildren().add(emptyState(new Label("No group assigned"),
                    new Label("A student-to-group membership in the active semester is needed to show sessions.")));
        } else if (data.upcomingSessions().isEmpty()) {
            upcomingList.getChildren().add(emptyState(new Label("No upcoming sessions"),
                    new Label("No future occurrences are present in your Published group timetable.")));
        } else {
            data.upcomingSessions().forEach(session -> {
                String name = session.course() == null ? "Course unavailable" : session.course().courseName();
                Button item = new Button(name + "  ·  " + DATE.format(session.occurrence().occurrenceDate())
                        + "  ·  " + session.occurrence().startTime().format(TIME));
                item.getStyleClass().add("student-list-item");
                item.setMaxWidth(Double.MAX_VALUE);
                item.setOnAction(event -> openSession.accept(session.occurrence().occurrenceId()));
                upcomingList.getChildren().add(item);
            });
        }
        recentNotifications.getChildren().clear();
        if (data.recentNotifications().isEmpty()) {
            recentNotifications.getChildren().add(new Label("No notification records are available for this account."));
        } else {
            data.recentNotifications().forEach(notification -> recentNotifications.getChildren().add(
                    new Label((notification.isRead() ? "Read · " : "Unread · ") + notification.title())));
        }
    }
}
