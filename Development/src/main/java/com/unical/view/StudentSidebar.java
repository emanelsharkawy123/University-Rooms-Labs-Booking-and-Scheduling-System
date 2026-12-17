package com.unical.view;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.effect.ColorAdjust;

/** Student-only navigation styled consistently with the existing Admin sidebar. */
public final class StudentSidebar extends VBox {
    private static final Map<String, String> ICONS = Map.of(
            "Student Dashboard", "\uE80F",
            "My Group Timetable", "\uE787",
            "Session Details", "\uE8A5",
            "Notifications", "\uE7F4");
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    private final Label name = new Label("Student");
    private final Label initial = new Label("S");

    public StudentSidebar(ReadOnlyDoubleProperty width, Consumer<String> navigation, Runnable logout) {
        super(8);
        getStyleClass().add("admin-sidebar");
        setPadding(new Insets(24, 12, 18, 12));
        setMinWidth(210);
        setMaxWidth(280);
        prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(210, Math.min(280, width.get() * .18)), width));
        ImageView logo = WelcomeView.logo(68);
        logo.setEffect(new ColorAdjust(0, 0, 1, 0));
        Label brand = new Label("UniCal");
        brand.getStyleClass().add("dashboard-logo-title");
        Label tagline = new Label("University Scheduling System");
        tagline.getStyleClass().add("dashboard-logo-subtitle");
        HBox logoBox = new HBox(12, logo, new VBox(1, brand, tagline));
        logoBox.setAlignment(Pos.CENTER_LEFT);
        logoBox.setPadding(new Insets(4, 4, 15, 4));
        getChildren().add(logoBox);
        for (String label : List.of("Student Dashboard", "My Group Timetable", "Session Details", "Notifications")) {
            Label icon = new Label(ICONS.get(label));
            icon.getStyleClass().add("dashboard-nav-icon");
            Label caption = new Label(label);
            caption.getStyleClass().add("dashboard-nav-label");
            HBox graphic = new HBox(12, icon, caption);
            graphic.setAlignment(Pos.CENTER_LEFT);
            Button button = new Button("", graphic);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setAlignment(Pos.CENTER_LEFT);
            button.setAccessibleText(label);
            button.getStyleClass().add("dashboard-nav");
            button.setOnAction(event -> navigation.accept(label));
            buttons.put(label, button);
            getChildren().add(button);
        }
        setSelected("Student Dashboard");
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        getChildren().add(spacer);
        getChildren().add(new Separator());
        initial.getStyleClass().add("sidebar-avatar-letter");
        StackPane avatar = new StackPane(initial);
        avatar.getStyleClass().add("sidebar-avatar");
        name.getStyleClass().add("sidebar-name");
        name.setWrapText(true);
        Label role = new Label("Student");
        role.getStyleClass().add("sidebar-role");
        HBox profile = new HBox(12, avatar, new VBox(4, name, role));
        profile.setAlignment(Pos.CENTER_LEFT);
        profile.setPadding(new Insets(2, 8, 0, 8));
        getChildren().add(profile);
        Label glyph = new Label("\uE8AC");
        glyph.getStyleClass().add("sidebar-icon");
        Button signOut = new Button("Log Out", glyph);
        signOut.getStyleClass().add("sidebar-logout");
        signOut.setAccessibleText("Log Out");
        signOut.setMaxWidth(Double.MAX_VALUE);
        signOut.setOnAction(event -> logout.run());
        getChildren().add(signOut);
    }

    public void setSelected(String selected) {
        buttons.forEach((label, button) -> {
            button.getStyleClass().remove("dashboard-nav-selected");
            if (label.equals(selected)) button.getStyleClass().add("dashboard-nav-selected");
        });
    }

    public void setStudent(String fullName) {
        String value = fullName == null ? "Student" : fullName.trim();
        name.setText(value.isEmpty() ? "Student" : value);
        initial.setText(value.isEmpty() ? "S" : value.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
    }
}
