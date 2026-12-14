package kg.smarttaxi.admin.auth;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;

public class AdminLoginView extends BorderPane {

    private final AdminAuthApiClient apiClient = new AdminAuthApiClient();
    private final Runnable onSuccess;

    public AdminLoginView(Runnable onSuccess) {
        this.onSuccess = onSuccess;

        setId("loginRoot");

        VBox card = new VBox(16);
        card.setMaxWidth(390);
        card.setPadding(new Insets(38));
        card.setAlignment(Pos.CENTER);
        card.setId("loginCard");

        Label logo = new Label("SMART TAXI");
        logo.getStyleClass().add("admin-login-logo");

        Label title = new Label("Панель администратора");
        title.getStyleClass().add("admin-login-title");

        Label description = new Label("Войдите в свою учётную запись");
        description.getStyleClass().add("admin-login-copy");

        TextField phoneField = new TextField();
        phoneField.setPromptText("Номер телефона");
        phoneField.setPrefHeight(44);

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Пароль");
        passwordField.setPrefHeight(44);

        Label message = new Label();
        message.setWrapText(true);
        message.getStyleClass().add("admin-login-error");

        Button loginButton = new Button("Войти");
        loginButton.setMaxWidth(Double.MAX_VALUE);
        loginButton.setPrefHeight(46);
        loginButton.getStyleClass().add("admin-login-button");

        loginButton.setOnAction(event -> {
            String phone = phoneField.getText().trim();
            String password = passwordField.getText();

            if (phone.isBlank() || password.isBlank()) {
                message.setText("Введите телефон и пароль");
                return;
            }

            loginButton.setDisable(true);
            loginButton.setText("Выполняется вход...");
            message.setText("");

            Thread thread = new Thread(() -> {
                try {
                    apiClient.login(phone, password);

                    Platform.runLater(onSuccess);

                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        message.setText(
                                ex.getMessage() == null
                                        ? "Не удалось выполнить вход"
                                        : ex.getMessage()
                        );

                        loginButton.setDisable(false);
                        loginButton.setText("Войти");
                    });
                }
            });

            thread.setDaemon(true);
            thread.start();
        });

        passwordField.setOnAction(event -> loginButton.fire());

        card.getChildren().addAll(
                logo,
                title,
                description,
                new Separator(),
                phoneField,
                passwordField,
                loginButton,
                message
        );

        setCenter(card);
        BorderPane.setAlignment(card, Pos.CENTER);
    }
}
