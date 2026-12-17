package com.unical.view;

import com.unical.model.UserRole;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.text.TextAlignment;

/** Admin-only account form; it is reachable from User Management, never public navigation. */
public final class CreateUserView {
    private final TextField username = new TextField();
    private final TextField fullName = new TextField();
    private final TextField email = new TextField();
    private final TextField phone = new TextField();
    private final PasswordField password = new PasswordField();
    private final ComboBox<UserRole> role = new ComboBox<>();
    private final Label message = new Label();
    private final Button create = new Button("Create User");
    private final Button cancel = new Button("←");
    private final StackPane root = new StackPane();

    public CreateUserView() {
        username.setPromptText("Choose a username");
        fullName.setPromptText("Enter the user's full name");
        email.setPromptText("Enter the university email");
        phone.setPromptText("Optional phone number");
        password.setPromptText("Set an initial password");
        role.getItems().setAll(UserRole.DOCTOR, UserRole.LAB_SUPERVISOR, UserRole.STUDENT);
        role.getSelectionModel().selectFirst();

        GridPane fields = new GridPane(); fields.setHgap(16); fields.setVgap(14);
        fields.add(field("Full Name", fullName), 0, 0, 2, 1);
        fields.add(field("University Email", email), 0, 1, 2, 1);
        fields.add(field("Username", username), 0, 2, 2, 1);
        fields.add(field("Role", role), 0, 3);
        fields.add(field("Phone (optional)", phone), 1, 3);
        fields.add(field("Initial Password", password), 0, 4, 2, 1);
        fields.getStyleClass().add("create-user-fields");

        create.getStyleClass().add("primary-button");
        create.setPrefWidth(320); create.setMaxWidth(320);
        cancel.getStyleClass().add("create-user-back");
        cancel.setAccessibleText("Back to User Management");
        message.getStyleClass().add("form-message"); message.setWrapText(true);
        HBox actions = new HBox(create); actions.setAlignment(Pos.CENTER);
        VBox card = new VBox(18, fields, message, actions);
        card.getStyleClass().add("form-card"); card.setPadding(new Insets(38)); card.setMaxWidth(700);

        Label heading = new Label("Create Account"); heading.getStyleClass().add("login-heading");
        Label subtitle = new Label("Create a university account for an authorized user.");
        subtitle.getStyleClass().add("welcome-subtitle"); subtitle.setWrapText(true);
        subtitle.setTextAlignment(TextAlignment.CENTER);
        VBox intro = new VBox(12, WelcomeView.logo(175), heading, subtitle);
        intro.setAlignment(Pos.CENTER); intro.setMaxWidth(700);
        VBox content = new VBox(24, intro, card); content.setAlignment(Pos.CENTER);
        content.setPadding(new Insets(56, 24, 48, 24)); content.setMaxWidth(760);
        StackPane contentFrame = new StackPane(content); contentFrame.setAlignment(Pos.CENTER);
        ScrollPane scroll = new ScrollPane(contentFrame);
        scroll.setFitToWidth(true); scroll.setFitToHeight(true); scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("create-user-scroll");
        StackPane.setAlignment(cancel, Pos.TOP_LEFT);
        StackPane.setMargin(cancel, new Insets(22, 0, 0, 26));
        root.getChildren().addAll(new Phase1Backdrop(), scroll, cancel);
        root.getStylesheets().add(WelcomeView.stylesheet()); root.setMinSize(900, 680);
    }

    private static VBox field(String label, javafx.scene.Node control) {
        Label caption = new Label(label); caption.getStyleClass().add("field-label");
        control.getStyleClass().add("phase-input");
        if (control instanceof TextField text) text.setMaxWidth(Double.MAX_VALUE);
        if (control instanceof ComboBox<?> combo) combo.setMaxWidth(Double.MAX_VALUE);
        VBox box = new VBox(7, caption, control); box.getStyleClass().add("field-group");
        GridPane.setHgrow(box, javafx.scene.layout.Priority.ALWAYS);
        return box;
    }

    public Parent root() { return root; }
    public Form form() {
        return new Form(role.getValue(), username.getText(), fullName.getText(), email.getText(), phone.getText(),
                password.getText().toCharArray());
    }
    public void onCreate(Consumer<Form> action) { create.setOnAction(e -> action.accept(form())); }
    public void onCancel(Runnable action) { cancel.setOnAction(e -> action.run()); }
    public void setBusy(boolean busy) {
        username.setDisable(busy); fullName.setDisable(busy); email.setDisable(busy); phone.setDisable(busy);
        password.setDisable(busy); role.setDisable(busy); create.setDisable(busy); cancel.setDisable(busy);
    }
    public void setMessage(String value, boolean error) {
        message.setText(value == null ? "" : value);
        message.getStyleClass().removeAll("success-message", "error-message");
        message.getStyleClass().add(error ? "error-message" : "success-message");
    }
    public void clearPassword() { password.clear(); }
    public record Form(UserRole role, String username, String fullName, String email, String phone, char[] password) { }
}
