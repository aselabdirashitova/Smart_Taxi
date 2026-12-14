package kg.smarttaxi.driver;

import kg.smarttaxi.driver.auth.DriverAuthApiClient;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import kg.smarttaxi.driver.auth.DriverSession;

import java.util.function.Consumer;

public class DriverLoginView {

    private final DriverAuthApiClient auth = new DriverAuthApiClient();
    private final Consumer<DriverAuthApiClient.LoginResponse> onSuccess;

    private TextField phoneField;
    private PasswordField passwordField;
    private Button loginButton;
    private Label messageLabel;

    public DriverLoginView(
            Consumer<DriverAuthApiClient.LoginResponse> onSuccess
    ) {
        this.onSuccess = onSuccess;
    }

    public VBox createView() {
        VBox root = new VBox(22);
        root.getStyleClass().addAll("driver-login", "driver-theme");
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(36));

        Label welcome=DriverUi.text("Каждая поездка\nначинается с вас.","login-headline");
        Label intro=DriverUi.text("Ваш город. Ваш маршрут. Ваша смена.","login-intro");
        VBox story=new VBox(22,DriverUi.brand(),DriverUi.spacer(),DriverUi.text("SMART TAXI · ДЛЯ ВОДИТЕЛЕЙ","eyebrow"),welcome,intro,DriverUi.spacer());
        story.getStyleClass().add("login-story"); story.setMinWidth(0); story.setPrefWidth(450);
        HBox.setHgrow(story,Priority.ALWAYS);
        HBox benefit=new HBox(10,DriverUi.icon("route"),DriverUi.text("Всё для вашей смены — в одном месте","secondary-text"));
        benefit.setAlignment(Pos.CENTER_LEFT); story.getChildren().add(benefit);

        VBox card = new VBox(16);
        card.setPrefWidth(420); card.setMinWidth(340); card.setMaxWidth(460);
        card.getStyleClass().add("login-card");
        card.setAlignment(Pos.CENTER_LEFT);
        StackPane loginIcon=new StackPane(DriverUi.icon("lock")); loginIcon.getStyleClass().add("login-icon");
        Label title=DriverUi.text("С возвращением","login-title");
        Label description=DriverUi.text("Войдите в кабинет и начните свою смену.","secondary-text");
        VBox titleBlock=new VBox(10,loginIcon,title,description);
        titleBlock.setPadding(new Insets(0,0,12,0));

        phoneField = new TextField();
        phoneField.setPromptText("+996 XXX XXX XXX");
        phoneField.setPrefHeight(48);
        phoneField.setStyle(fieldStyle());
        phoneField.setAccessibleText("Номер телефона водителя");
        passwordField = new PasswordField();
        passwordField.setPromptText("Введите пароль");
        passwordField.setPrefHeight(48);
        passwordField.setStyle(fieldStyle());
        passwordField.setAccessibleText("Пароль");
        Label phoneLabel = createLabel("НОМЕР ТЕЛЕФОНА"); phoneLabel.setLabelFor(phoneField);
        Label passwordLabel = createLabel("ПАРОЛЬ"); passwordLabel.setLabelFor(passwordField);
        VBox phoneBlock=new VBox(9,phoneLabel,phoneField);
        VBox passwordBlock=new VBox(9,passwordLabel,passwordField);
        loginButton = new Button("ВОЙТИ В КАБИНЕТ");
        loginButton.getStyleClass().add("primary-button");
        loginButton.setGraphic(DriverUi.icon("arrow"));
        loginButton.setContentDisplay(ContentDisplay.RIGHT); loginButton.setGraphicTextGap(18);
        loginButton.setMaxWidth(Double.MAX_VALUE);
        loginButton.setPrefHeight(50);
        loginButton.setOnAction(event -> login());
        javafx.scene.Node arrow=loginButton.getGraphic();
        ProgressIndicator progress=new ProgressIndicator(); progress.setMaxSize(19,19); progress.setPrefSize(19,19);
        loginButton.disabledProperty().addListener((observable,previous,disabled) -> loginButton.setGraphic(disabled?progress:arrow));
        messageLabel = new Label();
        messageLabel.setWrapText(true); messageLabel.getStyleClass().add("notice-error");
        messageLabel.visibleProperty().bind(messageLabel.textProperty().isNotEmpty());
        messageLabel.managedProperty().bind(messageLabel.visibleProperty());
        HBox safety=new HBox(9,DriverUi.icon("lock"),DriverUi.text("Доступ только для водителей Smart Taxi","login-security"));
        safety.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().addAll(titleBlock,phoneBlock,passwordBlock,loginButton,messageLabel,new Separator(),safety);
        HBox panel=new HBox(50,story,card); panel.setAlignment(Pos.CENTER); panel.setMaxWidth(1020);
        panel.getStyleClass().add("login-panel");
        Label footer=DriverUi.text("Smart Taxi  /  Кабинет водителя","footer-text");
        root.getChildren().addAll(panel,footer);
        // Presentation adapts to narrow windows without changing the form or its handlers.
        root.widthProperty().addListener((observable,previous,width)-> {
            boolean wide=width.doubleValue()>=880;
            story.setVisible(wide); story.setManaged(wide);
            panel.setSpacing(wide?50:0);
        });
        phoneField.setOnAction(event -> passwordField.requestFocus());
        passwordField.setOnAction(event -> login());
        return root;
    }

    private void login() {
        if(loginButton.isDisabled()) return;

        String phone = phoneField.getText().trim();
        String password = passwordField.getText();

        if (phone.isBlank() || password.isBlank()) {
            messageLabel.setText("Введите номер телефона и пароль");
            return;
        }

        loginButton.setDisable(true);
        loginButton.setText("ВХОД...");
        messageLabel.setText("");

        auth.login(phone, password).whenComplete((result, error) ->
                Platform.runLater(() -> {

                    if(phoneField.getScene()==null || phoneField.getScene().getWindow()==null
                            || !phoneField.getScene().getWindow().isShowing()) return;
                    loginButton.setDisable(false);
                    loginButton.setText("ВОЙТИ В КАБИНЕТ");

                    if (error != null) {
                        Throwable cause = error;
                        while (cause.getCause() != null) {
                            cause = cause.getCause();
                        }

                        messageLabel.setText(
                                cause.getMessage() == null
                                        ? "Не удалось выполнить вход"
                                        : cause.getMessage()
                        );
                        return;
                    }

                    DriverSession.start(result.token(),result.id(),result.fullName(),result.phone(),result.role());
                    passwordField.clear();
                    onSuccess.accept(result);
                })
        );
    }

    private Label createLabel(String text) {
        return DriverUi.text(text,"eyebrow");
    }

    private String fieldStyle() {
        return "-fx-background-radius: 10; -fx-border-radius: 10;";
    }
}
