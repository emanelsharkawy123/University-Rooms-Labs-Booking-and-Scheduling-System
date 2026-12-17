package com.unical.view;

import com.unical.service.StudentModuleService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.DayOfWeek;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Screen 27 — read-only week view derived from the Student's authorized occurrences. */
public final class StudentTimetableView {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final VBox root = new VBox(12);
    private final Label assignedGroup = new Label();
    private final VBox groupBanner = new VBox(4);
    private final Label groupNotice = new Label();
    private final VBox timetablePanel = new VBox(10);
    private final GridPane grid = new GridPane();
    private final LocalDate weekStart = LocalDate.now(java.time.ZoneId.of("Africa/Cairo"))
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY));
    private StudentModuleService.TimetableData data;
    private Consumer<Integer> openSession = ignored -> { };

    public StudentTimetableView() {
        root.getStyleClass().add("student-content");
        Label groupHeading = new Label("Assigned group");
        groupHeading.getStyleClass().add("student-muted");
        assignedGroup.getStyleClass().add("dashboard-section-title");
        groupBanner.getStyleClass().addAll("dashboard-panel", "student-group-banner");
        groupBanner.setPadding(new Insets(12));
        groupNotice.getStyleClass().add("student-muted");
        groupNotice.setWrapText(true);
        VBox groupIdentity = new VBox(4, groupHeading, assignedGroup);
        HBox groupRow = new HBox(16, groupIdentity, groupNotice);
        groupRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(groupNotice, Priority.ALWAYS);
        groupBanner.getChildren().add(groupRow);

        Label heading = new Label("Weekly timetable");
        heading.getStyleClass().add("dashboard-section-title");
        Label scheduleSummary = new Label("Sessions: 120 min · Sat–Thu");
        scheduleSummary.getStyleClass().add("student-muted");
        grid.getStyleClass().add("student-week-grid");
        timetablePanel.getStyleClass().add("dashboard-panel");
        timetablePanel.setPadding(new Insets(14));
        HBox timetableHeading = new HBox(12, heading, scheduleSummary);
        timetableHeading.setAlignment(Pos.CENTER_LEFT);
        timetablePanel.getChildren().addAll(timetableHeading, grid);
        VBox.setVgrow(timetablePanel, Priority.ALWAYS);
        root.getChildren().addAll(groupBanner, timetablePanel);
    }

    public Parent root() { return root; }
    public void onOpenSession(Consumer<Integer> action) { openSession = action; }

    public void setData(StudentModuleService.TimetableData data) {
        this.data = data;
        assignedGroup.setText(data.group() == null ? "Not available in this account"
                : data.group().groupName());
        groupNotice.setText(data.group() == null
                ? "The student-to-group relation is not present, so no group sessions are shown."
                : "Your assigned group timetable for the active semester.");
        renderGrid();
    }

    private void renderGrid() {
        grid.getChildren().clear();
        grid.getColumnConstraints().clear();
        List<DayOfWeek> days = List.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY,
                DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY);
        ColumnConstraints timeColumn = new ColumnConstraints(68);
        grid.getColumnConstraints().add(timeColumn);
        for (int column = 0; column < days.size(); column++) {
            ColumnConstraints dayColumn = new ColumnConstraints();
            dayColumn.setHgrow(Priority.ALWAYS);
            grid.getColumnConstraints().add(dayColumn);
            LocalDate date = weekStart.plusDays(column);
            Label day = new Label(date.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL,
                    java.util.Locale.ENGLISH));
            day.getStyleClass().add("student-week-header");
            day.setMaxWidth(Double.MAX_VALUE);
            grid.add(day, column + 1, 0);
        }
        if (data == null || data.group() == null) {
            Label empty = new Label("The student-to-group relationship or active semester is not available, so no group sessions are shown.");
            empty.getStyleClass().add("student-empty-state");
            grid.add(empty, 0, 1, days.size() + 1, 1);
            return;
        }
        List<LocalTime> times = data.sessions().stream()
                .filter(session -> inDisplayedWeek(session.occurrence().occurrenceDate()))
                .map(session -> session.occurrence().startTime())
                .distinct().sorted().toList();
        if (times.isEmpty()) {
            Label empty = new Label("No occurrences are scheduled in this week.");
            empty.getStyleClass().add("student-empty-state");
            grid.add(empty, 0, 1, days.size() + 1, 1);
            return;
        }
        int row = 1;
        for (LocalTime time : times) {
            Label timeLabel = new Label(time.format(TIME));
            timeLabel.getStyleClass().add("student-time-label");
            grid.add(timeLabel, 0, row);
            for (int dayIndex = 0; dayIndex < days.size(); dayIndex++) {
                LocalDate day = weekStart.plusDays(dayIndex);
                VBox cell = new VBox(5);
                cell.getStyleClass().add("student-timetable-cell");
                List<StudentModuleService.StudentSession> matches = data.sessions().stream()
                        .filter(session -> session.occurrence().occurrenceDate().equals(day)
                                && session.occurrence().startTime().equals(time)).toList();
                if (matches.isEmpty()) cell.getChildren().add(new Label("—"));
                else matches.forEach(session -> cell.getChildren().add(sessionCard(session)));
                cell.setAlignment(Pos.CENTER);
                grid.add(cell, dayIndex + 1, row);
            }
            row++;
        }
    }

    private Button sessionCard(StudentModuleService.StudentSession session) {
        String course = session.course() == null ? "Course unavailable" : session.course().courseName();
        String type = session.sessionType() == null ? "Session" : session.sessionType().name();
        String status = session.occurrence().status().name();
        String instructor = session.instructor() == null ? "Instructor unavailable" : session.instructor().fullName();
        String location = session.resource() == null ? "Resource unavailable" : session.resource().resourceName();
        String end = session.occurrence().startTime().plusMinutes(120).format(TIME);
        Button card = new Button(course + "\n" + type + " · "
                + session.occurrence().startTime().format(TIME) + "–" + end
                + "\n" + instructor + "\n" + location + " · " + status);
        card.getStyleClass().add("student-session-card");
        card.setMaxWidth(Double.MAX_VALUE);
        card.setOnAction(event -> openSession.accept(session.occurrence().occurrenceId()));
        return card;
    }

    private boolean inDisplayedWeek(LocalDate date) {
        return !date.isBefore(weekStart) && !date.isAfter(weekStart.plusDays(5));
    }
}
