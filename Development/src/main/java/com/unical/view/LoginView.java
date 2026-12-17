package com.unical.view;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** University Email login form, connected to the existing authentication service. */
public final class LoginView {
    private final TextField email = new TextField();
    private final PasswordField password = new PasswordField();
    private final TextField visiblePassword = new TextField();
    private final Button visibility = new Button("◉");
    private final Button login = new Button("Log In");
    private final Label message = new Label();
    private final StackPane root = new StackPane();

    public LoginView() {
        email.getStyleClass().add("phase-input");
        password.getStyleClass().add("phase-input");
        visiblePassword.getStyleClass().add("phase-input");
        email.setPromptText("Enter your university email");
        password.setPromptText("Enter your password");
        visiblePassword.setPromptText("Enter your password");
        visiblePassword.textProperty().bindBidirectional(password.textProperty());
        visiblePassword.setManaged(false); visiblePassword.setVisible(false);
        visibility.getStyleClass().add("visibility-button");
        visibility.setOnAction(e -> togglePassword());
        HBox passwordBox = new HBox(8, password, visiblePassword, visibility);
        passwordBox.setAlignment(Pos.CENTER_LEFT);
        passwordBox.getStyleClass().add("password-row");
        password.setMaxWidth(Double.MAX_VALUE); visiblePassword.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(password, javafx.scene.layout.Priority.ALWAYS);
        HBox.setHgrow(visiblePassword, javafx.scene.layout.Priority.ALWAYS);

        Label welcome = new Label("Welcome Back!"); welcome.getStyleClass().add("login-heading");
        Label subtitle = new Label("Log in to your UniCal account and continue"); subtitle.getStyleClass().add("welcome-subtitle");
        VBox intro = new VBox(14, WelcomeView.logo(175), welcome, subtitle); intro.setMaxWidth(470);
        Label emailLabel = new Label("University Email"); emailLabel.getStyleClass().add("field-label");
        Label passwordLabel = new Label("Password"); passwordLabel.getStyleClass().add("field-label");
        login.getStyleClass().add("primary-button"); login.setMaxWidth(Double.MAX_VALUE); login.setDefaultButton(true);
        message.getStyleClass().add("form-message"); message.setWrapText(true);
        VBox form = new VBox(18, emailLabel, email, passwordLabel, passwordBox, login);
        VBox card = new VBox(16, form, message);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("form-card"); card.setPadding(new Insets(40)); card.setMaxWidth(680); card.setMinHeight(560);
        HBox content = new HBox(70, intro, card);
        content.setAlignment(Pos.CENTER); content.setPadding(new Insets(70, 70, 100, 120));
        HBox.setHgrow(card, javafx.scene.layout.Priority.ALWAYS);
        root.getChildren().addAll(new Phase1Backdrop(), content);
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.setMinSize(900, 680);
    }

    private void togglePassword() {
        boolean reveal = password.isVisible();
        password.setVisible(!reveal); password.setManaged(!reveal);
        visiblePassword.setVisible(reveal); visiblePassword.setManaged(reveal);
        visibility.setText(reveal ? "◉" : "◎");
        (reveal ? visiblePassword : password).requestFocus();
    }

    public Parent root() { return root; }
    public String email() { return email.getText(); }
    /** Clears the password control immediately; caller and service both wipe the returned array. */
    public char[] takePassword() {
        char[] value = password.getText().toCharArray();
        password.clear();
        return value;
    }
    public void onLogin(Runnable action) { login.setOnAction(e -> action.run()); }
    public void setBusy(boolean busy) {
        login.setDisable(busy); email.setDisable(busy); password.setDisable(busy);
        visiblePassword.setDisable(busy); visibility.setDisable(busy);
    }
    public void setMessage(String value) { message.setText(value == null ? "" : value); }
}
