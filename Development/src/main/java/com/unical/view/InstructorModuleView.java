package com.unical.view;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** Shared responsive shell for the authenticated Doctor and Lab Supervisor modules. */
public final class InstructorModuleView {
    private final BorderPane root = new BorderPane();
    private final Map<String, Button> navigation = new LinkedHashMap<>();
    private final Label title = new Label();
    private final Label subtitle = new Label();
    private final Label semester = new Label("Loading...");
    private final VBox page = new VBox(16);
    private final boolean doctor;
    private final String fullName;

    public InstructorModuleView(boolean doctor, String fullName, Consumer<String> navigate, Runnable logout) {
        this.doctor = doctor;
        this.fullName = fullName == null || fullName.isBlank() ? "Instructor" : fullName;
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(InstructorModuleView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        root.getStylesheets().add(InstructorModuleView.class.getResource("/com/unical/admin-management.css").toExternalForm());
        root.setLeft(sidebar(navigate, logout));
        page.setPadding(new Insets(28, 30, 30, 22));
        page.getStyleClass().add("instructor-history-page");
        VBox heading = new VBox(4);
        title.getStyleClass().add("dashboard-title");
        subtitle.getStyleClass().add("dashboard-subtitle"); subtitle.setWrapText(true);
        heading.getChildren().addAll(title, subtitle);
        Label semesterCaption = new Label("ACTIVE SEMESTER"); semesterCaption.getStyleClass().add("weekly-semester-caption");
        HBox header = new HBox(14, heading, new Region(), new VBox(3, semesterCaption, semester));
        header.setAlignment(Pos.CENTER_LEFT); HBox.setHgrow(header.getChildren().get(1), Priority.ALWAYS);
        header.getStyleClass().add("dashboard-header");
        page.getChildren().add(header);
        root.setCenter(page);
    }

    private VBox sidebar(Consumer<String> navigate, Runnable logout) {
        VBox rail = new VBox(8); rail.getStyleClass().add("admin-sidebar");
        rail.setPadding(new Insets(24, 12, 18, 12)); rail.setMinWidth(210); rail.setMaxWidth(280);
        rail.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(210, Math.min(280, root.getWidth() * .179)), root.widthProperty()));
        ImageView logo = WelcomeView.logo(68);
        Label brand = new Label("UniCal"); brand.getStyleClass().add("dashboard-logo-title");
        Label tagline = new Label("University Scheduling System"); tagline.getStyleClass().add("dashboard-logo-subtitle");
        HBox brandRow = new HBox(12, logo, new VBox(1, brand, tagline));
        brandRow.setAlignment(Pos.CENTER_LEFT); brandRow.setPadding(new Insets(4, 4, 15, 4)); rail.getChildren().add(brandRow);
        List<String> items = doctor
                ? List.of("Dashboard", "My Teaching Schedule", "Teaching Assignments", "Weekly Availability", "Availability Change Request", "Session Requests", "My Requests & Notifications")
                : List.of("Dashboard", "My Practical Schedule", "Teaching Assignments", "Weekly Availability", "Request Workflows", "My Requests & Notifications");
        for (String item : items) {
            Label icon = new Label(item.contains("Schedule") ? "\uE787" : item.contains("Availability") ? "\uE713" : item.contains("Requests") ? "\uE715" : "\uE80F");
            icon.getStyleClass().add("dashboard-nav-icon");
            Label text = new Label(item); text.setWrapText(true); text.getStyleClass().add("dashboard-nav-label");
            HBox graphic = new HBox(12, icon, text); graphic.setAlignment(Pos.CENTER_LEFT);
            Button button = new Button("", graphic); button.setMaxWidth(Double.MAX_VALUE); button.setAlignment(Pos.CENTER_LEFT);
            button.setAccessibleText(item); button.getStyleClass().add("dashboard-nav");
            button.setOnAction(event -> navigate.accept(item)); navigation.put(item, button); rail.getChildren().add(button);
        }
        Region spacer = new Region(); VBox.setVgrow(spacer, Priority.ALWAYS); rail.getChildren().add(spacer);
        rail.getChildren().add(new Separator());
        Label initial = new Label(fullName.substring(0, 1).toUpperCase()); initial.getStyleClass().add("sidebar-avatar-letter");
        StackPane avatar = new StackPane(initial); avatar.getStyleClass().add("sidebar-avatar");
        Label name = new Label(fullName); name.getStyleClass().add("sidebar-name"); name.setWrapText(true);
        Label role = new Label(doctor ? "Doctor" : "Lab Supervisor"); role.getStyleClass().add("sidebar-role");
        HBox profile = new HBox(12, avatar, new VBox(4, name, role)); profile.setAlignment(Pos.CENTER_LEFT); rail.getChildren().add(profile);
        Button signOut = new Button("Log Out"); signOut.getStyleClass().add("sidebar-logout");
        signOut.setMaxWidth(Double.MAX_VALUE); signOut.setOnAction(event -> logout.run()); rail.getChildren().add(signOut);
        return rail;
    }

    public void setPage(String active, String heading, String description, Parent content) {
        title.setText(heading); subtitle.setText(description);
        navigation.forEach((key, button) -> {
            button.getStyleClass().remove("dashboard-nav-selected");
            if (key.equals(active)) button.getStyleClass().add("dashboard-nav-selected");
        });
        while (page.getChildren().size() > 1) page.getChildren().remove(1);
        ScrollPane scroll = new ScrollPane(content); scroll.setFitToWidth(true); scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); scroll.getStyleClass().add("dashboard-scroll");
        page.getChildren().add(scroll); VBox.setVgrow(scroll, Priority.ALWAYS);
    }
    public BorderPane root() { return root; }
    public void setSemester(String value) { semester.setText(value == null || value.isBlank() ? "No active semester" : value); }
}
