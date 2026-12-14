package kg.smarttaxi.client;

import com.fasterxml.jackson.databind.JsonNode;
import kg.smarttaxi.client.api.ApiSupport;
import kg.smarttaxi.client.api.GeocodingApiClient;
import kg.smarttaxi.client.api.OrderApiClient;
import kg.smarttaxi.map.TaxiMapCanvas;
import kg.smarttaxi.client.routing.RoutingApiClient;
import kg.smarttaxi.common.driver.Driver;
import kg.smarttaxi.common.geo.AddressCatalogEntry;
import kg.smarttaxi.common.order.OrderStatus;
import kg.smarttaxi.common.order.OrderTracking;
import kg.smarttaxi.common.order.OrderHistoryItem;
import kg.smarttaxi.common.order.TaxiOrder;
import kg.smarttaxi.client.api.TariffApiClient;
import kg.smarttaxi.common.tariff.TariffDto;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import kg.smarttaxi.client.auth.AuthApiClient;
import kg.smarttaxi.client.auth.ClientSession;
import javafx.scene.control.PasswordField;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Orientation;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ListView;

import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import javafx.stage.Stage;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import java.util.List;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javafx.animation.PauseTransition;
import java.time.Duration;

public class SmartTaxiClient extends Application {

    private static final Locale RU = Locale.forLanguageTag("ru");

    private Stage primaryStage;

    private final OrderApiClient orderApiClient =
            new OrderApiClient();

    private final AuthApiClient authApiClient = new AuthApiClient();

    private final RoutingApiClient routingApiClient =
            new RoutingApiClient();


    private final TariffApiClient tariffApiClient = new TariffApiClient();
    private final GeocodingApiClient geocodingApiClient = new GeocodingApiClient();
    private ComboBox<TariffDto> tariffComboBox;
    private boolean tariffsLoading = true;

    private Label serverStatusLabel;
    private Label orderStatusLabel;

    private TextField pickupField;
    private TextField destinationField;
	// Координаты точек хранятся отдельно от отображаемых адресов
private Double pickupLatitude;
private Double pickupLongitude;
private Double destinationLatitude;
private Double destinationLongitude;
private String pickupAddress;
private String destinationAddress;
private boolean pickupAddressLoading;
private boolean destinationAddressLoading;
private boolean suppressAddressSearch;
private PauseTransition pickupSearchDelay;
private PauseTransition destinationSearchDelay;


    private Button orderButton;
    private Button routeButton;
    private Button cancelButton;

    private TaxiMapCanvas taxiMapCanvas;
private VBox tripSummaryCard;

    private Timeline statusTimeline;

    // Дорожный граф на сервере готов к построению маршрутов
    private boolean graphReady;
    private boolean routeInProgress;

    // Текущий заказ с назначенным водителем (null, если заказа нет)
    private Long activeOrderId;
    private OrderStatus activeStatus;
    private boolean orderInProgress;

    // Опрос состояния активного заказа раз в секунду
    private Timeline orderTimeline;
    private boolean orderPollInFlight;
    private boolean trackingUnavailable;
    private boolean driverRefreshInFlight;
    private long lastDriverRefreshAt;

