package com.unical.view;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Private-account entry point; there is intentionally no public registration action. */
public final class GetStartedView {
    private final StackPane root = new StackPane();
    private final Button login = new Button("Log In");
    private final Button back = new Button("←  Back");

    public GetStartedView() {
        root.getChildren().addAll(new Phase1Backdrop(), WelcomeView.illustration(root), content());
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.setMinSize(0, 0);
    }

    private Parent content() {
        Label heading = new Label("Get Started"); heading.getStyleClass().add("welcome-title");
        Label subtitle = new Label("Sign in to your university account and explore all\nfeatures designed for you.");
        subtitle.getStyleClass().add("welcome-subtitle"); subtitle.setAlignment(Pos.CENTER); subtitle.setWrapText(true);
        Label dots = new Label("○   ●"); dots.getStyleClass().add("page-dots");
        login.getStyleClass().add("primary-button"); login.setMaxWidth(Double.MAX_VALUE);
        back.getStyleClass().add("text-button");
        var logo = WelcomeView.logo(260);
        VBox block = new VBox(22, logo, heading, subtitle, dots, login, back);
        block.setAlignment(Pos.CENTER); block.setMaxWidth(500); block.setPadding(new Insets(38));
        block.maxWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.min(root.getWidth() * 0.35, 500), root.widthProperty()));
        HBox layout = new HBox(block); layout.setAlignment(Pos.CENTER_LEFT);
        Runnable resize = () -> {
            double heightScale = Math.min(1, root.getHeight() / 1024.0);
            double widthScale = Math.min(1, root.getWidth() / 1440.0);
            logo.setFitWidth(260 * heightScale);
            block.setSpacing(22 * heightScale);
            block.setPadding(new Insets(38 * heightScale));
            layout.setPadding(new Insets(120 * heightScale, 0, 80 * heightScale, 100 * widthScale));
        };
        root.widthProperty().addListener((observable, oldValue, newValue) -> resize.run());
        root.heightProperty().addListener((observable, oldValue, newValue) -> resize.run());
        resize.run();
        return layout;
    }

    public Parent root() { return root; }
    public void onLogin(Runnable action) { login.setOnAction(e -> action.run()); }
    public void onBack(Runnable action) { back.setOnAction(e -> action.run()); }
}
