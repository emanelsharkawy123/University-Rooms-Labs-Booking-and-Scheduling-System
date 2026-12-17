package com.unical.view;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Shared Student page shell; Stage and Scene ownership stays with the controller. */
public final class StudentModuleView {
    private final BorderPane root = new BorderPane();
    private final StudentSidebar sidebar;
    private final Label pageTitle = new Label();
    private final Label subtitle = new Label();
    private final Label semester = new Label("Active Semester: Unavailable");
    private final Label profileInitial = new Label("S");
    private final StackPane content = new StackPane();

    public StudentModuleView(java.util.function.Consumer<String> navigation, Runnable logout) {
        root.getStyleClass().add("student-shell");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(StudentModuleView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        root.getStylesheets().add(StudentModuleView.class.getResource("/com/unical/student-module.css").toExternalForm());
        sidebar = new StudentSidebar(root.widthProperty(), navigation, logout);
        root.setLeft(sidebar);
        pageTitle.getStyleClass().add("dashboard-title");
        subtitle.getStyleClass().add("dashboard-subtitle");
        Label diamond = new Label("◇");
        diamond.getStyleClass().add("student-header-diamond");
        profileInitial.getStyleClass().add("dashboard-avatar-letter");
        StackPane avatar = new StackPane(profileInitial);
        avatar.getStyleClass().add("dashboard-avatar");
        HBox controls = new HBox(12, semester, diamond, avatar);
        controls.setAlignment(Pos.CENTER_RIGHT);
        VBox heading = new VBox(3, pageTitle, subtitle);
        HBox header = new HBox(18, heading, controls);
        header.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(heading, Priority.ALWAYS);
        VBox page = new VBox(18, header, content);
        page.setPadding(new Insets(28, 24, 24, 22));
        VBox.setVgrow(content, Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPannable(true);
        scroll.getStyleClass().add("dashboard-scroll");
        root.setCenter(scroll);
    }

    public Parent root() { return root; }
    public void showScreen(String selected, String title, String description, Parent view) {
        sidebar.setSelected(selected);
        pageTitle.getStyleClass().remove("student-dashboard-page-title");
        subtitle.getStyleClass().remove("student-dashboard-page-subtitle");
        if ("Student Dashboard".equals(selected)) {
            pageTitle.getStyleClass().add("student-dashboard-page-title");
            subtitle.getStyleClass().add("student-dashboard-page-subtitle");
        }
        pageTitle.setText(title);
        subtitle.setText(description);
        content.getChildren().setAll(view);
    }
    public void setStudentName(String name) { sidebar.setStudent(name); profileInitial.setText(name == null || name.isBlank()
            ? "S" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT)); }
    public void setSemester(String name) { semester.setText("Active Semester: "
            + (name == null || name.isBlank() ? "Unavailable" : name)); }
    public void showMessage(String text, boolean error) {
        Label message = new Label(text);
        message.setWrapText(true);
        message.getStyleClass().add(error ? "student-error" : "student-empty-message");
        content.getChildren().setAll(message);
    }
}