    // Нарисован ли сейчас оранжевый пунктир водителя на карте
    private boolean driverRouteShown;
    private boolean liveRouteRequestInFlight;
    private long liveRouteRequestedAt;
    private Long liveRouteOrderId;
    private OrderStatus liveRouteStatus;
    private double liveRouteOriginLat=Double.NaN, liveRouteOriginLon=Double.NaN;


    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        showLoginScreen();
    }

    @Override
    public void stop() {
        if (statusTimeline != null) {
            statusTimeline.stop();
        }

        if (orderTimeline != null) {
            orderTimeline.stop();
        }
        if (taxiMapCanvas != null) taxiMapCanvas.dispose();
    }

    private void showLoginScreen() {

        Label title = new Label("Smart Taxi");
        title.getStyleClass().add("auth-title");
        title.setStyle("-fx-text-fill: #FFFFFF;");

        Label subtitle = new Label("Войдите в свой аккаунт");

        TextField phoneField = new TextField();
        phoneField.setPromptText("Номер телефона");
        phoneField.setPrefHeight(44);

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Пароль");
        passwordField.setPrefHeight(44);

        Label messageLabel = new Label();
        messageLabel.setWrapText(true);
        messageLabel.setStyle("-fx-text-fill: #ED9D9F;");

        Button loginButton = new Button("Войти");
        loginButton.setMaxWidth(Double.MAX_VALUE);
        loginButton.setPrefHeight(46);
        loginButton.getStyleClass().add("primary-button");

        loginButton.setOnAction(event -> {
            String phone = phoneField.getText().trim();
            String password = passwordField.getText();

            if (phone.isEmpty() || password.isEmpty()) {
                messageLabel.setText("Введите номер телефона и пароль.");
                return;
            }

            loginButton.setDisable(true);
            messageLabel.setText("Выполняется вход...");

            authApiClient.login(phone, password)
                    .thenAccept(response -> Platform.runLater(() -> {
                        if (!"PASSENGER".equalsIgnoreCase(response.role())) {
                            ClientSession.clear();
                            loginButton.setDisable(false);
                            messageLabel.setText(
                                    "Это приложение предназначено для пассажиров."
                            );
                            return;
                        }

                        showMainScreen(primaryStage);
                    }))
                    .exceptionally(error -> {
                        Platform.runLater(() -> {
                            loginButton.setDisable(false);
                            messageLabel.setText(
                                    ApiSupport.userMessage(error)
                            );
                        });
                        return null;
                    });
        });
        Button registerButton = new Button("Создать аккаунт");
        registerButton.setMaxWidth(Double.MAX_VALUE);
        registerButton.setPrefHeight(42);
        registerButton.getStyleClass().add("quiet-button");

        registerButton.setOnAction(event -> showRegisterScreen());
        VBox card = new VBox(
                16,
                title,
                subtitle,
                phoneField,
                passwordField,
                loginButton,
                registerButton,
                messageLabel
        );

        card.setMaxWidth(420);
        card.setPadding(new Insets(32));
        card.getStyleClass().add("auth-card");

        card.setAlignment(Pos.CENTER_LEFT);

        messageLabel.getStyleClass().add("auth-message");
        messageLabel.managedProperty().bind(messageLabel.textProperty().isNotEmpty());
        loginPresentation(card);
        javafx.scene.Parent root = createAuthShell(card, false);
        Scene scene = themedScene(root, 1280, 800);

        primaryStage.setTitle("SmartTaxi — Вход");
        primaryStage.setMinWidth(640);
        primaryStage.setMinHeight(620);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    private void showRegisterScreen() {

        Label title = new Label("Создание аккаунта");
        title.getStyleClass().add("auth-title");
        title.setStyle("-fx-text-fill: #FFFFFF;");

        Label subtitle = new Label("Зарегистрируйтесь как пассажир");

        TextField fullNameField = new TextField();
        fullNameField.setPromptText("ФИО");
        fullNameField.setPrefHeight(44);

        TextField phoneField = new TextField();
        phoneField.setPromptText("Номер телефона, например +996700123456");
        phoneField.setPrefHeight(44);

        TextField emailField = new TextField();
        emailField.setPromptText("Email (необязательно)");
        emailField.setPrefHeight(44);

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Пароль (минимум 8 символов)");
        passwordField.setPrefHeight(44);

        PasswordField confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Повторите пароль");
        confirmPasswordField.setPrefHeight(44);

        Label messageLabel = new Label();
        messageLabel.setWrapText(true);
        messageLabel.setStyle("-fx-text-fill: #ED9D9F;");

        Button registerButton = new Button("Зарегистрироваться");
        registerButton.setMaxWidth(Double.MAX_VALUE);
        registerButton.setPrefHeight(46);
        registerButton.getStyleClass().add("primary-button");

        Button backButton = new Button("Назад ко входу");
        backButton.setMaxWidth(Double.MAX_VALUE);
        backButton.setPrefHeight(42);
        backButton.getStyleClass().add("quiet-button");

        backButton.setOnAction(event -> showLoginScreen());

        registerButton.setOnAction(event -> {
            String fullName = fullNameField.getText().trim();
            String phone = phoneField.getText().trim();
            String email = emailField.getText().trim();
            String password = passwordField.getText();
            String confirmPassword = confirmPasswordField.getText();

            if (fullName.isEmpty() || phone.isEmpty() || password.isEmpty()) {
                messageLabel.setText("Заполните ФИО, телефон и пароль.");
                return;
            }

            if (!phone.matches("^\\+?[0-9]{9,15}$")) {
                messageLabel.setText(
                        "Введите телефон без пробелов, например +996700123456."
                );
                return;
            }

            if (password.length() < 8) {
                messageLabel.setText("Пароль должен содержать минимум 8 символов.");
                return;
            }

            if (!password.equals(confirmPassword)) {
                messageLabel.setText("Пароли не совпадают.");
                return;
            }

            registerButton.setDisable(true);
            messageLabel.setStyle("-fx-text-fill: #A8B5C8;");
            messageLabel.setText("Создаём аккаунт...");

            authApiClient.register(fullName, phone, email, password)
                    .thenAccept(result -> Platform.runLater(() -> {
                        messageLabel.setStyle("-fx-text-fill: #64D9A0;");
                        messageLabel.setText(
                                result + ". Теперь можете войти в аккаунт."
                        );
                        registerButton.setDisable(true);
                    }))
                    .exceptionally(error -> {
                        Platform.runLater(() -> {
                            registerButton.setDisable(false);
                            messageLabel.setStyle("-fx-text-fill: #ED9D9F;");
                            messageLabel.setText(
                                    ApiSupport.userMessage(error)
                            );
                        });
                        return null;
                    });
        });

        VBox card = new VBox(
                14,
                title,
                subtitle,
                fullNameField,
                phoneField,
                emailField,
                passwordField,
                confirmPasswordField,
                registerButton,
                backButton,
                messageLabel
        );

        card.setMaxWidth(460);
        card.setPadding(new Insets(30));
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("auth-card");

        messageLabel.getStyleClass().add("auth-message");
        messageLabel.managedProperty().bind(messageLabel.textProperty().isNotEmpty());
        loginPresentation(card);
        javafx.scene.Parent root = createAuthShell(card, true);
        Scene scene = themedScene(root, 1280, 850);

        primaryStage.setTitle("Smart Taxi — Регистрация");
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    private void showMainScreen(Stage stage) {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("passenger-root");
        root.setTop(createTopBar());
        VBox orderPanel = createOrderPanel();
        StackPane mapPanel = createMapPanel();
        Label mapTitle = ClientUi.text("Город. Маршрут. Ваша поездка.", "page-title");
        HBox mapHeading = new HBox(12, ClientUi.icon("route"), mapTitle,
                ClientUi.spacer(), ClientUi.text("БИШКЕК", "map-city"));
        mapHeading.setAlignment(Pos.CENTER_LEFT);
        Label help = ClientUi.text("A — место подачи   ·   B — назначение     /     Перетаскивайте карту · Масштаб — прокруткой · © OpenStreetMap contributors", "map-help");
        VBox mapCard = new VBox(16, mapHeading, mapPanel, help);
        mapCard.getStyleClass().add("passenger-map-card");
        VBox.setVgrow(mapPanel, Priority.ALWAYS);
        mapCard.setMinWidth(0);
        orderPanel.setMinWidth(330);
        orderPanel.setPrefWidth(370);
        SplitPane workspace = new SplitPane(mapCard, orderPanel);
        workspace.setOrientation(Orientation.HORIZONTAL);
        workspace.setDividerPositions(0.70);
        workspace.getStyleClass().add("passenger-workspace");
        root.setCenter(workspace);
        Scene scene = themedScene(root, 1440, 900);
        scene.widthProperty().addListener((o, before, width) ->
                root.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("compact"), width.doubleValue() < 1200));
        stage.setTitle("Smart Taxi — Пассажир");
        stage.setMinWidth(960);
        stage.setMinHeight(700);
        stage.setScene(scene);
        stage.show();
        loadTariffs();
        updateRouteButton();
        updateOrderButtons();
        startServerPolling();
        startOrderPolling();
    }

    private HBox createTopBar() {
        serverStatusLabel = ClientUi.text("Проверка сервера…", "connection-status");
        serverStatusLabel.setMaxWidth(300);
        serverStatusLabel.textProperty().addListener((o, old, value) -> {
            boolean ok = value != null && value.contains("Сервер подключён");
            serverStatusLabel.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("positive"), ok);
        });
        Button historyButton = new Button("Мои поездки", ClientUi.icon("route"));
        historyButton.getStyleClass().add("secondary-button");
        historyButton.setOnAction(event -> showOrderHistory());
        String fullName = java.util.Objects.toString(ClientSession.getFullName(), "Пассажир");
        String phone = java.util.Objects.toString(ClientSession.getPhone(), "");
        Label initials = ClientUi.text(fullName.isBlank() ? "П" : fullName.substring(0, 1).toUpperCase(RU), "avatar");
        StackPane avatar = new StackPane(initials);
        avatar.getStyleClass().add("passenger-avatar");
        VBox profile = new VBox(4, ClientUi.text(fullName, "profile-label"), ClientUi.text(phone, "secondary-text"));
        profile.setMaxWidth(220);
        HBox topBar = new HBox(22, ClientUi.brand(), ClientUi.spacer(), serverStatusLabel, historyButton, avatar, profile);
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.getStyleClass().add("passenger-topbar");
        return topBar;
    }


    private void showOrderHistory() {
        orderApiClient.getHistory()
                .thenAccept(history -> Platform.runLater(() -> {
                    VBox cards = new VBox(12);
                    cards.setPadding(new Insets(12));
                    cards.setFillWidth(true);
                    cards.setMaxWidth(Double.MAX_VALUE);
                    cards.setStyle("-fx-background-color: #101C32;");

                    if (history.isEmpty()) {
                        Label empty = new Label("Пока нет поездок. Закажите первое такси!");
                        empty.setStyle("-fx-font-size: 15px; -fx-text-fill: #A8B5C8; -fx-padding: 30px;");
                        cards.getChildren().add(empty);
                    } else {
                        DateTimeFormatter formatter =
                                DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm");

                        for (OrderHistoryItem item : history) {
                            VBox card = new VBox(12);
                            card.setPadding(new Insets(16));
                            card.setMaxWidth(Double.MAX_VALUE);
                            card.setMinWidth(0);
                            card.setStyle("""
                                    -fx-background-color: #1B2B46;
                                    -fx-background-radius: 14px;
                                    -fx-border-radius: 14px;
                                    -fx-border-color: #2A3D58;
                                    """);

                            Label orderNumber = new Label("Заказ №" + item.id());
                            orderNumber.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #FFFFFF;");

                            Label status = new Label(historyStatus(item.status()));
                            String statusColor = "COMPLETED".equals(item.status())
                                    ? "#64D9A0"
                                    : "CANCELLED".equals(item.status())
                                    ? "#ED9D9F" : "#A8C6E5";
                            String statusBg = "COMPLETED".equals(item.status())
                                    ? "#163D35"
                                    : "CANCELLED".equals(item.status())
                                    ? "#432D3C" : "#233650";
                            status.setStyle(
                                    "-fx-text-fill: " + statusColor + ";" +
                                    "-fx-background-color: " + statusBg + ";" +
                                    "-fx-background-radius: 20px;" +
                                    "-fx-padding: 6px 11px;" +
                                    "-fx-font-size: 11px;" +
                                    "-fx-font-weight: bold;"
                            );

                            HBox heading = new HBox(10, orderNumber, status);
                            heading.setAlignment(Pos.CENTER_LEFT);

                            Label date = new Label(item.createdAt() == null
                                    ? "Дата не указана"
                                    : item.createdAt().format(formatter));
                            date.setStyle("-fx-text-fill: #A8B5C8; -fx-font-size: 12px;");

                            Label pickup = new Label("●  " + item.pickupAddress());
                            pickup.setWrapText(true);
                            pickup.setStyle("-fx-text-fill: #D8E3F1; -fx-font-size: 13px;");

                            Label destination = new Label("●  " + item.destinationAddress());
                            destination.setWrapText(true);
                            destination.setStyle("-fx-text-fill: #D8E3F1; -fx-font-size: 13px;");

                            VBox route = new VBox(9, pickup, destination);
                            route.setPadding(new Insets(8, 0, 8, 0));

                            javafx.scene.shape.Rectangle separator =
                                    new javafx.scene.shape.Rectangle(0, 1, javafx.scene.paint.Color.web("#2A3D58"));
                            separator.widthProperty().bind(card.widthProperty().subtract(36));

                            String distance = item.distanceKm() == null
                                    ? "—"
                                    : String.format(RU, "%.2f км", item.distanceKm());

                            String fare = item.estimatedFare() == null
                                    ? "—"
                                    : String.format(RU, "%.0f сом", item.estimatedFare());

                            Label distanceLabel = new Label("Расстояние\n" + distance);
                            distanceLabel.setStyle("-fx-text-fill: #A8B5C8; -fx-font-size: 12px;");

                            Label fareLabel = new Label("Стоимость\n" + fare);
                            fareLabel.setStyle("-fx-text-fill: #64D9A0; -fx-font-size: 15px; -fx-font-weight: bold;");

                            HBox details = new HBox(35, distanceLabel, fareLabel);
                            details.setAlignment(Pos.CENTER_LEFT);

                            card.getChildren().addAll(heading, date, route, separator, details);
                            cards.getChildren().add(card);
                        }
                    }

                    Label title = new Label("Ваши поездки");
                    title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #FFFFFF;");

                    Label count = new Label("Всего заказов: " + history.size());
                    count.setStyle("-fx-text-fill: #A8B5C8; -fx-font-size: 12px;");

                    VBox content = new VBox(8, title, count, cards);
                    content.setPadding(new Insets(10));
                    content.setStyle("-fx-background-color: #101C32;");

                    ScrollPane scroll = new ScrollPane(content);
                    scroll.setFitToWidth(true);
                    scroll.setPrefViewportWidth(580);
                    scroll.setPrefViewportHeight(490);
                    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
                    scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
                    scroll.setStyle("-fx-background: #101C32; -fx-background-color: #101C32; -fx-border-color: transparent;");

                    javafx.scene.control.Alert alert =
                            new javafx.scene.control.Alert(
                                    javafx.scene.control.Alert.AlertType.INFORMATION
                            );
                    alert.setTitle("Smart Taxi — Мои поездки");
                    alert.setHeaderText(null);
                    alert.setGraphic(null);
                    alert.getDialogPane().setContent(scroll);
                    alert.getDialogPane().setPrefSize(650, 610);
                    alert.getDialogPane().setStyle("-fx-background-color: #101C32;");
                    styleDialog(alert);
                    alert.show();
                }))
                .exceptionally(error -> {
                    Platform.runLater(() -> {
                        javafx.scene.control.Alert alert =
                                new javafx.scene.control.Alert(
                                        javafx.scene.control.Alert.AlertType.ERROR
                                );
                        alert.setTitle("Ошибка");
                        alert.setHeaderText("Не удалось загрузить историю поездок");
                        alert.setContentText(error.getMessage());
                        styleDialog(alert);
                        alert.showAndWait();
                    });
                    return null;
                });
    }

    private String historyStatus(String status) {
        if (status == null) return "Неизвестен";
        return switch (status) {
            case "CREATED" -> "Создан";
            case "SEARCHING" -> "Поиск водителя";
            case "DRIVER_ASSIGNED" -> "Водитель назначен";
            case "ACCEPTED" -> "Водитель принял заказ";
            case "ARRIVED" -> "Водитель прибыл";
            case "IN_PROGRESS" -> "В поездке";
            case "COMPLETED" -> "Завершён";
            case "CANCELLED" -> "Отменён";
            case "NO_DRIVER_FOUND" -> "Водитель не найден";
            default -> status;
        };
    }

    private VBox createOrderPanel() {
        Label panelTitle = ClientUi.text("Куда отправимся?", "booking-title");
        Label panelSubtitle = ClientUi.text("Ваш город. Ваш маршрут.", "secondary-text");
        Label mapHint = ClientUi.text("Найдите адрес в каталоге или выберите точку на карте. Координаты будут назначены автоматически.", "map-selection-hint");
        pickupField = new TextField();
        pickupField.setPromptText("Введите улицу, дом или объект");
        destinationField = new TextField();
        destinationField.setPromptText("Введите улицу, дом или объект");
        ListView<AddressCatalogEntry> pickupSuggestions = createAddressSuggestions(pickupField, true);
        ListView<AddressCatalogEntry> destinationSuggestions = createAddressSuggestions(destinationField, false);
        pickupSearchDelay = configureAddressSearch(pickupField, pickupSuggestions, true);
        destinationSearchDelay = configureAddressSearch(destinationField, destinationSuggestions, false);
        Button refinePickup = new Button("Уточнить подачу на карте");
        refinePickup.getStyleClass().add("secondary-button");
        refinePickup.setOnAction(e -> {
            taxiMapCanvas.selectNextPoint(true);
            orderStatusLabel.setText("Щёлкните по карте, чтобы уточнить точку подачи.");
        });
        Button refineDestination = new Button("Уточнить назначение на карте");
        refineDestination.getStyleClass().add("secondary-button");
        refineDestination.setOnAction(e -> {
            taxiMapCanvas.selectNextPoint(false);
            orderStatusLabel.setText("Щёлкните по карте, чтобы уточнить точку назначения.");
        });
        VBox pickup = new VBox(8, ClientUi.text("A  ·  ОТКУДА", "eyebrow"), pickupField,
                pickupSuggestions, refinePickup);
        VBox destination = new VBox(8, ClientUi.text("B  ·  КУДА", "eyebrow"), destinationField,
                destinationSuggestions, refineDestination);
        tariffComboBox = new ComboBox<>();
        tariffComboBox.setMaxWidth(Double.MAX_VALUE);
        tariffComboBox.setPromptText("Загрузка тарифов…");
        VBox tariff = new VBox(10, ClientUi.text("КЛАСС ПОЕЗДКИ", "eyebrow"), tariffComboBox);
        tariff.getStyleClass().add("tariff-card");
        routeButton = new Button("Построить маршрут", ClientUi.icon("route"));
        routeButton.getStyleClass().add("secondary-button");
        routeButton.setMaxWidth(Double.MAX_VALUE);
        routeButton.setOnAction(event -> createRoute());
        orderButton = new Button("Заказать такси", ClientUi.icon("arrow"));
        orderButton.getStyleClass().add("primary-button");
        orderButton.setMaxWidth(Double.MAX_VALUE);
        orderButton.setOnAction(event -> createOrder());
        cancelButton = new Button("Отменить заказ");
        cancelButton.getStyleClass().add("danger-button");
        cancelButton.setMaxWidth(Double.MAX_VALUE);
        cancelButton.setOnAction(event -> cancelOrder());
        orderStatusLabel = ClientUi.text("Выберите точки на карте.", "trip-status-copy");
        orderStatusLabel.setMaxWidth(Double.MAX_VALUE);
        Label stage = ClientUi.text("ПЛАНИРОВАНИЕ ПОЕЗДКИ", "order-badge");
        javafx.scene.control.ProgressIndicator progress = new javafx.scene.control.ProgressIndicator();
        progress.setMaxSize(20, 20);
        progress.setVisible(false);
        progress.managedProperty().bind(progress.visibleProperty());
        HBox statusHeading = new HBox(10, ClientUi.icon("car"), stage, ClientUi.spacer(), progress);
        statusHeading.setAlignment(Pos.CENTER_LEFT);
        VBox statusCard = new VBox(16, statusHeading, orderStatusLabel);
        statusCard.getStyleClass().add("trip-status-card");
        VBox routeForm = new VBox(16, mapHint, pickup, destination, tariff, routeButton);
        javafx.scene.control.TitledPane routeDetails = new javafx.scene.control.TitledPane("Маршрут и тариф", routeForm);
        routeDetails.getStyleClass().add("route-details");
        routeDetails.setAnimated(true);
        routeDetails.setExpanded(true);
        orderStatusLabel.textProperty().addListener((o, before, value) -> {
            String text = value == null ? "" : value;
            String caption = text.contains("Ищем") ? "ПОИСК ВОДИТЕЛЯ"
                    : text.contains("завершена") ? "ПОЕЗДКА ЗАВЕРШЕНА"
                    : text.contains("Вы в пути") ? "В ПУТИ"
                    : text.contains("на месте") ? "ВОДИТЕЛЬ ПРИБЫЛ"
                    : text.contains("Водитель:") || text.contains("едет к вам") ? "ВОДИТЕЛЬ НАЗНАЧЕН"
                    : "ВАША ПОЕЗДКА";
            boolean stageChanged = !caption.equals(stage.getText());
            stage.setText(caption);
            if (stageChanged && (caption.equals("ПОИСК ВОДИТЕЛЯ") || caption.equals("ВОДИТЕЛЬ НАЗНАЧЕН")
                    || caption.equals("ВОДИТЕЛЬ ПРИБЫЛ") || caption.equals("В ПУТИ"))) {
                routeDetails.setExpanded(false);
            }
            progress.setVisible(text.contains("Ищем") || text.contains("Строим"));
            statusCard.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("error"),
                    text.contains("Не удалось") || text.contains("Ошибка") || text.contains("нет."));
        });
        VBox details = new VBox(18, statusCard, routeDetails);
        ScrollPane detailScroll = new ScrollPane(details);
        detailScroll.setFitToWidth(true);
        detailScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        detailScroll.setMinHeight(0);
        VBox.setVgrow(detailScroll, Priority.ALWAYS);
        VBox panel = new VBox(14, panelTitle, panelSubtitle, detailScroll, orderButton, cancelButton);
        panel.getStyleClass().add("booking-panel");
        panel.setMinWidth(0);
        panel.setMaxWidth(Double.MAX_VALUE);
        return panel;
    }

    private ListView<AddressCatalogEntry> createAddressSuggestions(TextField field, boolean pickup) {
        ListView<AddressCatalogEntry> list = new ListView<>();
        list.setPrefHeight(112);
        list.setMaxHeight(112);
        list.setVisible(false);
        list.setManaged(false);
        list.setCellFactory(view -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(AddressCatalogEntry item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.displayName());
                setWrapText(true);
            }
        });
        list.setOnMouseClicked(event -> {
            AddressCatalogEntry selected = list.getSelectionModel().getSelectedItem();
            if (selected != null) applyCatalogAddress(selected, pickup, field, list);
        });
        return list;
    }

    private PauseTransition configureAddressSearch(TextField field,
                                                    ListView<AddressCatalogEntry> suggestions,
                                                    boolean pickup) {
        PauseTransition delay = new PauseTransition(javafx.util.Duration.millis(350));
        field.textProperty().addListener((observable, before, value) -> {
            if (suppressAddressSearch) return;
            if (pickup) {
                pickupAddress = null;
                pickupLatitude = null;
                pickupLongitude = null;
                pickupAddressLoading = false;
            } else {
                destinationAddress = null;
                destinationLatitude = null;
                destinationLongitude = null;
                destinationAddressLoading = false;
            }
            if (taxiMapCanvas != null) {
                taxiMapCanvas.setSelectedPoints(mapPoint(pickupLatitude, pickupLongitude),
                        mapPoint(destinationLatitude, destinationLongitude));
                refreshMapAddressLabels();
            }
            updateOrderButtons();
            if (value == null || value.trim().length() < 2) {
                suggestions.getItems().clear();
                suggestions.setVisible(false);
                suggestions.setManaged(false);
                delay.stop();
                return;
            }
            delay.stop();
            delay.setOnFinished(event -> {
                String requested = field.getText().trim();
                geocodingApiClient.searchCatalog(requested).whenComplete((items, error) ->
                        Platform.runLater(() -> {
                            if (error != null || !field.getText().trim().equals(requested)) return;
                            suggestions.getItems().setAll(items);
                            suggestions.setVisible(!items.isEmpty());
                            suggestions.setManaged(!items.isEmpty());
                        }));
            });
            delay.playFromStart();
        });
        return delay;
    }

    private void applyCatalogAddress(AddressCatalogEntry address, boolean pickup,
                                     TextField field, ListView<AddressCatalogEntry> list) {
        suppressAddressSearch = true;
        field.setText(address.displayName());
        suppressAddressSearch = false;
        list.setVisible(false);
        list.setManaged(false);
        if (pickup) {
            pickupLatitude = address.latitude();
            pickupLongitude = address.longitude();
            pickupAddress = address.displayName();
            pickupAddressLoading = false;
        } else {
            destinationLatitude = address.latitude();
            destinationLongitude = address.longitude();
            destinationAddress = address.displayName();
            destinationAddressLoading = false;
        }
        if (taxiMapCanvas != null) {
            taxiMapCanvas.setSelectedPoints(mapPoint(pickupLatitude, pickupLongitude),
                    mapPoint(destinationLatitude, destinationLongitude));
            refreshMapAddressLabels();
        }
        orderStatusLabel.setText(pickup
                ? "Адрес подачи выбран. Укажите адрес назначения."
                : "Адрес назначения выбран. Проверьте точки и постройте маршрут.");
        updateOrderButtons();
    }

    private static TaxiMapCanvas.MapPoint mapPoint(Double latitude, Double longitude) {
        return latitude == null || longitude == null ? null
                : new TaxiMapCanvas.MapPoint(latitude, longitude);
    }

    private void setAddressFieldText(TextField field, String value) {
        suppressAddressSearch = true;
        field.setText(value);
        suppressAddressSearch = false;
    }

    private void refreshMapAddressLabels() {
        if (taxiMapCanvas != null) {
            taxiMapCanvas.setSelectedPointLabels(pickupAddress, destinationAddress);
        }
    }

    private StackPane createMapPanel() {

        taxiMapCanvas = new TaxiMapCanvas();
        taxiMapCanvas.setTrafficOverlayEnabled(false);

        taxiMapCanvas.setOnPointSelected((point, isPickup) -> {
            if (isPickup) {
                pickupLatitude = point.latitude();
                pickupLongitude = point.longitude();
                pickupAddress = null;
                pickupAddressLoading = true;
                destinationLatitude = null;
                destinationLongitude = null;
                destinationAddress = null;
                destinationAddressLoading = false;
                setAddressFieldText(pickupField, "Определяем адрес…");
                setAddressFieldText(destinationField, "");
                orderStatusLabel.setText("Получаем адрес подачи. Затем выберите точку назначения.");
                resolveSelectedAddress(point.latitude(), point.longitude(), true);
            } else {
                destinationLatitude = point.latitude();
                destinationLongitude = point.longitude();
                destinationAddress = null;
                destinationAddressLoading = true;
                setAddressFieldText(destinationField, "Определяем адрес…");
                orderStatusLabel.setText("Получаем адрес назначения…");
                resolveSelectedAddress(point.latitude(), point.longitude(), false);
            }
            refreshMapAddressLabels();
            updateOrderButtons();
        });

        StackPane mapPanel = new StackPane();

        mapPanel.setMinSize(0, 0);

        mapPanel.setStyle("""
                -fx-background-color: #15233A;
                -fx-border-color: #2A3D58;
                -fx-border-width: 1px;
                -fx-border-radius: 12px;
                -fx-background-radius: 12px;
                """);

        javafx.scene.shape.Rectangle mapClip = new javafx.scene.shape.Rectangle();
        mapClip.setArcWidth(24); mapClip.setArcHeight(24);
        mapClip.widthProperty().bind(mapPanel.widthProperty());
        mapClip.heightProperty().bind(mapPanel.heightProperty());
        mapPanel.setClip(mapClip);
        taxiMapCanvas.setManaged(false);


        mapPanel.getChildren().add(taxiMapCanvas);

        tripSummaryCard =
                createTripSummaryCard();

        StackPane.setAlignment(tripSummaryCard, Pos.TOP_RIGHT);
        StackPane.setMargin(
                tripSummaryCard,
                new Insets(20, 20, 20, 20)
        );

        mapPanel.getChildren().add(tripSummaryCard);


        mapPanel.widthProperty().addListener(
                (obs, oldValue, newValue) -> {
                    taxiMapCanvas.setWidth(newValue.doubleValue());
                    taxiMapCanvas.setLayoutX(0);
                }
        );

        mapPanel.heightProperty().addListener(
                (obs, oldValue, newValue) -> {
                    taxiMapCanvas.setHeight(newValue.doubleValue());
                    taxiMapCanvas.setLayoutY(0);
                }
        );

        return mapPanel;
    }

    private void resolveSelectedAddress(double latitude, double longitude, boolean pickup) {
        geocodingApiClient.reverse(latitude, longitude)
                .whenComplete((address, error) -> Platform.runLater(() -> {
                    Double currentLat = pickup ? pickupLatitude : destinationLatitude;
                    Double currentLon = pickup ? pickupLongitude : destinationLongitude;
                    if (currentLat == null || currentLon == null
                            || Double.compare(currentLat, latitude) != 0
                            || Double.compare(currentLon, longitude) != 0) return;
                    if (pickup) pickupAddressLoading = false;
                    else destinationAddressLoading = false;
                    if (error != null || address == null || address.displayName().isBlank()) {
                        if (pickup) {
                            pickupAddress = null;
                            setAddressFieldText(pickupField, "Адрес не определён — выберите точку снова");
                        } else {
                            destinationAddress = null;
                            setAddressFieldText(destinationField, "Адрес не определён — выберите точку снова");
                        }
                        orderStatusLabel.setText("Не удалось определить адрес. Выберите другую точку или повторите позже.");
                    } else if (pickup) {
                        pickupAddress = address.displayName();
                        setAddressFieldText(pickupField, address.displayName());
                        orderStatusLabel.setText(destinationLatitude == null
                                ? "Теперь выберите точку назначения."
                                : "Адреса определены. Постройте маршрут.");
                    } else {
                        destinationAddress = address.displayName();
                        setAddressFieldText(destinationField, address.displayName());
                        orderStatusLabel.setText(pickupAddress == null
                                ? "Сначала выберите место подачи."
                                : "Адреса определены. Постройте маршрут.");
                    }
                    refreshMapAddressLabels();
                    updateOrderButtons();
                }));
    }

    private VBox createTripSummaryCard() {

        Label title = new Label("Поездка завершена");
        title.setStyle("""
            -fx-font-size: 19px;
            -fx-font-weight: bold;
            -fx-text-fill: #FFFFFF;
            """);

        Label subtitle = new Label("Итоговая стоимость");
        subtitle.setStyle("""
            -fx-font-size: 13px;
            -fx-text-fill: #A8B5C8;
            """);

        Label price = new Label();
        price.setId("tripSummaryPrice");
        price.setStyle("""
            -fx-font-size: 34px;
            -fx-font-weight: bold;
            -fx-text-fill: #20C878;
            """);

        Label distance = new Label();
        distance.setId("tripSummaryDistance");
        distance.setStyle("""
            -fx-font-size: 16px;
            -fx-text-fill: #D8E3F1;
            """);

        Label duration = new Label();
        duration.setId("tripSummaryDuration");
        duration.setStyle("""
            -fx-font-size: 16px;
            -fx-text-fill: #D8E3F1;
            """);

        Label thanks = new Label("Спасибо, что выбрали SmartTaxi!");
        thanks.setWrapText(true);
        thanks.setStyle("""
            -fx-font-size: 12px;
            -fx-text-fill: #A8B5C8;
            """);

        VBox card = new VBox(
                12, title, subtitle, price, distance, duration, thanks
        );

        card.setPadding(new Insets(22));
        card.setMaxWidth(290);
        card.setMinWidth(240);
        card.setMaxHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        card.setStyle("""
            -fx-background-color: #1B2B46;
            -fx-background-radius: 18px;
            -fx-border-color: #36546B;
            -fx-border-radius: 18px;
            -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.16), 20, 0, 0, 5);
            """);

        card.setVisible(false);
        card.setManaged(false);

        return card;
    }
    private void hideTripSummary() {
        if (tripSummaryCard != null) {
            tripSummaryCard.setVisible(false);
            tripSummaryCard.setManaged(false);
        }
    }

    // Построение маршрута через Backend и алгоритм A*
    private void createRoute() {

        double[] points = readPoints();

        if (points == null) {
            return;
        }
        if (pickupAddress == null || destinationAddress == null) {
            orderStatusLabel.setText("Сначала определите реальные адреса подачи и назначения на карте.");
            return;
        }

        double startLat = points[0];
        double startLon = points[1];
        double endLat = points[2];
        double endLon = points[3];

        // Допустимость координат проверяет сервер (HTTP 400)

        routeInProgress = true;
        updateRouteButton();

        orderStatusLabel.setText(
                "Рассчитываем маршрут по дорожному графу..."
        );

        routingApiClient.findRoute(startLat, startLon, endLat, endLon)

                .thenAccept(route -> Platform.runLater(() -> {

                    taxiMapCanvas.setRoute(route.points());

                    double km = route.distanceMeters() / 1000.0;
                    long minutes = Math.max(
                            1, Math.round(route.durationSeconds() / 60.0)
                    );

                    orderStatusLabel.setText(String.format(
                            RU,
                            "Маршрут построен.\nРасстояние: %.1f км\n"
                                    + "Время в пути: ≈ %d мин\n"
                                    + "(по ограничениям скорости, без пробок)",
                            km, minutes
                    ));

                    routeInProgress = false;
                    updateRouteButton();
                }))

                .exceptionally(error -> {

                    Platform.runLater(() -> {
                        orderStatusLabel.setText(
                                "Не удалось построить маршрут:\n"
                                        + ApiSupport.userMessage(error)
                        );

                        routeInProgress = false;
                        updateRouteButton();
                    });

                    return null;
                });
    }

    // Разбор координат из полей: [startLat, startLon, endLat, endLon]
    // Возвращает координаты: [startLat, startLon, endLat, endLon]
    private double[] readPoints() {

        if (pickupLatitude == null || pickupLongitude == null
                || destinationLatitude == null || destinationLongitude == null) {

            orderStatusLabel.setText(
                    "Сначала выберите точки отправления и назначения на карте."
            );
            return null;
        }

        return new double[]{
                pickupLatitude,
                pickupLongitude,
                destinationLatitude,
                destinationLongitude
        };
    }
    private void loadTariffs() {
        tariffsLoading = true;
        updateOrderButtons();

        tariffApiClient.getActiveTariffs()
                .thenAccept(tariffs -> Platform.runLater(() -> {
                    tariffComboBox.getItems().setAll(tariffs);

                    tariffs.stream()
                            .filter(t -> "ECONOMY".equalsIgnoreCase(t.code()))
                            .findFirst()
                            .ifPresent(tariffComboBox::setValue);

                    tariffsLoading = false;

                    if (tariffs.isEmpty()) {
                        orderStatusLabel.setText("Нет доступных тарифов.");
                    } else {
                        orderStatusLabel.setText("Выберите точки на карте.");
                    }

                    updateOrderButtons();
                }))
                .exceptionally(error -> {
                    Platform.runLater(() -> {
                        tariffsLoading = false;
                        orderStatusLabel.setText(
                                "Ошибка загрузки тарифов:\n"
                                        + ApiSupport.userMessage(error)
                        );
                        updateOrderButtons();
                    });

                    return null;
                });
    }
    // Создание заказа: сервер строит маршрут, считает цену, подбирает
    // водителя, который приедет быстрее всех (A* с учётом дорог)
    private void createOrder() {
        hideTripSummary();
        double[] points = readPoints();

        if (points == null) {
            return;
        }
        TariffDto selectedTariff = tariffComboBox.getValue();

        if (selectedTariff == null) {
            orderStatusLabel.setText("Выберите тариф.");
            return;
        }

        orderInProgress = true;
        updateOrderButtons();

        orderStatusLabel.setText("Ищем ближайшего водителя...");

        orderApiClient.createOrder(
                        points[0],
                        points[1],
                        points[2],
                        points[3],
                        selectedTariff.code(),
                        pickupAddress,
                        destinationAddress
                )

                .thenAccept(order -> Platform.runLater(() -> {
                    orderInProgress = false;
                    showOrder(order);
                    updateOrderButtons();
                }))

                .exceptionally(error -> {

                    Platform.runLater(() -> {
                        orderInProgress = false;
                        orderStatusLabel.setText(
                                "Не удалось создать заказ:\n"
                                        + ApiSupport.userMessage(error)
                        );
                        updateOrderButtons();
                    });

                    return null;
                });
    }

    private void showOrder(TaxiOrder order) {

        String trip = String.format(
                RU,
                "Поездка: %.1f км, ≈ %d мин\nСтоимость: %.0f сом",
                order.distanceMeters() / 1000.0,
                Math.max(1, Math.round(order.durationSeconds() / 60.0)),
                order.price()
        );

        if (order.status() != OrderStatus.DRIVER_ASSIGNED
                || order.driver() == null) {

            activeOrderId = null;
            activeStatus = null;
            hideDriverRoute();

            orderStatusLabel.setText(
                    "Свободных водителей сейчас нет.\n"
                            + trip + "\nПопробуйте через минуту."
            );
            return;
        }

        Driver driver = order.driver();
        activeOrderId = order.id();
        activeStatus = OrderStatus.DRIVER_ASSIGNED;
        trackingUnavailable = false;

        orderStatusLabel.setText(String.format(
                RU,
                "Заказ №%d принят.\nВодитель: %s\n%s, %s\n"
                        + "Подъедет через ≈ %d мин\n%s",
                order.id(),
                driver.name(),
                driver.car(),
                driver.plate(),
                Math.max(1, Math.round(order.driverEtaSeconds() / 60.0)),
                trip
        ));

        // Рисуем путь водителя до клиента (тот же A* на сервере)
        refreshLiveRoute(order, OrderStatus.DRIVER_ASSIGNED);
    }

    private void cancelOrder() {

        if (activeOrderId == null) {
            return;
        }

        long orderId = activeOrderId;

        cancelButton.setDisable(true);

        orderApiClient.cancelOrder(orderId)

                .thenAccept(order -> Platform.runLater(() -> {
                    activeOrderId = null;
                    activeStatus = null;
                    trackingUnavailable = false;
                    hideDriverRoute();

                    orderStatusLabel.setText(
                            "Заказ №" + orderId + " отменён."
                    );

                    updateOrderButtons();
                }))

                .exceptionally(error -> {

                    Platform.runLater(() -> {
                        orderStatusLabel.setText(
                                "Не удалось отменить заказ:\n"
                                        + ApiSupport.userMessage(error)
                        );
                        updateOrderButtons();
                    });

                    return null;
                });
    }

    // Заказать можно, пока нет активного заказа; отменить - пока он есть
    // и поездка ещё не началась
    private void updateOrderButtons() {
        orderButton.setDisable(
                orderInProgress
                        || activeOrderId != null
                        || tariffsLoading
                        || pickupAddressLoading
                        || destinationAddressLoading
                        || pickupAddress == null
                        || destinationAddress == null
                        || tariffComboBox == null
                        || tariffComboBox.getValue() == null
        );
        cancelButton.setDisable(activeOrderId == null
                || activeStatus == OrderStatus.IN_PROGRESS);
    }

    // ---------- Ход поездки ----------

    private void startOrderPolling() {

        orderTimeline = new Timeline(new KeyFrame(
                javafx.util.Duration.seconds(1),
                event -> pollOrder()
        ));

        orderTimeline.setCycleCount(Timeline.INDEFINITE);
        orderTimeline.play();
    }

    private void pollOrder() {

        Long orderId = activeOrderId;

        // Не копим запросы, если сервер отвечает медленно
        if (orderId == null || orderPollInFlight) {
            return;
        }

        orderPollInFlight = true;

        orderApiClient.getTracking(orderId)

                .thenAccept(tracking -> Platform.runLater(() -> {
                    orderPollInFlight = false;
                    trackingUnavailable = false;
                    applyTracking(tracking);
                }))

                .exceptionally(error -> {
                    Platform.runLater(() -> {
                        orderPollInFlight = false;
                        if (activeOrderId != null && activeOrderId.equals(orderId)
                                && !trackingUnavailable) {
                            trackingUnavailable = true;
                            orderStatusLabel.setText("Нет связи с сервером. Статус поездки может быть устаревшим; приложение повторит запрос.");
                        }
                    });
                    return null;
                });
    }

    private void applyTracking(OrderTracking tracking) {

        TaxiOrder order = tracking.order();

        // Ответ мог прийти уже после отмены или смены заказа
        if (activeOrderId == null || !activeOrderId.equals(order.id())) {
            return;
        }

        OrderStatus status = order.status();
        activeStatus = status;

        // Оставляем маршрут на этапе подачи и поездки; на остальных этапах
        // убираем его сразу, чтобы старый маршрут не оставался на карте.
        if (status != OrderStatus.DRIVER_ASSIGNED && status != OrderStatus.IN_PROGRESS) {
            hideDriverRoute();
        }

        Driver driver = order.driver();

        String who = driver == null
                ? ""
                : driver.name() + "\n" + driver.car() + ", "
                  + driver.plate() + "\n";

        String left = formatDuration(tracking.remainingSeconds());

        String price = String.format(RU, "%.0f сом", order.price());

        String speedNote = tracking.simulationSpeed() > 1
                ? String.format(RU, "\n(симуляция ×%.0f)",
                tracking.simulationSpeed())
                : "";

        switch (status) {

            case DRIVER_ASSIGNED -> {
                refreshLiveRoute(order, OrderStatus.DRIVER_ASSIGNED);
                orderStatusLabel.setText(
                        "Заказ №" + order.id() + ": водитель едет к вам.\n"
                                + who + (tracking.remainingSeconds() < 0 ? "Время прибытия уточняется" : "Подъедет через ≈ " + left) + speedNote);
            }


            case DRIVER_ARRIVED -> orderStatusLabel.setText(
                    "Водитель на месте. Выходите!\n"
                            + who + (tracking.remainingSeconds() < 0 ? "Ожидает начала поездки" : "Отправление через ≈ " + left)
                            + speedNote);
            case IN_PROGRESS -> {
                refreshLiveRoute(order, OrderStatus.IN_PROGRESS);

                orderStatusLabel.setText(
                        "Вы в пути.\n" + who
                                + (tracking.remainingSeconds() < 0 ? "Время прибытия уточняется" : "До места назначения ≈ " + left)
                                + "\nСтоимость: " + price + speedNote);
            }

            case COMPLETED -> {
                finishActiveOrder();

                Label summaryPrice = (Label) tripSummaryCard.lookup("#tripSummaryPrice");
                Label summaryDistance = (Label) tripSummaryCard.lookup("#tripSummaryDistance");
                Label summaryDuration = (Label) tripSummaryCard.lookup("#tripSummaryDuration");

                summaryPrice.setText(String.format(RU, "%.0f сом", order.price()));

                summaryDistance.setText(String.format(
                        RU, "Расстояние: %.1f км", order.distanceMeters() / 1000.0
                ));

                summaryDuration.setText(String.format(
                        RU, "Расчётное время: около %d мин",
                        Math.round(order.durationSeconds() / 60.0)
                ));

                tripSummaryCard.setManaged(true);
                tripSummaryCard.setVisible(true);

                orderStatusLabel.setText("Поездка завершена. Подробности — на карте.");
            }

            default -> { // CANCELLED, NO_DRIVERS
                finishActiveOrder();
                orderStatusLabel.setText("Заказ закрыт.");
            }
        }

        updateOrderButtons();
    }

    // Маршрут поездки (с клиентом) рисуем, когда она началась
    private void refreshLiveRoute(TaxiOrder order, OrderStatus routeStatus) {
        if (order.driver() == null) return;
        double originLat = order.driver().latitude();
        double originLon = order.driver().longitude();
        double targetLat = routeStatus == OrderStatus.IN_PROGRESS
                ? order.destinationLat() : order.pickupLat();
        double targetLon = routeStatus == OrderStatus.IN_PROGRESS
                ? order.destinationLon() : order.pickupLon();
        long now = System.currentTimeMillis();
        boolean newRoute = !order.id().equals(liveRouteOrderId) || routeStatus != liveRouteStatus;
        double movedMeters = Double.isFinite(liveRouteOriginLat)
                ? kg.smarttaxi.common.geo.GeoUtils.distanceMeters(
                liveRouteOriginLat, liveRouteOriginLon, originLat, originLon) : Double.POSITIVE_INFINITY;
        if (liveRouteRequestInFlight || (!newRoute && movedMeters < 80
                && now - liveRouteRequestedAt < 12_000)) return;
        liveRouteOrderId = order.id();
        liveRouteStatus = routeStatus;
        liveRouteOriginLat = originLat;
        liveRouteOriginLon = originLon;
        liveRouteRequestedAt = now;
        liveRouteRequestInFlight = true;

        routingApiClient.findRoute(originLat, originLon, targetLat, targetLon)
                .whenComplete((route, error) -> Platform.runLater(() -> {
                    liveRouteRequestInFlight = false;
                    if (activeOrderId == null || !activeOrderId.equals(order.id())
                            || activeStatus != routeStatus) return;
                    if (error == null) {
                        showDriverRoute(route.points());
                        long minutes=Math.max(1,Math.round(route.durationSeconds()/60.0));
                        String estimate=routeStatus==OrderStatus.IN_PROGRESS
                                ? "Оценка поездки по текущему трафику: около "+minutes+" мин."
                                : "Оценка подачи по текущему трафику: около "+minutes+" мин.";
                        String current=orderStatusLabel.getText().replaceFirst("(?m)\\nОценка (подачи|поездки) по текущему трафику:.*$","");
                        orderStatusLabel.setText(current+"\n"+estimate);
                    } else if (!routeStatus.equals(OrderStatus.DRIVER_ASSIGNED)) {
                        orderStatusLabel.setText(orderStatusLabel.getText()
                                + "\nМаршрут до назначения временно не отображается.");
                    }
                }));
    }

    private void finishActiveOrder() {
        activeOrderId = null;
        activeStatus = null;
        liveRouteOrderId = null;
        liveRouteStatus = null;
        liveRouteOriginLat = Double.NaN;
        liveRouteOriginLon = Double.NaN;
        hideDriverRoute();
        taxiMapCanvas.clearRoute();
    }

    private void showDriverRoute(List<TaxiMapCanvas.MapPoint> points) {
        taxiMapCanvas.setDriverRoute(points);
        driverRouteShown = true;
    }

    // Безопасно вызывать сколько угодно раз: перерисовка только если
    // пунктир действительно был нарисован
    private void hideDriverRoute() {
        if (driverRouteShown) {
            taxiMapCanvas.setDriverRoute(List.of());
            driverRouteShown = false;
        }
    }

    private static String formatDuration(double seconds) {

        if (seconds < 60) {
            return Math.max(1, Math.round(seconds)) + " сек";
        }

        return Math.round(seconds / 60.0) + " мин";
    }

    private void updateRouteButton() {
        routeButton.setDisable(routeInProgress || !graphReady);
    }

    // Периодическая проверка backend. Раньше проверка была одна при
    // запуске: если backend стартовал позже клиента, статус навсегда
    // оставался "Сервер недоступен".
    private void startServerPolling() {

        refreshServerStatus();

        statusTimeline = new Timeline(new KeyFrame(
                javafx.util.Duration.seconds(4),
                event -> refreshServerStatus()
        ));

        statusTimeline.setCycleCount(Timeline.INDEFINITE);
        statusTimeline.play();
    }

    private void refreshServerStatus() {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(ApiSupport.BASE_URL + "/api/routing/status"))
                .timeout(java.time.Duration.ofSeconds(4))
                .GET()
                .build();

        ApiSupport.HTTP.sendAsync(
                request, HttpResponse.BodyHandlers.ofString()
        ).thenAccept(response -> {

            String text;
            boolean ready = false;

            if (response.statusCode() == 200) {
                try {
                    JsonNode root = ApiSupport.JSON.readTree(response.body());

                    switch (root.path("state").asText()) {
                        case "READY" -> {
                            text = "● Сервер подключён";
                            ready = true;
                        }
                        case "FAILED" -> text = "● Ошибка загрузки дорог: "
                                + root.path("error").asText("");
                        default -> text = "● Сервер подключён, "
                                + "загружается карта дорог...";
                    }
                } catch (Exception e) {
                    text = "● Некорректный ответ сервера";
                }
            } else {
                text = "● Ошибка сервера (HTTP "
                        + response.statusCode() + ")";
            }

            String finalText = text;
            boolean finalReady = ready;

            Platform.runLater(() -> applyServerStatus(finalText, finalReady));

        }).exceptionally(error -> {

            Platform.runLater(() ->
                    applyServerStatus("● Сервер недоступен", false));

            return null;
        });
    }

    private void applyServerStatus(String text, boolean ready) {
        serverStatusLabel.setText(text);
        graphReady = ready;
        updateRouteButton();

        if (ready) {
            }
    }

    private Scene themedScene(javafx.scene.Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        scene.setFill(javafx.scene.paint.Color.web("#101C32"));
        scene.getStylesheets().add(getClass().getResource("/css/passenger.css").toExternalForm());
        ClientUi.enter(root);
        return scene;
    }

    private void styleDialog(javafx.scene.control.Alert alert) {
        alert.initOwner(primaryStage);
        alert.getDialogPane().getStylesheets().add(getClass().getResource("/css/passenger.css").toExternalForm());
        alert.getDialogPane().getStyleClass().add("passenger-dialog");
        if (alert.getHeaderText() != null) alert.setGraphic(ClientUi.icon("route"));
    }

    private void loginPresentation(VBox card) {
        java.util.List<javafx.scene.Node> fields = new java.util.ArrayList<>(card.getChildren());
        for (javafx.scene.Node node : fields) {
            if (node instanceof Label label) {
                label.setWrapText(true);
                label.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
                if (!label.getStyleClass().contains("auth-title") && !label.getStyleClass().contains("auth-message")) {
                    label.getStyleClass().add("secondary-text");
                }
            }
            if (node instanceof TextField field) {
                String prompt = field.getPromptText();
                String caption = prompt.startsWith("Номер") ? "ТЕЛЕФОН" : prompt.startsWith("Email") ? "EMAIL · НЕОБЯЗАТЕЛЬНО"
                        : prompt.startsWith("Повторите") ? "ПОВТОР ПАРОЛЯ" : prompt.startsWith("Пароль") ? "ПАРОЛЬ" : "ФИО";
                int index = card.getChildren().indexOf(node);
                card.getChildren().remove(index);
                card.getChildren().add(index, new VBox(8, ClientUi.text(caption, "eyebrow"), field));
            }
        }
        card.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
    }

    private javafx.scene.Parent createAuthShell(VBox card, boolean register) {
        Label headline = ClientUi.text(register ? "Ваш следующий маршрут\nначинается здесь." : "Город ближе,\nчем кажется.", "auth-headline");
        VBox story = new VBox(34, ClientUi.brand(), ClientUi.spacer(),
                ClientUi.text("SMART TAXI · ДЛЯ ПАССАЖИРОВ", "eyebrow"), headline,
                ClientUi.text("Поездки по вашему ритму. Каждый день.", "auth-description"),
                ClientUi.spacer(), ClientUi.text("Ваш город. Ваш маршрут. Ваш Smart Taxi.", "secondary-text"));
        story.getStyleClass().add("auth-story");
        story.setMinWidth(0);
        HBox.setHgrow(story, Priority.ALWAYS);
        ScrollPane formScroll = new ScrollPane(card);
        formScroll.setFitToWidth(true);
        formScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        formScroll.getStyleClass().add("auth-form-scroll");
        formScroll.setMaxSize(register ? 460 : 420, javafx.scene.layout.Region.USE_PREF_SIZE);
        formScroll.setMinWidth(360);
        formScroll.setPrefWidth(register ? 460 : 420);
        HBox shell = new HBox(64, story, formScroll);
        shell.setAlignment(Pos.CENTER);
        shell.getStyleClass().add("auth-shell");
        shell.setMaxSize(1120, 760);
        StackPane root = new StackPane(shell);
        root.getStyleClass().add("passenger-auth");
        root.widthProperty().addListener((o, old, width) -> {
            boolean wide = width.doubleValue() >= 900;
            story.setVisible(wide); story.setManaged(wide);
            shell.setSpacing(wide ? 64 : 0);
        });
        return root;
    }

    public static void main(String[] args) {
        launch(args);
    }
}
