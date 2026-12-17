package com.unical.view;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** Figma Welcome screen; navigation is supplied by LoginController. */
public final class WelcomeView {
    private final StackPane root = new StackPane();
    private final Button getStarted = new Button("Get Started   →");

    public WelcomeView() {
        root.getChildren().addAll(new Phase1Backdrop(), illustration(root), content());
        root.getStylesheets().add(stylesheet());
        root.setMinSize(0, 0);
    }

    private Parent content() {
        ImageView logo = logo(330);
        Text welcome = new Text("Welcome to "); welcome.getStyleClass().add("welcome-title");
        welcome.setFill(javafx.scene.paint.Color.web("#072d79"));
        Text brand = new Text("UniCal"); brand.getStyleClass().add("welcome-brand");
        TextFlow title = new TextFlow(welcome, brand); title.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        Label subtitle = new Label("University Scheduling & Resource\nManagement");
        subtitle.getStyleClass().add("welcome-subtitle"); subtitle.setAlignment(Pos.CENTER);
        Label dots = new Label("●   ○"); dots.getStyleClass().add("page-dots");
        getStarted.getStyleClass().add("primary-button"); getStarted.setMaxWidth(Double.MAX_VALUE);
        Label footer = new Label("Developed for FCI"); footer.getStyleClass().add("welcome-subtitle");
        VBox block = new VBox(17, logo, title, subtitle, dots, getStarted, footer);
        block.setAlignment(Pos.CENTER); block.setMaxWidth(500); block.setPadding(new Insets(38));
        block.maxWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.min(root.getWidth() * 0.35, 500), root.widthProperty()));
        HBox layout = new HBox(block); layout.setAlignment(Pos.CENTER_LEFT);
        Runnable resize = () -> {
            double heightScale = Math.min(1, root.getHeight() / 1024.0);
            double widthScale = Math.min(1, root.getWidth() / 1440.0);
            logo.setFitWidth(330 * heightScale);
            block.setSpacing(17 * heightScale);
            block.setPadding(new Insets(38 * heightScale));
            layout.setPadding(new Insets(24 * heightScale, 0, 50 * heightScale, 100 * widthScale));
        };
        root.widthProperty().addListener((observable, oldValue, newValue) -> resize.run());
        root.heightProperty().addListener((observable, oldValue, newValue) -> resize.run());
        resize.run();
        return layout;
    }

    public Parent root() { return root; }
    public void onGetStarted(Runnable action) { getStarted.setOnAction(e -> action.run()); }

    public static ImageView logo(double width) {
        var url = WelcomeView.class.getResource("/com/unical/assets/unical-logo-transparent.png");
        ImageView view = new ImageView(new Image(url.toExternalForm()));
        view.setFitWidth(width); view.setPreserveRatio(true); view.setSmooth(true);
        return view;
    }

    static ImageView illustration(StackPane host) {
        var url = WelcomeView.class.getResource("/com/unical/assets/unical-welcome-illustration.png");
        ImageView view = new ImageView(new Image(url.toExternalForm()));
        view.fitWidthProperty().bind(host.widthProperty());
        view.fitHeightProperty().bind(host.heightProperty());
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setMouseTransparent(true);
        StackPane.setAlignment(view, Pos.BOTTOM_CENTER);
        return view;
    }

    public static String stylesheet() {
        return WelcomeView.class.getResource("/com/unical/phase1.css").toExternalForm();
    }
}
