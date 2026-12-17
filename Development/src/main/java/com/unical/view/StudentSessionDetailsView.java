package com.unical.view;

import com.unical.service.StudentModuleService;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Screen 28 — read-only details for an occurrence already authorized by the Student service. */
public final class StudentSessionDetailsView {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final VBox root = new VBox(12);
    private final Label courseTitle = new Label("Select a session from My Group Timetable");
    private final Label summary = new Label();
    private final Label sessionTypeBadge = new Label();
    private final Label durationBadge = new Label("120 minutes");
    private final VBox sessionInformation = new VBox(14);
    private final VBox resourcesInformation = new VBox(10);
    private Runnable backAction = () -> { };

    public StudentSessionDetailsView() {
        root.getStyleClass().add("student-content");
        Button back = new Button("←  Back to My Group Timetable");
        back.getStyleClass().add("student-back");
        back.setOnAction(event -> backAction.run());
        courseTitle.getStyleClass().add("student-detail-title");
        summary.getStyleClass().add("dashboard-subtitle");
        sessionTypeBadge.getStyleClass().add("student-session-type");
        durationBadge.getStyleClass().add("student-duration-badge");
        HBox badges = new HBox(10, sessionTypeBadge, durationBadge);
        badges.setAlignment(Pos.CENTER_RIGHT);
        VBox heroText = new VBox(6, courseTitle, summary);
        HBox heroRow = new HBox(14, heroText, badges);
        heroRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(heroText, Priority.ALWAYS);
        VBox hero = new VBox(heroRow);
        hero.getStyleClass().add("dashboard-panel");
        hero.setPadding(new Insets(16));

        VBox information = panel("Session information", sessionInformation);
        VBox resources = panel("Allocated resources", resourcesInformation);
        HBox columns = new HBox(10, information, resources);
        HBox.setHgrow(information, Priority.ALWAYS);
        HBox.setHgrow(resources, Priority.ALWAYS);
        information.prefWidthProperty().bind(root.widthProperty().subtract(10).multiply(.58));
        resources.prefWidthProperty().bind(root.widthProperty().subtract(10).multiply(.42));
        root.getChildren().addAll(back, hero, columns);
    }

    private static VBox panel(String title, VBox content) {
        Label heading = new Label(title);
        heading.getStyleClass().add("dashboard-section-title");
        VBox panel = new VBox(14, heading, content);
        panel.getStyleClass().add("dashboard-panel");
        panel.setPadding(new Insets(16));
        VBox.setVgrow(content, Priority.ALWAYS);
        return panel;
    }

    public Parent root() { return root; }
    public void onBack(Runnable action) { backAction = action; }

    public void setData(StudentModuleService.StudentSession session) {
        if (session == null) {
            courseTitle.setText("Session unavailable");
            summary.setText("This session or occurrence was not found in your assigned group timetable.");
            sessionTypeBadge.setText("Unavailable");
            sessionTypeBadge.getStyleClass().removeAll("student-session-type-lecture", "student-session-type-practical");
            sessionInformation.getChildren().setAll(new Label("No session details are available."));
            resourcesInformation.getChildren().setAll(new Label("No allocated resource information is available."));
            return;
        }
        String type = session.sessionType() == null ? "Unavailable" : session.sessionType().name();
        sessionTypeBadge.setText(type);
        sessionTypeBadge.getStyleClass().removeAll("student-session-type-lecture", "student-session-type-practical");
        if (session.sessionType() != null) {
            sessionTypeBadge.getStyleClass().add("student-session-type-" + type.toLowerCase(Locale.ROOT));
        }
        courseTitle.setText(session.course() == null ? "Course unavailable" : session.course().courseName());
        summary.setText((session.sessionType() == null ? "Session" : session.sessionType().name())
                + " session · Group " + (session.group() == null ? "Unavailable" : session.group().groupName()));
        sessionInformation.getChildren().setAll(
                detail("Course", session.course() == null ? "Unavailable" : session.course().courseName()),
                detail("Session type", session.sessionType() == null ? "Unavailable" : session.sessionType().name()),
                detail("Instructor", session.instructor() == null ? "Unavailable" : session.instructor().fullName()),
                detail("Group", session.group() == null ? "Unavailable" : session.group().groupName()),
                detail("Day", session.occurrence().occurrenceDate().getDayOfWeek()
                        .getDisplayName(TextStyle.FULL, Locale.ENGLISH)),
                detail("Date", DATE.format(session.occurrence().occurrenceDate())),
                detail("Time", session.occurrence().startTime().format(TIME) + "–"
                        + session.occurrence().startTime().plusMinutes(120).format(TIME)),
                detail("Duration", "120 minutes"),
                detail("Status", session.occurrence().status().name()),
                detail("Semester", session.semester() == null ? "Unavailable" : session.semester().semesterName()));
        if (session.resource() == null) {
            resourcesInformation.getChildren().setAll(detail("Location", "No active resource allocation is recorded."));
        } else {
            resourcesInformation.getChildren().setAll(
                    detail("Resource", session.resource().resourceName()),
                    detail("Code", session.resource().resourceCode()),
                    detail("Type", session.resource().resourceType() == null
                            ? "Unavailable" : session.resource().resourceType().name()),
                    detail("Location", session.resource().location() == null
                            ? "Unavailable" : session.resource().location()),
                    detail("Capacity", Integer.toString(session.resource().capacity())));
        }
    }

    private static HBox detail(String name, String value) {
        Label field = new Label(name);
        field.getStyleClass().add("student-detail-field");
        Label text = new Label(value == null ? "Unavailable" : value);
        text.getStyleClass().add("student-detail-value");
        text.setWrapText(true);
        HBox row = new HBox(16, field, text);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);
        return row;
    }
}
