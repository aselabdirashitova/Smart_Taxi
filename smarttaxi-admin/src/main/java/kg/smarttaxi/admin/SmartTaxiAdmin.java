package kg.smarttaxi.admin;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.css.PseudoClass;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import kg.smarttaxi.admin.auth.AdminLoginView;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.admin.dashboard.AdminDashboardApiClient;
import kg.smarttaxi.admin.drivers.AdminDriverApiClient;
import kg.smarttaxi.admin.passengers.AdminPassengerApiClient;
import kg.smarttaxi.admin.orders.AdminOrderApiClient;
import kg.smarttaxi.admin.tariffs.AdminTariffApiClient;
import kg.smarttaxi.admin.analytics.AdminAnalyticsApiClient;
import kg.smarttaxi.admin.complaints.AdminComplaintApiClient;
import kg.smarttaxi.admin.settings.AdminSettingsApiClient;
import kg.smarttaxi.admin.traffic.AdminTrafficApiClient;
import kg.smarttaxi.admin.dispatcher.AdminDispatcherApiClient;
import kg.smarttaxi.map.TaxiMapCanvas;
import kg.smarttaxi.common.driver.DriverMapMarker;
import kg.smarttaxi.common.driver.DriverStatus;
import kg.smarttaxi.common.traffic.TrafficEventRequest;
import kg.smarttaxi.common.traffic.TrafficEventView;
import kg.smarttaxi.common.traffic.TrafficSegment;
import kg.smarttaxi.common.traffic.TrafficSummary;
import kg.smarttaxi.common.traffic.TrafficSimulationRun;
import kg.smarttaxi.common.admin.AdminDashboardSummary;
import kg.smarttaxi.common.admin.AdminAnalyticsSummary;
import kg.smarttaxi.common.admin.AdminComplaintSummary;
import kg.smarttaxi.common.admin.AdminOrderDailyMetric;
import kg.smarttaxi.admin.orders.AdminOrderApiClient;
import kg.smarttaxi.common.admin.AdminOrderDetails;
import kg.smarttaxi.common.admin.AdminOrderSummary;
import kg.smarttaxi.common.admin.AdminPageResponse;
import kg.smarttaxi.common.admin.AdminPassengerSummary;
import kg.smarttaxi.common.admin.AdminSettingKey;
import kg.smarttaxi.common.admin.AdminTariffSummary;
import kg.smarttaxi.common.admin.AdminTariffRequest;
import kg.smarttaxi.common.admin.AdminTariffOptions;
import kg.smarttaxi.common.admin.AdminSystemInfo;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class SmartTaxiAdmin extends Application {

    private Stage stage;
    private BorderPane dashboard;
    private VBox sidebar;
    private VBox content;
    private Label pageTitle;

    private final AdminDriverApiClient driverApi =
            new AdminDriverApiClient();
    private final AdminDashboardApiClient dashboardApi =
            new AdminDashboardApiClient();
    private final AdminPassengerApiClient passengerApi =
            new AdminPassengerApiClient();
    private final AdminOrderApiClient orderApi = new AdminOrderApiClient();
    private final AdminTariffApiClient tariffApi = new AdminTariffApiClient();
    private final AdminAnalyticsApiClient analyticsApi = new AdminAnalyticsApiClient();
    private final AdminComplaintApiClient complaintApi = new AdminComplaintApiClient();
    private final AdminSettingsApiClient settingsApi = new AdminSettingsApiClient();
    private AdminTariffOptions tariffOptionsCache;
    private final AdminTrafficApiClient trafficApi = new AdminTrafficApiClient();
    private TaxiMapCanvas trafficMap;
    private TaxiMapCanvas dispatcherMap;
    private Timeline dispatcherRefreshTimer;
    private boolean dispatcherRefreshInFlight;
    private boolean dispatcherOrdersRefreshInFlight = false;
    private final AdminDispatcherApiClient dispatcherApi = new AdminDispatcherApiClient();

    private final String[] sections = {
            "Главная", "Водители", "Диспетчерская", "Пассажиры", "Заказы",
            "Тарифы", "Аналитика", "Жалобы", "Настройки", "Пробки и трафик"
    };

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        showLogin();
    }

    private void showLogin() {
        AdminLoginView loginView =
                new AdminLoginView(this::showDashboard);

        Scene scene = new Scene(loginView, 1200, 750);
        scene.getStylesheets().add(
                getClass().getResource("/css/admin.css").toExternalForm()
        );

        stage.setTitle("Smart Taxi — Вход администратора");
        stage.setMinWidth(950);
        stage.setMinHeight(650);
        stage.setScene(scene);
        stage.show();
    }

    private void showDashboard() {
        dashboard = new BorderPane();
        dashboard.setId("admin-root");

        createSidebar();
        createWorkspace();
        showSection("Главная");

        Scene scene = new Scene(dashboard, 1400, 850);
        scene.getStylesheets().add(
                getClass().getResource("/css/admin.css").toExternalForm()
        );

        stage.setTitle("Smart Taxi — Панель администратора");
        stage.setMinWidth(1024);
        stage.setMinHeight(660);
        stage.setScene(scene);
        stage.centerOnScreen();
    }

    private void createSidebar() {
        sidebar = new VBox(12);
        sidebar.getStyleClass().add("admin-sidebar");
        sidebar.setPadding(new Insets(28, 18, 20, 18));
        sidebar.setPrefWidth(226);
        sidebar.setMinWidth(210);

        Label logo = new Label("SMART TAXI");
        logo.getStyleClass().add("admin-logo");

        Label subtitle = new Label("УПРАВЛЕНИЕ ТАКСИ");
        subtitle.getStyleClass().add("admin-logo-subtitle");

        VBox logoBox = new VBox(4, logo, subtitle);
        logoBox.setPadding(new Insets(0, 0, 22, 8));

        Region line = new Region();
        line.getStyleClass().add("admin-sidebar-line");
        line.setMinHeight(1);
        line.setMaxHeight(1);

        Label menuCaption = new Label("РАЗДЕЛЫ");
        menuCaption.getStyleClass().add("admin-section-caption");
        menuCaption.setPadding(new Insets(18, 0, 8, 8));

        sidebar.getChildren().addAll(logoBox, line, menuCaption);

        for (String section : sections) {
            Button button = new Button(sectionLabel(section));
            button.getStyleClass().add("admin-menu-button");
            button.setMaxWidth(Double.MAX_VALUE);
            button.setAlignment(Pos.CENTER_LEFT);
            button.setOnAction(e -> showSection(section));
            sidebar.getChildren().add(button);
        }

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        Label adminName = new Label(
                AdminSession.getFullName() == null
                        ? "Администратор"
                        : AdminSession.getFullName()
        );
        adminName.getStyleClass().add("admin-profile-name");

        Label adminRole = new Label("Администратор системы");
        adminRole.getStyleClass().add("admin-profile-role");

        Button logout = new Button("Выйти из аккаунта");
        logout.getStyleClass().add("admin-logout-button");
        logout.setMaxWidth(Double.MAX_VALUE);
        logout.setOnAction(e -> {
            AdminSession.clear();
            showLogin();
        });

        Region footerLine = new Region();
        footerLine.getStyleClass().add("admin-sidebar-line");
        footerLine.setMinHeight(1);
        footerLine.setMaxHeight(1);

        VBox profile = new VBox(4, adminName, adminRole);
        profile.getStyleClass().add("admin-user-card");
        sidebar.getChildren().addAll(spacer, footerLine, profile, logout);

        dashboard.setLeft(sidebar);
    }

    private void createWorkspace() {
        VBox workspace = new VBox();
        workspace.getStyleClass().add("admin-workspace");

        HBox header = new HBox();
        header.getStyleClass().add("admin-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(22, 32, 22, 32));

        pageTitle = new Label("Главная");
        pageTitle.getStyleClass().add("admin-page-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label status = new Label("Администратор");
        status.getStyleClass().add("admin-system-status");

        header.getChildren().addAll(pageTitle, spacer, status);

        content = new VBox(22);
        content.setPadding(new Insets(30, 32, 30, 32));

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("admin-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        workspace.getChildren().addAll(header, scroll);
        dashboard.setCenter(workspace);
    }

    private String sectionLabel(String section) {
        return switch (section) {
            case "Главная" -> "Обзор";
            case "Тарифы" -> "Тарифы и стоимость";
            case "Аналитика" -> "Статистика";
            case "Жалобы" -> "Обращения";
            case "Настройки" -> "Настройки системы";
            case "Пробки и трафик" -> "Дорожная обстановка";
            default -> section;
        };
    }

    private void showSection(String section) {
        if (trafficMap != null) { trafficMap.dispose(); trafficMap = null; }
        if (dispatcherRefreshTimer != null) {
            dispatcherRefreshTimer.stop();
            dispatcherRefreshTimer = null;
        }
        if (dispatcherMap != null) {
            dispatcherMap.dispose();
            dispatcherMap = null;
        }
        dispatcherRefreshInFlight = false;
        pageTitle.setText(sectionLabel(section));
        content.getChildren().clear();

        for (var node : sidebar.getChildren()) {
            if (node instanceof Button button
                    && button.getStyleClass().contains("admin-menu-button")) {
                button.getStyleClass().remove("selected");

                if (button.getText().equals(sectionLabel(section))) {
                    button.getStyleClass().add("selected");
                }
            }
        }

        switch (section) {
            case "Главная" -> showHome();
            case "Водители" -> showDrivers();
            case "Диспетчерская" -> showDispatcher();
            case "Пассажиры" -> showPassengers();
            case "Заказы" -> showOrders();
            case "Тарифы" -> showTariffs();
            case "Аналитика" -> showAnalytics();
            case "Жалобы" -> showComplaints();
            case "Настройки" -> showSettings();
            case "Пробки и трафик" -> showTraffic();
            default -> {
                Label title = new Label(section);
                title.getStyleClass().add("admin-section-title");

                Label description = new Label(
                        "Раздел подготовлен для подключения данных Smart Taxi."
                );
                description.getStyleClass().add("admin-muted");

                content.getChildren().addAll(title, description);
            }
        }
    }

    private void showTariffs() {
        Label title = new Label("Тарифы");
        title.getStyleClass().add("admin-section-title");
        Label description = new Label("Версии тарифов из PostgreSQL. Использованные тарифы сохраняются для истории заказов.");
        description.getStyleClass().add("admin-muted");
        Label status = new Label();
        status.getStyleClass().add("admin-muted");
        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");
        Button add = new Button("Добавить тариф");
        add.getStyleClass().add("admin-primary-button");
        VBox cards = new VBox(14);
        cards.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(cards);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("admin-scroll");
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        HBox actions = new HBox(12, new Region(), status, add, refresh);
        HBox.setHgrow(actions.getChildren().get(0), Priority.ALWAYS);
        add.setOnAction(e -> {
            if (tariffOptionsCache == null) status.setText("Сначала загрузите допустимые значения тарифов");
            else showTariffEditor(null, cards, status, refresh, tariffOptionsCache);
        });
        refresh.setOnAction(event -> loadTariffs(cards, status, refresh));
        content.getChildren().addAll(title, description, actions, scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        loadTariffs(cards, status, refresh);
    }

    private void showTariffDetails(AdminTariffSummary tariff) {
        if (tariff == null) return;
        Alert details = new Alert(Alert.AlertType.INFORMATION);
        details.setTitle("Параметры тарифа");
        details.setHeaderText(tariff.name());
        String commission = tariff.commissionRate().multiply(BigDecimal.valueOf(100))
                .stripTrailingZeros().toPlainString() + "%";
        details.setContentText("Код: " + tariff.code()
                + "\nКласс автомобиля: " + tariff.vehicleClass()
                + "\nБазовая цена: " + money(tariff.baseFare(), tariff.currency())
                + "\nЗа километр: " + money(tariff.pricePerKm(), tariff.currency())
                + "\nЗа минуту: " + money(tariff.pricePerMinute(), tariff.currency())
                + "\nМинимальная цена: " + money(tariff.minimumFare(), tariff.currency())
                + "\nКомиссия: " + commission
                + "\nАктивен: " + (tariff.active() ? "Да" : "Нет")
                + "\nДействует с: " + Objects.toString(tariff.validFrom(), "—")
                + "\nДействует до: " + Objects.toString(tariff.validUntil(), "Без срока")
                + "\nДиспетчеризация: " + tariff.dispatchMode());
        styleDialog(details);
        details.showAndWait();
    }

    private String money(BigDecimal value, String currency) {
        return value == null ? "—" : value.stripTrailingZeros().toPlainString() + " " + currency;
    }

    private void loadTariffs(VBox cards, Label status, Button refresh) {
        loadTariffs(cards, status, refresh, null);
    }

    private void loadTariffs(VBox cards, Label status, Button refresh, String completionMessage) {
        refresh.setDisable(true);
        status.setText("Загрузка тарифов…");
        CompletableFuture.supplyAsync(() -> {
            try { return new TariffLoadResult(tariffApi.list(), tariffApi.options()); }
            catch (Exception error) { throw new RuntimeException(error); }
        }).whenComplete((result, error) -> Platform.runLater(() -> {
            refresh.setDisable(false);
            if (error != null) {
                status.setText("Не удалось загрузить тарифы. Проверьте backend.");
                cards.getChildren().clear();
                cards.getChildren().add(emptyTariffState("Не удалось загрузить тарифы"));
                return;
            }
            tariffOptionsCache = result.options();
            cards.getChildren().clear();
            if (result.tariffs().isEmpty()) cards.getChildren().add(emptyTariffState("Тарифы не найдены"));
            result.tariffs().forEach(t -> cards.getChildren().add(tariffCard(t, result.options(), cards, status, refresh)));
            status.setText((completionMessage == null ? "" : completionMessage + " · ")
                    + "Версий тарифов: " + result.tariffs().size());
        }));
    }

    private record TariffLoadResult(List<AdminTariffSummary> tariffs, AdminTariffOptions options) { }

    private Label emptyTariffState(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("admin-muted");
        label.setPadding(new Insets(22));
        return label;
    }

    private VBox tariffCard(AdminTariffSummary tariff, AdminTariffOptions options,
                            VBox cards, Label status, Button refresh) {
        VBox card = new VBox(12);
        card.getStyleClass().add("admin-panel");
        card.setPadding(new Insets(18));
        Label name = new Label(tariff.name() + "  ·  " + tariff.code());
        name.getStyleClass().add("admin-card-title");
        Label active = new Label(tariff.active() ? "АКТИВЕН" : "ОТКЛЮЧЁН");
        active.setStyle(tariff.active()
                ? "-fx-text-fill:#64D9A0;-fx-background-color:#173F36;-fx-padding:6px 10px;-fx-background-radius:14px;-fx-font-weight:bold;"
                : "-fx-text-fill:#C0CCDC;-fx-background-color:#30435F;-fx-padding:6px 10px;-fx-background-radius:14px;-fx-font-weight:bold;");
        HBox heading = new HBox(12, name, new Region(), active);
        HBox.setHgrow(heading.getChildren().get(1), Priority.ALWAYS);
        heading.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().add(heading);
        if (tariff.description() != null && !tariff.description().isBlank()) {
            Label description = new Label(tariff.description());
            description.setWrapText(true);
            description.getStyleClass().add("admin-muted");
            card.getChildren().add(description);
        }

        GridPane values = new GridPane();
        values.setHgap(18); values.setVgap(10);
        values.add(tariffFact("Класс автомобиля", tariff.vehicleClass()), 0, 0);
        values.add(tariffFact("Базовая стоимость", money(tariff.baseFare(), tariff.currency())), 1, 0);
        values.add(tariffFact("За километр", money(tariff.pricePerKm(), tariff.currency())), 2, 0);
        values.add(tariffFact("За минуту", money(tariff.pricePerMinute(), tariff.currency())), 0, 1);
        values.add(tariffFact("Минимальная стоимость", money(tariff.minimumFare(), tariff.currency())), 1, 1);
        values.add(tariffFact("Комиссия", tariff.commissionRate().multiply(BigDecimal.valueOf(100))
                .stripTrailingZeros().toPlainString() + "%"), 2, 1);
        values.add(tariffFact("Диспетчеризация", tariff.dispatchMode()), 0, 2);
        values.add(tariffFact("Макс. время подачи", tariff.maxPickupMinutes() == null
                ? "Не ограничено" : tariff.maxPickupMinutes().stripTrailingZeros().toPlainString() + " мин"), 1, 2);
        values.add(tariffFact("Срок действия", Objects.toString(tariff.validFrom(), "—")
                + " — " + Objects.toString(tariff.validUntil(), "Без срока")), 2, 2);
        values.add(tariffFact("Использован в заказах", tariff.usedInOrders() ? "Да — история сохранена" : "Нет"), 0, 3);
        for (int col = 0; col < 3; col++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(33.33);
            constraints.setHgrow(Priority.ALWAYS);
            values.getColumnConstraints().add(constraints);
        }
        card.getChildren().add(values);

        Button edit = new Button("Редактировать");
        edit.getStyleClass().add("admin-secondary-button");
        edit.setDisable(tariff.usedInOrders() && tariff.validUntil() != null);
        edit.setOnAction(e -> showTariffEditor(tariff, cards, status, refresh, options));
        Button toggle = new Button(tariff.active() ? "Отключить" : "Включить");
        toggle.getStyleClass().add(tariff.active() ? "admin-secondary-button" : "admin-primary-button");
        toggle.setDisable(tariff.validUntil() != null);
        toggle.setOnAction(e -> confirmToggleTariff(tariff, cards, status, refresh));
        HBox actions = new HBox(10, edit, toggle);
        card.getChildren().add(actions);
        return card;
    }

    private VBox tariffFact(String title, String value) {
        Label caption = new Label(title);
        caption.getStyleClass().add("admin-muted");
        Label data = new Label(Objects.toString(value, "—"));
        data.setWrapText(true);
        data.setStyle("-fx-text-fill:#FFFFFF;-fx-font-size:13px;-fx-font-weight:bold;");
        return new VBox(3, caption, data);
    }

    private void confirmToggleTariff(AdminTariffSummary tariff, VBox cards, Label status, Button refresh) {
        boolean newActive = !tariff.active();
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                (newActive ? "Включить" : "Отключить") + " тариф «" + tariff.name()
                        + "»? История заказов не изменится.", ButtonType.CANCEL, ButtonType.OK);
        confirm.setTitle("Подтверждение"); confirm.setHeaderText(null); styleDialog(confirm);
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        status.setText("Сохраняем состояние тарифа…");
        CompletableFuture.supplyAsync(() -> {
            try { return tariffApi.setActive(tariff.id(), newActive); }
            catch (Exception e) { throw new RuntimeException(e); }
        }).whenComplete((saved, error) -> Platform.runLater(() -> {
            if (error != null) status.setText("Не удалось изменить активность: " + rootMessage(error));
            else loadTariffs(cards, status, refresh, "Состояние тарифа сохранено");
        }));
    }

    private void showTariffEditor(AdminTariffSummary existing, VBox cards, Label status,
                                  Button refresh, AdminTariffOptions options) {
        Dialog<AdminTariffRequest> dialog = new Dialog<>();
        dialog.setTitle(existing == null ? "Новый тариф" : "Редактирование тарифа");
        dialog.setHeaderText(existing == null ? "Добавление тарифа" : "Новая версия параметров тарифа");
        styleDialog(dialog);
        ButtonType save = new ButtonType(existing == null ? "Создать" : "Сохранить", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);

        TextField name = input(existing == null ? "Например, Комфорт" : existing.name());
        TextField code = input(existing == null ? "Например, COMFORT" : existing.code());
        code.setDisable(existing != null && existing.usedInOrders());
        TextField description = input(existing == null ? "Описание тарифа" : Objects.toString(existing.description(), ""));
        ComboBox<String> vehicleClass = comboWithCurrent(options.vehicleClasses(), existing == null ? null : existing.vehicleClass());
        TextField baseFare = input(number(existing == null ? null : existing.baseFare()));
        TextField perKm = input(number(existing == null ? null : existing.pricePerKm()));
        TextField perMinute = input(number(existing == null ? null : existing.pricePerMinute()));
        TextField minimum = input(number(existing == null ? null : existing.minimumFare()));
        TextField commission = input(number(existing == null ? null : existing.commissionRate()));
        TextField currency = input(existing == null
                ? options.currencies().stream().findFirst().orElse("") : existing.currency());
        ComboBox<String> dispatchMode = comboWithCurrent(options.dispatchModes(), existing == null ? null : existing.dispatchMode());
        TextField maxPickup = input(number(existing == null ? null : existing.maxPickupMinutes()));
        CheckBox active = new CheckBox("Активный тариф");
        active.setSelected(existing == null || existing.active());

        GridPane form = new GridPane(); form.setHgap(14); form.setVgap(10); form.setPadding(new Insets(10));
        int row = 0;
        row = tariffFormRow(form, row, "Название", name); row = tariffFormRow(form, row, "Код тарифа", code);
        row = tariffFormRow(form, row, "Описание", description); row = tariffFormRow(form, row, "Класс автомобиля", vehicleClass);
        row = tariffFormRow(form, row, "Базовая стоимость", baseFare); row = tariffFormRow(form, row, "Цена за км", perKm);
        row = tariffFormRow(form, row, "Цена за минуту", perMinute); row = tariffFormRow(form, row, "Минимальная стоимость", minimum);
        row = tariffFormRow(form, row, "Комиссия (доля 0–1)", commission); row = tariffFormRow(form, row, "Валюта (3 символа)", currency);
        row = tariffFormRow(form, row, "Режим диспетчеризации", dispatchMode); row = tariffFormRow(form, row, "Макс. подача, мин", maxPickup);
        form.add(active, 1, row);
        ScrollPane formScroll = new ScrollPane(form); formScroll.setFitToWidth(true); formScroll.setPrefViewportHeight(550);
        dialog.getDialogPane().setContent(formScroll);
        String[] parseError = {null};
        dialog.setResultConverter(button -> {
            if (button != save) return null;
            try {
                return new AdminTariffRequest(name.getText().trim(), emptyToNull(description.getText()),
                        code.getText().trim().toUpperCase(), vehicleClass.getValue(), decimal(baseFare),
                        decimal(perKm), decimal(perMinute), decimal(minimum), decimal(commission),
                        currency.getText().trim().toUpperCase(), active.isSelected(), dispatchMode.getValue(),
                        maxPickup.getText().isBlank() ? null : decimal(maxPickup));
            } catch (RuntimeException ex) { parseError[0] = "Числовое поле содержит некорректное значение"; return null; }
        });
        var result = dialog.showAndWait();
        if (result.isEmpty()) {
            if (parseError[0] != null) showError("Проверьте значения тарифа", parseError[0]);
            return;
        }
        AdminTariffRequest request = result.get();
        if (request.vehicleClass() == null || request.dispatchMode() == null || request.baseFare() == null
                || request.pricePerKm() == null || request.pricePerMinute() == null
                || request.minimumFare() == null || request.commissionRate() == null) {
            showError("Заполните тариф корректно", "Выберите класс и режим, затем проверьте числовые поля.");
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                existing == null ? "Создать тариф в PostgreSQL?" : existing.usedInOrders()
                        ? "Тариф уже использовался. Создать новую версию и сохранить старые значения для заказов?"
                        : "Сохранить изменения тарифа?", ButtonType.CANCEL, ButtonType.OK);
        confirm.setTitle("Подтверждение сохранения"); confirm.setHeaderText(null); styleDialog(confirm);
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        status.setText("Сохраняем тариф…");
        CompletableFuture.supplyAsync(() -> {
            try { return existing == null ? tariffApi.create(request) : tariffApi.update(existing.id(), request); }
            catch (Exception e) { throw new RuntimeException(e); }
        }).whenComplete((saved, error) -> Platform.runLater(() -> {
            if (error != null) status.setText("Не удалось сохранить тариф: " + rootMessage(error));
            else loadTariffs(cards, status, refresh, "Тариф сохранён");
        }));
    }

    private TextField input(String value) {
        TextField field = new TextField(Objects.toString(value, ""));
        field.setMaxWidth(Double.MAX_VALUE);
        return field;
    }

    private ComboBox<String> comboWithCurrent(List<String> options, String current) {
        List<String> values = new java.util.ArrayList<>(options);
        if (current != null && !values.contains(current)) values.add(current);
        ComboBox<String> combo = new ComboBox<>(FXCollections.observableArrayList(values));
        combo.setMaxWidth(Double.MAX_VALUE);
        if (current != null) combo.setValue(current);
        else if (!values.isEmpty()) combo.setValue(values.get(0));
        return combo;
    }

    private int tariffFormRow(GridPane form, int row, String label, javafx.scene.Node field) {
        Label caption = new Label(label); caption.getStyleClass().add("admin-muted");
        form.add(caption, 0, row); form.add(field, 1, row); GridPane.setHgrow(field, Priority.ALWAYS);
        return row + 1;
    }

    private static String number(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal decimal(TextField field) {
        if (field.getText() == null || field.getText().isBlank()) return null;
        return new BigDecimal(field.getText().trim().replace(',', '.'));
    }

    private static String emptyToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private void showAnalytics() {
        Label title = new Label("Аналитика заказов");
        title.getStyleClass().add("admin-section-title");
        Label description = new Label("Количество заказов по дате создания и итоговому статусу. Финансовые суммы не рассчитываются.");
        description.getStyleClass().add("admin-muted");
        ComboBox<Integer> period = new ComboBox<>(FXCollections.observableArrayList(7, 30, 90));
        period.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Integer days) { return days == null ? "" : "Последние " + days + " дней"; }
            @Override public Integer fromString(String text) { return null; }
        });
        period.getSelectionModel().select(Integer.valueOf(30));
        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");
        Label status = new Label();
        status.getStyleClass().add("admin-muted");
        HBox controls = new HBox(12, period, refresh, new Region(), status);
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(controls.getChildren().get(2), Priority.ALWAYS);

        List<DashboardMetric> metrics = List.of(
                createStatCard("Заказы", "—", "За выбранный период"),
                createStatCard("Завершённые", "—", "Статус COMPLETED"),
                createStatCard("Отменённые", "—", "Статус CANCELLED")
        );
        HBox metricRow = new HBox(16);
        for (DashboardMetric metric : metrics) {
            metricRow.getChildren().add(metric.card());
            HBox.setHgrow(metric.card(), Priority.ALWAYS);
        }
        TableView<AdminOrderDailyMetric> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Заказы за период не найдены"));
        addDailyColumn(table, "Дата", AdminOrderDailyMetric::day);
        addDailyColumn(table, "Всего заказов", m -> Long.toString(m.orders()));
        addDailyColumn(table, "Завершено", m -> Long.toString(m.completedOrders()));
        addDailyColumn(table, "Отменено", m -> Long.toString(m.cancelledOrders()));

        CategoryAxis xAxis = new CategoryAxis();
        xAxis.setLabel("Дата");
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel("Заказы");
        BarChart<String, Number> chart = new BarChart<>(xAxis, yAxis);
        chart.setTitle("Заказы по дням");
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setMinHeight(280);
        chart.setPrefHeight(320);

        Runnable reload = () -> loadAnalytics(table, chart, metrics, status, period.getValue());
        refresh.setOnAction(event -> reload.run());
        period.setOnAction(event -> reload.run());
        content.getChildren().addAll(title, description, controls, metricRow, chart, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        reload.run();
    }

    private void addDailyColumn(TableView<AdminOrderDailyMetric> table, String title,
                                java.util.function.Function<AdminOrderDailyMetric, String> value) {
        TableColumn<AdminOrderDailyMetric, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                value.apply(cell.getValue())));
        table.getColumns().add(column);
    }

    private void loadAnalytics(TableView<AdminOrderDailyMetric> table,
                               BarChart<String, Number> chart,
                               List<DashboardMetric> metrics, Label status, Integer days) {
        if (days == null) return;
        LocalDate to = LocalDate.now();
        LocalDate from = to.minusDays(days - 1L);
        status.setText("Загрузка аналитики…");
        metrics.forEach(metric -> metric.value().setText("…"));
        CompletableFuture.supplyAsync(() -> {
            try { return analyticsApi.summary(from, to); }
            catch (Exception error) { throw new RuntimeException(error); }
        }).whenComplete((summary, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.setText("Не удалось загрузить аналитику. Проверьте backend.");
                table.getItems().clear();
                chart.getData().clear();
                return;
            }
            showAnalyticsSummary(table, chart, metrics, status, summary);
        }));
    }

    private void showAnalyticsSummary(TableView<AdminOrderDailyMetric> table,
                                      BarChart<String, Number> chart,
                                      List<DashboardMetric> metrics, Label status,
                                      AdminAnalyticsSummary summary) {
        metrics.get(0).value().setText(Long.toString(summary.totalOrders()));
        metrics.get(1).value().setText(Long.toString(summary.completedOrders()));
        metrics.get(2).value().setText(Long.toString(summary.cancelledOrders()));
        table.setItems(FXCollections.observableArrayList(summary.dailyOrders()));
        XYChart.Series<String, Number> orders = new XYChart.Series<>();
        for (AdminOrderDailyMetric metric : summary.dailyOrders()) {
            orders.getData().add(new XYChart.Data<>(metric.day(), metric.orders()));
        }
        chart.getData().setAll(orders);
        status.setText("Период: " + summary.from() + " — " + summary.to());
    }

    private void showComplaints() {
        Label title = new Label("Жалобы");
        title.getStyleClass().add("admin-section-title");
        Label description = new Label("Очередь жалоб из PostgreSQL. Доступны только проверенные поля: номер, ID водителя, статус и дата.");
        description.getStyleClass().add("admin-muted");
        TextField search = new TextField();
        search.setPromptText("Номер жалобы или ID водителя");
        ComboBox<String> state = new ComboBox<>(FXCollections.observableArrayList(
                "Все статусы", "NEW", "IN_REVIEW"));
        state.getSelectionModel().selectFirst();
        Button find = new Button("Найти");
        find.getStyleClass().add("admin-primary-button");
        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");
        Label status = new Label();
        status.getStyleClass().add("admin-muted");
        HBox actions = new HBox(10, search, state, find, refresh, new Region(), status);
        HBox.setHgrow(actions.getChildren().get(4), Priority.ALWAYS);

        TableView<AdminComplaintSummary> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Жалобы не найдены"));
        addComplaintColumn(table, "№ жалобы", c -> Long.toString(c.id()));
        addComplaintColumn(table, "ID водителя", c -> Long.toString(c.driverId()));
        addComplaintColumn(table, "Статус", AdminComplaintSummary::status);
        addComplaintColumn(table, "Создана", c -> formatDateTime(c.createdAt()));
        int[] page = {0};
        Button previous = new Button("Назад");
        Button next = new Button("Далее");
        Label pageInfo = new Label();
        pageInfo.getStyleClass().add("admin-muted");
        HBox paging = new HBox(10, new Region(), previous, pageInfo, next);
        HBox.setHgrow(paging.getChildren().get(0), Priority.ALWAYS);
        Runnable reload = () -> loadComplaints(table, status, pageInfo, previous, next,
                search.getText(), "Все статусы".equals(state.getValue()) ? null : state.getValue(), page[0]);
        find.setOnAction(event -> { page[0] = 0; reload.run(); });
        search.setOnAction(event -> find.fire());
        state.setOnAction(event -> { page[0] = 0; reload.run(); });
        refresh.setOnAction(event -> reload.run());
        previous.setOnAction(event -> { if (page[0] > 0) { page[0]--; reload.run(); } });
        next.setOnAction(event -> { page[0]++; reload.run(); });
        content.getChildren().addAll(title, description, actions, table, paging);
        VBox.setVgrow(table, Priority.ALWAYS);
        reload.run();
    }

    private void addComplaintColumn(TableView<AdminComplaintSummary> table, String title,
                                    java.util.function.Function<AdminComplaintSummary, String> value) {
        TableColumn<AdminComplaintSummary, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(value.apply(cell.getValue())));
        if ("Статус".equals(title)) styleStatusColumn(column);
        table.getColumns().add(column);
    }

    private void loadComplaints(TableView<AdminComplaintSummary> table, Label status,
                                Label pageInfo, Button previous, Button next,
                                String search, String filter, int page) {
        status.setText("Загрузка жалоб…");
        previous.setDisable(true);
        next.setDisable(true);
        CompletableFuture.supplyAsync(() -> {
            try { return complaintApi.list(search, filter, page, 25); }
            catch (Exception error) { throw new RuntimeException(error); }
        }).whenComplete((result, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.setText("Не удалось загрузить жалобы. Проверьте backend.");
                table.getItems().clear();
                pageInfo.setText("");
                return;
            }
            table.setItems(FXCollections.observableArrayList(result.items()));
            status.setText("Всего: " + result.totalElements());
            pageInfo.setText(result.totalPages() == 0 ? "Страница 0 из 0"
                    : "Страница " + (result.page() + 1) + " из " + result.totalPages());
            previous.setDisable(result.page() == 0 || result.totalPages() == 0);
            next.setDisable(result.totalPages() == 0 || result.page() + 1 >= result.totalPages());
        }));
    }

    private void showSettings() {
        Label title = new Label("Настройки системы");
        title.getStyleClass().add("admin-section-title");
        Label description = new Label("Параметры и состояние Smart Taxi. Секреты и параметры безопасности не отображаются.");
        description.getStyleClass().add("admin-muted");
        description.setWrapText(true);
        Label status = new Label();
        status.getStyleClass().add("admin-muted");
        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");
        HBox actions = new HBox(12, new Region(), status, refresh);
        HBox.setHgrow(actions.getChildren().get(0), Priority.ALWAYS);
        VBox groups = new VBox(14);
        content.getChildren().addAll(title, description, actions, groups);
        VBox.setVgrow(groups, Priority.ALWAYS);
        refresh.setOnAction(event -> loadSettings(groups, status, refresh));
        loadSettings(groups, status, refresh);
    }

    private record SettingsLoadResult(List<AdminSettingKey> keys, AdminSystemInfo info) { }

    private void loadSettings(VBox groups, Label status, Button refresh) {
        refresh.setDisable(true);
        status.setText("Проверяем систему…");
        CompletableFuture.supplyAsync(() -> {
            try { return new SettingsLoadResult(settingsApi.listKeys(), settingsApi.systemInfo()); }
            catch (Exception error) { throw new RuntimeException(error); }
        }).whenComplete((result, error) -> Platform.runLater(() -> {
            refresh.setDisable(false);
            groups.getChildren().clear();
            if (error != null) {
                status.setText("Не удалось получить состояние системы");
                groups.getChildren().add(settingsCard("Информация о системе",
                        "Нет ответа от backend. Проверьте соединение и повторите обновление."));
                return;
            }
            List<String> safeKeys = result.keys().stream().map(AdminSettingKey::key)
                    .filter(SmartTaxiAdmin::isNonSecretSettingKey).toList();
            groups.getChildren().add(settingsCard("Системные параметры",
                    safeKeys.isEmpty()
                            ? "В system_settings нет подтверждённых несекретных ключей, которые приложение поддерживает для редактирования."
                            : "Ключи обнаружены: " + String.join(", ", safeKeys)
                                    + ". Значения и редактирование откроются только для параметров, которые реально использует backend."));
            groups.getChildren().add(settingsCard("Параметры симуляции",
                    "Скорость и сценарные параметры задаются конфигурацией приложения. Сейчас безопасный API для их сохранения отсутствует; выдуманные ключи не создаются."));
            groups.getChildren().add(settingsCard("Информация о системе",
                    "Backend: " + result.info().backendStatus()
                            + "\nPostgreSQL: " + result.info().databaseStatus()
                            + "\nВерсия: " + result.info().version()));
            status.setText("Состояние обновлено; секретные ключи исключены");
        }));
    }

    private VBox settingsCard(String heading, String description) {
        VBox card = new VBox(9);
        card.getStyleClass().add("admin-panel");
        card.setPadding(new Insets(18));
        Label title = new Label(heading); title.getStyleClass().add("admin-card-title");
        Label copy = new Label(description); copy.setWrapText(true); copy.getStyleClass().add("admin-muted");
        card.getChildren().addAll(title, copy);
        return card;
    }

    private static boolean isNonSecretSettingKey(String key) {
        if (key == null) return false;
        String normalized = key.toLowerCase(java.util.Locale.ROOT);
        return !(normalized.contains("secret") || normalized.contains("password")
                || normalized.contains("token") || normalized.contains("credential")
                || normalized.contains("jdbc") || normalized.contains("database"));
    }

    private void showTraffic() {
        Label intro = new Label("Автоматическая модель по локальному времени Бишкека и ручные события на участках дорожного графа.");
        intro.getStyleClass().add("admin-muted");

        Label status = new Label("Загрузка данных трафика…");
        status.getStyleClass().add("admin-muted");
        Label loaded = trafficMetric("—", "Участков на карте");
        Label heavy = trafficMetric("—", "Сильная загруженность");
        Label closed = trafficMetric("—", "Перекрыто");
        Label average = trafficMetric("—", "Средняя скорость, км/ч");
        Label manual = trafficMetric("—", "Активные ручные события");
        Label sims = trafficMetric("—", "Активные симуляции");


        GridPane metrics = new GridPane();
        metrics.setHgap(14);
        metrics.setVgap(14);

        for (int c = 0; c < 3; c++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(100.0 / 3);
            constraints.setHgrow(Priority.ALWAYS);
            metrics.getColumnConstraints().add(constraints);
        }

        Label[] metricLabels = {
                loaded, heavy, closed,
                average, manual, sims
        };

        for (int i = 0; i < metricLabels.length; i++) {
            Label metric = metricLabels[i];
            metrics.add(metric, i % 3, i / 3);
            GridPane.setHgrow(metric, Priority.ALWAYS);
        }
        trafficMap = new TaxiMapCanvas();
        trafficMap.setHeight(520);
        trafficMap.setHeight(520);
        StackPane mapHost=new StackPane(trafficMap);
        trafficMap.widthProperty().bind(mapHost.widthProperty());
        VBox mapCard = new VBox(10, new Label("Карта дорожного трафика"), mapHost,
                new Label("Легенда: свободно · умеренно · плотно · сильная пробка · закрыто. OSM © OpenStreetMap contributors"));
        mapCard.getStyleClass().add("admin-card");
        VBox.setVgrow(mapHost, Priority.ALWAYS);

        ComboBox<String> scenario = new ComboBox<>(FXCollections.observableArrayList(
                "AUTO", "NORMAL_WEEKDAY", "MORNING_PEAK", "DAYTIME", "EVENING_PEAK", "WEEKEND", "HEAVY_TRAFFIC"));
        scenario.setValue("AUTO");
        Button applyScenario = new Button("Применить сценарий");
        applyScenario.getStyleClass().add("admin-secondary-button");
        applyScenario.setOnAction(e -> CompletableFuture.runAsync(() -> {
            try { trafficApi.scenario(scenario.getValue()); Platform.runLater(() -> status.setText("Сценарий применён: " + scenario.getValue())); }
            catch (Exception ex) { Platform.runLater(() -> status.setText("Не удалось изменить сценарий: " + safeMessage(ex))); }
        }));
        ComboBox<TrafficSimulationRun> simulationRuns=new ComboBox<>(); simulationRuns.setMaxWidth(Double.MAX_VALUE);
        simulationRuns.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(TrafficSimulationRun run) { return run==null?"Выберите сохранённый запуск":("#"+run.id()+" · "+Objects.toString(run.name(),run.algorithmName())+" · "+run.status()+" · водителей "+run.driverCount()); }
            @Override public TrafficSimulationRun fromString(String text) { return null; }
        });
        Button showSimulationCars=new Button("Показать автомобили запуска"); showSimulationCars.getStyleClass().add("admin-secondary-button");
        showSimulationCars.setOnAction(e -> {
            TrafficSimulationRun run=simulationRuns.getValue();
            if(run==null){status.setText("Выберите сохранённый запуск симуляции.");return;}
            CompletableFuture.supplyAsync(()->{try{return trafficApi.simulationVehicles(run.id());}catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}})
                    .whenComplete((vehicles,error)->Platform.runLater(()->{
                        if(error!=null)status.setText("Не удалось получить координаты симуляции: "+safeMessage(error));
                        else {trafficMap.setDriverMarkers(vehicles);status.setText("На карте отображено автомобилей запуска: "+vehicles.size());}
                    }));
        });

        ComboBox<TrafficSegment> segment = new ComboBox<>();
        segment.setMaxWidth(Double.MAX_VALUE);
        segment.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(TrafficSegment v) {
                if (v == null) return "Выберите участок";
                String name = v.roadName() == null || v.roadName().isBlank() ? "Дорога OSM " + v.osmWayId() : v.roadName();
                String id = v.roadEdgeId() == null ? "без ID в road_edges" : "участок #" + v.roadEdgeId();
                return name + " · " + id + " · " + v.direction();
            }
            @Override public TrafficSegment fromString(String s) { return null; }
        });
        segment.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(TrafficSegment item, boolean empty) {
                super.updateItem(item,empty); setText(empty || item == null ? null : segment.getConverter().toString(item));
            }
        });
        segment.setButtonCell(new ListCell<>() {
            @Override protected void updateItem(TrafficSegment item, boolean empty) {
                super.updateItem(item,empty); setText(empty || item == null ? "Выберите дорожный участок" : segment.getConverter().toString(item));
            }
        });

        ComboBox<String> level = new ComboBox<>(FXCollections.observableArrayList("FREE","MODERATE","HEAVY","SEVERE","VERY_HEAVY"));
        level.setValue("HEAVY");
        TextField coefficient = new TextField("1.4"); coefficient.setPromptText("Коэффициент 1.0–3.0");
        TextField reason = new TextField(); reason.setPromptText("Причина события");
        TextField starts = new TextField(java.time.LocalDateTime.now().plusMinutes(1).withSecond(0).withNano(0).toString());
        TextField ends = new TextField(java.time.LocalDateTime.now().plusHours(1).withSecond(0).withNano(0).toString());
        CheckBox both = new CheckBox("Оба направления"); both.setSelected(true);
        CheckBox closedRoad = new CheckBox("Перекрыть участок");
        Button create = new Button("Создать событие"); create.getStyleClass().add("admin-primary-button");
        VBox events = new VBox(10);
        Button refresh = new Button("Обновить данные"); refresh.getStyleClass().add("admin-secondary-button");
        create.setOnAction(e -> {
            TrafficSegment selected = segment.getValue();
            if (selected == null || selected.roadEdgeId() == null) {
                status.setText("Выберите участок, сопоставленный с road_edges; OSM-сегмент без DB ID нельзя изменить вручную."); return;
            }
            try {
                double factor = Double.parseDouble(coefficient.getText().trim());
                java.time.Instant start = java.time.LocalDateTime.parse(starts.getText().trim()).atZone(java.time.ZoneId.of("Asia/Bishkek")).toInstant();
                java.time.Instant end = java.time.LocalDateTime.parse(ends.getText().trim()).atZone(java.time.ZoneId.of("Asia/Bishkek")).toInstant();
                Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Создать ручное событие для " + selected.roadName() + "?", ButtonType.CANCEL, ButtonType.OK);
                confirm.setHeaderText("Подтверждение события трафика");
                if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
                TrafficEventRequest request = new TrafficEventRequest(selected.roadEdgeId(), both.isSelected()?"BOTH":selected.direction(), level.getValue(), factor, start, end, reason.getText(), closedRoad.isSelected(), 0, true);
                CompletableFuture.runAsync(() -> {
                    try { trafficApi.create(request); Platform.runLater(() -> { status.setText("Событие сохранено в PostgreSQL"); loadTrafficPanel(status,loaded,heavy,closed,average,manual,sims,events,segment,simulationRuns); }); }
                    catch (Exception ex) { Platform.runLater(() -> status.setText("Не удалось сохранить событие: " + safeMessage(ex))); }
                });
            } catch (Exception ex) { status.setText("Проверьте дату (YYYY-MM-DDTHH:MM), коэффициент и причину."); }
        });

        GridPane editor = new GridPane(); editor.setHgap(10); editor.setVgap(10);
        editor.add(new Label("Дорожный участок"),0,0); editor.add(segment,1,0,3,1);
        editor.add(new Label("Уровень"),0,1); editor.add(level,1,1); editor.add(new Label("Коэффициент"),2,1); editor.add(coefficient,3,1);
        editor.add(new Label("Начало, местное время"),0,2); editor.add(starts,1,2); editor.add(new Label("Окончание"),2,2); editor.add(ends,3,2);
        editor.add(new Label("Причина"),0,3); editor.add(reason,1,3,3,1);
        HBox flags = new HBox(18,both,closedRoad,create); editor.add(flags,1,4,3,1);
        VBox scenarioCard = new VBox(8);
        Label scenarioTitle = new Label("Сценарий дорожного движения");
        scenarioTitle.setStyle("-fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold;");

        Label scenarioHint = new Label("Выберите профиль загруженности дорог");
        scenarioHint.getStyleClass().add("admin-muted");

        scenario.setMaxWidth(Double.MAX_VALUE);
        scenarioCard.getChildren().addAll(
                scenarioTitle,
                scenarioHint,
                new HBox(10, scenario, applyScenario)
        );
        scenarioCard.setPadding(new Insets(14));
        scenarioCard.setStyle(
                "-fx-background-color: #15233A;" +
                        "-fx-background-radius: 12;"
        );

        VBox eventsCard = new VBox(10);

        Label eventsTitle = new Label("Ручные события");
        eventsTitle.setStyle(
                "-fx-text-fill: white;" +
                        "-fx-font-size: 14px;" +
                        "-fx-font-weight: bold;"
        );

        Label eventsHint = new Label(
                "События на отдельных участках дороги: пробки и перекрытия."
        );
        eventsHint.getStyleClass().add("admin-muted");

        events.setPadding(new Insets(8));
        eventsCard.getChildren().addAll(eventsTitle, eventsHint, events);
        eventsCard.setPadding(new Insets(14));
        eventsCard.setStyle(
                "-fx-background-color: #15233A;" +
                        "-fx-background-radius: 12;"
        );

        VBox simulationCard = new VBox(10);

        Label simulationTitle = new Label("Сохранённые симуляции");
        simulationTitle.setStyle(
                "-fx-text-fill: white;" +
                        "-fx-font-size: 14px;" +
                        "-fx-font-weight: bold;"
        );

        Label simulationHint = new Label(
                "Выберите запуск, чтобы отобразить автомобили на карте."
        );
        simulationHint.getStyleClass().add("admin-muted");

        simulationRuns.setMaxWidth(Double.MAX_VALUE);

        HBox simulationActions = new HBox(10, simulationRuns, showSimulationCars);
        HBox.setHgrow(simulationRuns, Priority.ALWAYS);

        simulationCard.getChildren().addAll(
                simulationTitle,
                simulationHint,
                simulationActions
        );
        simulationCard.setPadding(new Insets(14));
        simulationCard.setStyle(
                "-fx-background-color: #15233A;" +
                        "-fx-background-radius: 12;"
        );

        editor.add(simulationCard, 0, 7, 4, 1);
        VBox controlCard = new VBox(14, new Label("Панель управления"), editor);
        controlCard.getStyleClass().add("admin-card");
        HBox top = new HBox(12, refresh, status); top.setAlignment(Pos.CENTER_LEFT);
        refresh.setOnAction(e -> loadTrafficPanel(status,loaded,heavy,closed,average,manual,sims,events,segment,simulationRuns));
        content.getChildren().addAll(intro,metrics,top,mapCard,controlCard);
        loadTrafficPanel(status,loaded,heavy,closed,average,manual,sims,events,segment,simulationRuns);
    }

    private Label trafficMetric(String value, String caption) {
        Label label = new Label(value + "\n" + caption);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinHeight(85);
        label.setWrapText(true);
        label.setAlignment(Pos.CENTER_LEFT);

        label.setStyle(
                "-fx-background-color: #1B2B46;" +
                        "-fx-background-radius: 14;" +
                        "-fx-border-color: #30435F;" +
                        "-fx-border-radius: 14;" +
                        "-fx-padding: 16;" +
                        "-fx-text-fill: #FFFFFF;" +
                        "-fx-font-size: 15px;" +
                        "-fx-font-weight: bold;"
        );

        return label;
    }

    private void loadTrafficPanel(Label status, Label loaded, Label heavy, Label closed,
                                  Label average, Label manual, Label sims, VBox events,
                                  ComboBox<TrafficSegment> segment,ComboBox<TrafficSimulationRun> simulationRuns) {
        status.setText("Обновление карты и статистики…");
        CompletableFuture.supplyAsync(() -> {
            try {
                TrafficSummary summary=trafficApi.summary();
                List<TrafficSegment> segments=trafficApi.segments();
                List<TrafficSimulationRun> runs;
                try { runs=trafficApi.simulations(); } catch(Exception ignored) { runs=List.of(); }
                List<TrafficEventView> rows;
                String eventError=null;
                try { rows=trafficApi.events(); }
                catch (Exception ex) { rows=List.of(); eventError=safeMessage(ex); }
                return new Object[]{summary,segments,rows,eventError,runs};
            }
            catch (Exception ex) { throw new java.util.concurrent.CompletionException(ex); }
        }).whenComplete((data,error) -> Platform.runLater(() -> {
            if (error != null) { status.setText("Ошибка API: " + safeMessage(error)); return; }
            TrafficSummary s=(TrafficSummary)data[0];
            @SuppressWarnings("unchecked") List<TrafficSegment> segments=(List<TrafficSegment>)data[1];
            @SuppressWarnings("unchecked") List<TrafficEventView> rows=(List<TrafficEventView>)data[2];
            @SuppressWarnings("unchecked") List<TrafficSimulationRun> runs=(List<TrafficSimulationRun>)data[4];
            loaded.setText(s.loadedSegments()+"\nУчастков на карте"); heavy.setText(s.heavySegments()+"\nСильная загруженность");
            closed.setText(s.closedSegments()+"\nПерекрыто"); average.setText(String.format(java.util.Locale.forLanguageTag("ru-RU"),"%.1f\nСредняя скорость, км/ч",s.averageEffectiveSpeedKmh()));
            manual.setText(s.activeManualEvents()+"\nАктивные ручные события"); sims.setText(s.activeSimulations()+"\nАктивные симуляции");
            List<TrafficSegment> selectableSegments = segments.stream()
                    .filter(v -> v.roadEdgeId() != null)
                    .limit(500)
                    .toList();

            segment.setItems(FXCollections.observableArrayList(selectableSegments));
            simulationRuns.setItems(FXCollections.observableArrayList(runs));
            events.getChildren().clear();
            if (data[3] instanceof String eventError) events.getChildren().add(new Label("Ручные события недоступны: " + eventError));
            else if (rows.isEmpty()) events.getChildren().add(new Label("Сохранённых ручных событий нет."));
            else for (TrafficEventView row:rows) {
                Label details=new Label("#"+row.id()+" · road_edges #"+row.roadEdgeId()+" · "+row.direction()+" · "+row.congestionLevel()+" × "+row.coefficient()+" · "+row.startsAt()+" — "+row.endsAt()+" · "+row.reason());
                details.setWrapText(true); Button edit=new Button("Изменить");
                edit.setOnAction(ev -> editTrafficEvent(row,segments,status,loaded,heavy,closed,average,manual,sims,events,segment,simulationRuns));
                Button history=new Button("История");
                history.setOnAction(ev -> showTrafficHistory(row.id(),status));
                Button toggle=new Button(row.enabled()?"Отключить":"Включить");
                toggle.setOnAction(ev -> CompletableFuture.runAsync(() -> { try { trafficApi.enable(row.id(),!row.enabled()); Platform.runLater(() -> loadTrafficPanel(status,loaded,heavy,closed,average,manual,sims,events,segment,simulationRuns)); } catch(Exception ex){Platform.runLater(() -> status.setText("Ошибка события: "+safeMessage(ex)));} }));
                HBox item=new HBox(12,details,edit,history,toggle); item.getStyleClass().add("admin-card"); events.getChildren().add(item);
            }
            status.setText("Автоматическая модель · сценарий "+s.scenario()+" · обновлено "+s.updatedAt());
        }));
    }

    private void editTrafficEvent(TrafficEventView row,List<TrafficSegment> segments,Label status,
                                  Label loaded,Label heavy,Label closed,Label average,Label manual,
                                  Label sims,VBox events,ComboBox<TrafficSegment> segmentCombo,
                                  ComboBox<TrafficSimulationRun> simulationRuns) {
        Dialog<TrafficEventRequest> dialog=new Dialog<>(); dialog.setTitle("Изменение события трафика");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,ButtonType.OK);
        ComboBox<TrafficSegment> road=new ComboBox<>(FXCollections.observableArrayList(segments.stream().filter(s->s.roadEdgeId()!=null).toList()));
        road.setConverter(segmentCombo.getConverter()); road.setButtonCell(segmentCombo.getButtonCell()); road.setMaxWidth(Double.MAX_VALUE);
        road.getItems().stream().filter(s->s.roadEdgeId()==row.roadEdgeId()).findFirst().ifPresent(road::setValue);
        ComboBox<String> level=new ComboBox<>(FXCollections.observableArrayList("FREE","MODERATE","HEAVY","SEVERE","VERY_HEAVY")); level.setValue(row.congestionLevel());
        ComboBox<String> direction=new ComboBox<>(FXCollections.observableArrayList("BOTH","NORTHBOUND","SOUTHBOUND","EASTBOUND","WESTBOUND")); direction.setValue(row.direction());
        TextField factor=new TextField(Double.toString(row.coefficient())); TextField reason=new TextField(row.reason());
        TextField from=new TextField(java.time.LocalDateTime.ofInstant(row.startsAt(),java.time.ZoneId.of("Asia/Bishkek")).withSecond(0).withNano(0).toString());
        TextField until=new TextField(java.time.LocalDateTime.ofInstant(row.endsAt(),java.time.ZoneId.of("Asia/Bishkek")).withSecond(0).withNano(0).toString());
        CheckBox closeRoad=new CheckBox("Перекрытие"); closeRoad.setSelected(row.closed()); CheckBox enabled=new CheckBox("Включено"); enabled.setSelected(row.enabled());
        GridPane grid=new GridPane(); grid.setHgap(10); grid.setVgap(10);
        grid.addRow(0,new Label("Участок"),road); grid.addRow(1,new Label("Направление"),direction); grid.addRow(2,new Label("Уровень"),level);
        grid.addRow(3,new Label("Коэффициент"),factor); grid.addRow(4,new Label("Начало"),from); grid.addRow(5,new Label("Окончание"),until);
        grid.addRow(6,new Label("Причина"),reason); grid.addRow(7,new Label("Состояние"),new HBox(12,closeRoad,enabled));
        dialog.getDialogPane().setContent(grid);
        dialog.setResultConverter(button -> {
            if(button!=ButtonType.OK)return null;
            try { return new TrafficEventRequest(road.getValue().roadEdgeId(),direction.getValue(),level.getValue(),Double.parseDouble(factor.getText().trim()),
                    java.time.LocalDateTime.parse(from.getText().trim()).atZone(java.time.ZoneId.of("Asia/Bishkek")).toInstant(),
                    java.time.LocalDateTime.parse(until.getText().trim()).atZone(java.time.ZoneId.of("Asia/Bishkek")).toInstant(),reason.getText(),closeRoad.isSelected(),row.priority(),enabled.isSelected()); }
            catch(Exception ex){throw new IllegalArgumentException("Проверьте участок, даты и коэффициент.");}
        });
        try {
            var result=dialog.showAndWait(); if(result.isEmpty()||result.get()==null)return;
            Alert confirm=new Alert(Alert.AlertType.CONFIRMATION,"Сохранить изменения события?",ButtonType.CANCEL,ButtonType.OK);
            if(confirm.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
            CompletableFuture.runAsync(()->{try{trafficApi.update(row.id(),result.get());Platform.runLater(()->loadTrafficPanel(status,loaded,heavy,closed,average,manual,sims,events,segmentCombo,simulationRuns));}
                catch(Exception ex){Platform.runLater(()->status.setText("Не удалось изменить событие: "+safeMessage(ex)));}});
        } catch(Exception ex){ status.setText("Не удалось прочитать форму: "+safeMessage(ex)); }
    }

    private void showTrafficHistory(long eventId,Label status) {
        CompletableFuture.supplyAsync(()->{try{return trafficApi.history(eventId);}catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}})
                .whenComplete((history,error)->Platform.runLater(()->{
                    if(error!=null){status.setText("История недоступна: "+safeMessage(error));return;}
                    String text=history.isEmpty()?"Изменений пока нет":history.stream().map(h->h.changedAt()+" · "+h.action()+" · ADMIN #"+h.actorUserId()+"\n"+Objects.toString(h.afterData(),""))
                            .collect(java.util.stream.Collectors.joining("\n\n"));
                    Alert alert=new Alert(Alert.AlertType.INFORMATION,text,ButtonType.OK); alert.setTitle("История события #"+eventId); alert.setHeaderText("Кто, когда и что изменил"); alert.getDialogPane().setPrefWidth(620); alert.showAndWait();
                }));
    }

    private static String safeMessage(Throwable error) {
        Throwable current=error; while(current.getCause()!=null) current=current.getCause();
        return current.getMessage()==null?current.getClass().getSimpleName():current.getMessage();
    }

    private void showDrivers() {
        Label title = new Label("Управление водителями");
        title.getStyleClass().add("admin-section-title");

        Label description = new Label(
                "Список зарегистрированных водителей и их автомобилей."
        );
        description.getStyleClass().add("admin-muted");

        Label count = new Label("Загрузка...");
        count.getStyleClass().add("admin-muted");

        TextField search = new TextField();
        search.setPromptText("Поиск по имени, телефону, госномеру");
        search.setPrefWidth(300);
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "Все статусы", "AVAILABLE", "OFFERED", "BUSY", "ON_BREAK", "OFFLINE", "SUSPENDED"));
        statusFilter.getSelectionModel().selectFirst();

        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");

        Button add = new Button("+ Добавить водителя");
        add.getStyleClass().add("admin-primary-button");

        Button details = new Button("Карточка водителя");
        details.getStyleClass().add("admin-secondary-button");
        details.setDisable(true);

        HBox actions = new HBox(10, search, statusFilter, details, new Region(), count, refresh, add);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actions.getChildren().get(3), Priority.ALWAYS);

        TableView<JsonNode> table = new TableView<>();
        table.setColumnResizePolicy(
                TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN
        );
        table.setPlaceholder(new Label("Водители не найдены"));

        addColumn(table, "ФИО", "fullName");
        addColumn(table, "Телефон", "phone");
        addColumn(table, "Статус", "status");
        addColumn(table, "Автомобиль", "brandModel");
        addColumn(table, "Госномер", "plateNumber");
        addColumn(table, "Класс", "vehicleClass");
        addColumn(table, "Рейтинг", "rating");
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldRow, newRow) ->
                details.setDisable(newRow == null));

        Runnable filterRows = () -> filterDrivers(table, search.getText(), statusFilter.getValue());
        search.textProperty().addListener((obs, oldText, newText) -> filterRows.run());
        statusFilter.setOnAction(event -> filterRows.run());
        details.setOnAction(event -> showDriverDetails(table.getSelectionModel().getSelectedItem()));

        content.getChildren().addAll(
                title, description, actions, table
        );
        VBox.setVgrow(table, Priority.ALWAYS);

        refresh.setOnAction(e -> loadDrivers(table, count));
        add.setOnAction(e -> showCreateDriverDialog(table, count));

        loadDrivers(table, count);
    }


    private void showDispatcher() {
        Label title = new Label("Диспетчерская");
        title.getStyleClass().add("admin-section-title");

        Label description = new Label(
                "Мониторинг водителей, автомобилей и актуальных GPS-позиций в реальном времени."
        );
        description.getStyleClass().add("admin-muted");

        Label status = new Label("Загрузка данных диспетчерской...");

        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");

        HBox toolbar = new HBox(12, status, new Region(), refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(toolbar.getChildren().get(1), Priority.ALWAYS);

        // Карта
        dispatcherMap = new TaxiMapCanvas();
        dispatcherMap.setHeight(520);

        StackPane mapHost = new StackPane(dispatcherMap);
        mapHost.setMinHeight(480);
        dispatcherMap.widthProperty().bind(mapHost.widthProperty());

        VBox mapCard = new VBox(
                10,
                new Label("Карта автомобилей"),
                mapHost,
                new Label("На карте отображаются только водители с актуальными GPS-координатами.")
        );

        mapCard.getStyleClass().add("admin-panel");
        mapCard.setPadding(new Insets(16));
        VBox.setVgrow(mapHost, Priority.ALWAYS);
        HBox.setHgrow(mapCard, Priority.ALWAYS);

        // Список водителей
        ListView<JsonNode> driverList = new ListView<>();
        driverList.setPrefWidth(330);
        driverList.setMinWidth(280);
        driverList.setPlaceholder(new Label("Водители не найдены"));

        driverList.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(JsonNode driver, boolean empty) {
                super.updateItem(driver, empty);

                if (empty || driver == null) {
                    setText(null);
                    setStyle("");
                    return;
                }

                String name = driver.path("fullName").asText("Без имени");
                String state = driver.path("status").asText("OFFLINE");
                String plate = driver.path("plateNumber").asText("Автомобиль не указан");
                String gps = dispatcherGpsText(driver);

                String color = switch (state.toUpperCase(java.util.Locale.ROOT)) {
                    case "AVAILABLE" -> "#64D9A0";
                    case "OFFERED" -> "#F0C674";
                    case "BUSY" -> "#78A9FF";
                    case "SUSPENDED" -> "#F18C91";
                    default -> "#A8B5C8";
                };

                setText(name + "\n"
                        + dispatcherStatusLabel(state)
                        + " · " + plate + "\n" + gps);

                setStyle("-fx-text-fill: " + color + "; -fx-padding: 10px;");
            }
        });

        VBox listCard = new VBox(10,
                new Label("Водители"),
                driverList
        );

        listCard.getStyleClass().add("admin-panel");
        listCard.setPadding(new Insets(16));
        listCard.setPrefWidth(350);
        VBox.setVgrow(driverList, Priority.ALWAYS);

        HBox mainArea = new HBox(16, mapCard, listCard);
        mainArea.setMinHeight(500);
        VBox.setVgrow(mainArea, Priority.ALWAYS);

        // Активные заказы
        Label ordersTitle = new Label("Активные заказы");
        ordersTitle.getStyleClass().add("admin-card-title");

        Label ordersStatus = new Label("Загрузка активных заказов...");
        ordersStatus.getStyleClass().add("admin-muted");

        TableView<AdminOrderSummary> activeOrders = new TableView<>();
        activeOrders.setColumnResizePolicy(
                TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN
        );
        activeOrders.setPrefHeight(220);
        activeOrders.setPlaceholder(new Label("Активных заказов нет"));

        TableColumn<AdminOrderSummary, String> orderId =
                new TableColumn<>("Заказ");

        orderId.setCellValueFactory(c ->
                new javafx.beans.property.SimpleStringProperty(
                        "#" + c.getValue().id()
                )
        );

        TableColumn<AdminOrderSummary, String> passenger =
                new TableColumn<>("Пассажир");

        passenger.setCellValueFactory(c ->
                new javafx.beans.property.SimpleStringProperty(
                        Objects.toString(c.getValue().passengerName(), "—")
                )
        );

        TableColumn<AdminOrderSummary, String> route =
                new TableColumn<>("Маршрут");

        route.setCellValueFactory(c ->
                new javafx.beans.property.SimpleStringProperty(
                        Objects.toString(c.getValue().pickupAddress(), "—")
                                + " → "
                                + Objects.toString(
                                c.getValue().destinationAddress(), "—"
                        )
                )
        );

        TableColumn<AdminOrderSummary, String> orderState =
                new TableColumn<>("Статус");

        orderState.setCellValueFactory(c ->
                new javafx.beans.property.SimpleStringProperty(
                        dispatcherOrderStatusLabel(c.getValue().status())
                )
        );

        TableColumn<AdminOrderSummary, String> fare =
                new TableColumn<>("Стоимость");

        fare.setCellValueFactory(c ->
                new javafx.beans.property.SimpleStringProperty(
                        c.getValue().estimatedFare() == null
                                ? "—"
                                : c.getValue().estimatedFare().toPlainString()
                                  + " "
                                  + Objects.toString(
                                c.getValue().currency(), ""
                        )
                )
        );

        activeOrders.getColumns().addAll(
                orderId,
                passenger,
                route,
                orderState,
                fare
        );

        VBox ordersCard = new VBox(
                10,
                ordersTitle,
                ordersStatus,
                activeOrders
        );

        ordersCard.getStyleClass().add("admin-panel");
        ordersCard.setPadding(new Insets(16));
        VBox.setVgrow(activeOrders, Priority.ALWAYS);

        // Подробности водителя
        VBox details = new VBox(8);
        details.getStyleClass().add("admin-panel");
        details.setPadding(new Insets(16));

        details.getChildren().add(
                new Label("Выберите водителя для просмотра подробностей")
        );

        driverList.getSelectionModel()
                .selectedItemProperty()
                .addListener((obs, oldDriver, newDriver) ->
                        showDispatcherDetails(newDriver, details)
                );

        content.getChildren().addAll(
                title,
                description,
                toolbar,
                mainArea,
                ordersCard,
                details
        );

        VBox.setVgrow(mainArea, Priority.ALWAYS);

        // Ручное обновление
        refresh.setOnAction(event -> {
            refreshDispatcher(driverList, status, details, dispatcherMap);
            refreshDispatcherOrders(activeOrders, ordersStatus);
        });

        // Автоматическое обновление каждые 5 секунд
        TaxiMapCanvas currentMap = dispatcherMap;

        dispatcherRefreshTimer = new Timeline(
                new KeyFrame(Duration.seconds(5), event -> {
                    refreshDispatcher(
                            driverList,
                            status,
                            details,
                            currentMap
                    );

                    refreshDispatcherOrders(activeOrders, ordersStatus);
                })
        );

        dispatcherRefreshTimer.setCycleCount(Timeline.INDEFINITE);
        dispatcherRefreshTimer.play();

        refreshDispatcher(driverList, status, details, currentMap);
        refreshDispatcherOrders(activeOrders, ordersStatus);
    }
    private void refreshDispatcherOrders(
            TableView<AdminOrderSummary> table,
            Label status
    ) {
        if (dispatcherOrdersRefreshInFlight) {
            return;
        }

        dispatcherOrdersRefreshInFlight = true;
        status.setText("Обновление заказов...");

        CompletableFuture.supplyAsync(() -> {
            try {
                return orderApi.list("", null, 0, 100);
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).whenComplete((response, error) -> Platform.runLater(() -> {
            dispatcherOrdersRefreshInFlight = false;

            if (error != null) {
                status.setText("Ошибка загрузки заказов: " + safeMessage(error));
                return;
            }

            List<AdminOrderSummary> activeOrders = response.items()
                    .stream()
                    .filter(order ->
                            "DRIVER_ASSIGNED".equals(order.status())
                                    || "DRIVER_ARRIVED".equals(order.status())
                                    || "IN_PROGRESS".equals(order.status()))
                    .toList();

            table.getItems().setAll(activeOrders);

            status.setText("Активных заказов: " + activeOrders.size());
        }));
    }
    private String dispatcherOrderStatusLabel(String status) {

        return switch (
                Objects.toString(status, "")
                        .toUpperCase(java.util.Locale.ROOT)
                ) {
            case "DRIVER_ASSIGNED" -> "Водитель назначен";
            case "DRIVER_ARRIVED" -> "Водитель ожидает";
            case "IN_PROGRESS" -> "В поездке";
            case "COMPLETED" -> "Завершён";
            case "CANCELLED" -> "Отменён";
            case "NO_DRIVERS" -> "Нет водителей";
            default -> "Неизвестен";
        };
    }

    private void refreshDispatcher(
            ListView<JsonNode> driverList,
            Label status,
            VBox details,
            TaxiMapCanvas map
    ) {
        if (dispatcherRefreshInFlight || dispatcherMap != map) {
            return;
        }

        dispatcherRefreshInFlight = true;

        CompletableFuture.supplyAsync(() -> {
            try {
                return dispatcherApi.getDrivers();
            } catch (Exception ex) {
                throw new java.util.concurrent.CompletionException(ex);
            }
        }).whenComplete((drivers, error) -> Platform.runLater(() -> {
            if (dispatcherMap != map) {
                return;
            }

            dispatcherRefreshInFlight = false;

            if (error != null) {
                status.setText("Ошибка загрузки: " + safeMessage(error));
                return;
            }

            Long selectedId = null;
            JsonNode selected = driverList.getSelectionModel().getSelectedItem();
            if (selected != null && selected.hasNonNull("userId")) {
                selectedId = selected.path("userId").asLong();
            }

            driverList.getItems().setAll(drivers);

            JsonNode selectedDriver = null;
            if (selectedId != null) {
                for (JsonNode driver : drivers) {
                    if (driver.path("userId").asLong(-1) == selectedId) {
                        selectedDriver = driver;
                        break;
                    }
                }
            }

            if (selectedDriver != null) {
                driverList.getSelectionModel().select(selectedDriver);
            } else if (!drivers.isEmpty()) {
                driverList.getSelectionModel().selectFirst();
            } else {
                details.getChildren().setAll(new Label("Водителей пока нет"));
            }

            List<DriverMapMarker> markers = drivers.stream()
                    .filter(driver -> isDispatcherGpsFresh(driver))
                    .filter(driver -> {
                        String state = driver.path("status").asText("OFFLINE");
                        return List.of("AVAILABLE", "OFFERED", "BUSY").contains(
                                state.toUpperCase(java.util.Locale.ROOT)
                        );
                    })
                    .map(driver -> {
                        DriverStatus driverStatus;
                        try {
                            driverStatus = DriverStatus.valueOf(
                                    driver.path("status").asText("OFFLINE")
                                            .toUpperCase(java.util.Locale.ROOT)
                            );
                        } catch (IllegalArgumentException ex) {
                            driverStatus = DriverStatus.OFFLINE;
                        }

                        return new DriverMapMarker(
                                driver.path("driverProfileId").asLong(),
                                driver.path("latitude").asDouble(),
                                driver.path("longitude").asDouble(),
                                driverStatus
                        );
                    })
                    .toList();

            map.setDriverMarkers(markers);

            long freshGps = drivers.stream()
                    .filter(this::isDispatcherGpsFresh)
                    .count();

            status.setText(
                    "Водителей: " + drivers.size()
                            + " · Актуальный GPS: " + freshGps
                            + " · На карте: " + markers.size()
            );
        }));
    }

    private boolean isDispatcherGpsFresh(JsonNode driver) {
        return driver.path("latitude").isNumber()
                && driver.path("longitude").isNumber();
    }

    private String dispatcherStatusLabel(String status) {
        return switch (status == null ? "" : status.toUpperCase(java.util.Locale.ROOT)) {
            case "AVAILABLE" -> "Свободен";
            case "OFFERED" -> "Получен заказ";
            case "BUSY" -> "Выполняет заказ";
            case "OFFLINE" -> "Не в сети";
            case "SUSPENDED" -> "Доступ ограничен";
            default -> "Статус не определён";
        };
    }

    private String dispatcherGpsText(JsonNode driver) {
        if (!driver.path("latitude").isNumber()) {
            return "Позиция: нет данных";
        }
        String src = driver.path("locationSource").asText("");
        String label = "GPS".equalsIgnoreCase(src) ? "GPS"
                : "MANUAL".equalsIgnoreCase(src) ? "указано вручную" : "источник не указан";
        return "Местоположение (" + label + "): "
                + (driver.path("locationStale").asBoolean(true) ? "данные устарели" : "данные актуальны");
    }

    private void showDispatcherDetails(JsonNode driver, VBox details) {
        details.getChildren().clear();

        if (driver == null) {
            details.getChildren().add(new Label("Выберите водителя"));
            return;
        }

        Label name = new Label(driver.path("fullName").asText("Без имени"));
        name.getStyleClass().add("admin-card-title");

        String vehicle = (
                driver.path("brand").asText("") + " "
                        + driver.path("model").asText("")
        ).trim();

        if (vehicle.isBlank()) {
            vehicle = "Автомобиль не указан";
        }

        String gpsDetails = dispatcherGpsText(driver);
        String coordinates = driver.path("latitude").isNumber()
                && driver.path("longitude").isNumber()
                ? driver.path("latitude").asText() + ", "
                    + driver.path("longitude").asText()
                : "Нет координат";

        String recordedAt = driver.path("locationRecordedAt").asText("Нет данных");

        Label information = new Label(
                "Статус: " + dispatcherStatusLabel(driver.path("status").asText("OFFLINE"))
                        + "\nТелефон: " + driver.path("phone").asText("—")
                        + "\nАвтомобиль: " + vehicle
                        + "\nГосномер: " + driver.path("plateNumber").asText("—")
                        + "\nЦвет: " + driver.path("color").asText("—")
                        + "\nКласс: " + driver.path("vehicleClass").asText("—")
                        + "\nРейтинг: " + driver.path("rating").asText("—")
                        + "\nЗавершено заказов: " + driver.path("completedOrders").asText("0")
                        + "\nМестоположение: " + gpsDetails
                        + "\nКоординаты: " + coordinates
                        + "\nПоследнее обновление местоположения: " + recordedAt
        );
        information.setWrapText(true);

        details.getChildren().addAll(name, information);
    }

    private void showPassengers() {
        Label title = new Label("Пассажиры");
        title.getStyleClass().add("admin-section-title");
        Label description = new Label("Список пассажиров из базы Smart Taxi.");
        description.getStyleClass().add("admin-muted");
        Label status = new Label();
        status.getStyleClass().add("admin-muted");

        TextField search = new TextField();
        search.setPromptText("Поиск по имени, телефону или email");
        search.setPrefWidth(340);
        Button find = new Button("Найти");
        find.getStyleClass().add("admin-primary-button");
        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");
        HBox actions = new HBox(10, search, find, refresh, new Region(), status);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actions.getChildren().get(3), Priority.ALWAYS);

        TableView<AdminPassengerSummary> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Пассажиры не найдены"));
        TableColumn<AdminPassengerSummary, String> id = new TableColumn<>("ID");
        id.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                Long.toString(cell.getValue().id())));
        TableColumn<AdminPassengerSummary, String> name = new TableColumn<>("ФИО");
        name.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().fullName()));
        TableColumn<AdminPassengerSummary, String> phone = new TableColumn<>("Телефон");
        phone.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().phone()));
        TableColumn<AdminPassengerSummary, String> email = new TableColumn<>("Email");
        email.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().email() == null || cell.getValue().email().isBlank()
                        ? "—" : cell.getValue().email()));
        TableColumn<AdminPassengerSummary, String> registered = new TableColumn<>("Регистрация");
        registered.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                formatDateTime(cell.getValue().registeredAt())));
        table.getColumns().addAll(id, name, phone, email, registered);
        setColumnWidth(id, 72, 60);
        setColumnWidth(name, 230, 170);
        setColumnWidth(phone, 180, 140);
        setColumnWidth(email, 280, 180);
        setColumnWidth(registered, 180, 145);
        setTooltip(name);
        setTooltip(email);

        Button details = new Button("Карточка пассажира");
        details.getStyleClass().add("admin-secondary-button");
        details.setDisable(true);
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, newValue) -> details.setDisable(newValue == null));

        int[] page = {0};
        Button previous = new Button("Назад");
        Button next = new Button("Далее");
        Label pageInfo = new Label();
        pageInfo.getStyleClass().add("admin-muted");
        HBox paging = new HBox(10, details, new Region(), previous, pageInfo, next);
        paging.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(paging.getChildren().get(1), Priority.ALWAYS);

        Runnable reload = () -> loadPassengers(table, status, pageInfo, previous, next,
                search.getText(), page[0]);
        find.setOnAction(event -> {
            page[0] = 0;
            reload.run();
        });
        search.setOnAction(event -> find.fire());
        refresh.setOnAction(event -> reload.run());
        previous.setOnAction(event -> {
            if (page[0] > 0) {
                page[0]--;
                reload.run();
            }
        });
        next.setOnAction(event -> {
            page[0]++;
            reload.run();
        });
        details.setOnAction(event -> {
            AdminPassengerSummary selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) loadPassengerDetails(selected.id(), status);
        });

        content.getChildren().addAll(title, description, actions, table, paging);
        VBox.setVgrow(table, Priority.ALWAYS);
        reload.run();
    }

    private void loadPassengers(
            TableView<AdminPassengerSummary> table,
            Label status,
            Label pageInfo,
            Button previous,
            Button next,
            String search,
            int page
    ) {
        status.setText("Загрузка пассажиров…");
        previous.setDisable(true);
        next.setDisable(true);
        CompletableFuture.supplyAsync(() -> {
            try {
                return passengerApi.list(search, page, 25);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((result, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.setText("Не удалось загрузить пассажиров. Проверьте backend.");
                pageInfo.setText("");
                table.getItems().clear();
                return;
            }
            table.setItems(FXCollections.observableArrayList(result.items()));
            status.setText("Всего: " + result.totalElements());
            pageInfo.setText(result.totalPages() == 0
                    ? "Страница 0 из 0"
                    : "Страница " + (result.page() + 1) + " из " + result.totalPages());
            previous.setDisable(result.page() == 0 || result.totalPages() == 0);
            next.setDisable(result.totalPages() == 0 || result.page() + 1 >= result.totalPages());
        }));
    }

    private void loadPassengerDetails(long id, Label status) {
        status.setText("Загрузка карточки…");
        CompletableFuture.supplyAsync(() -> {
            try {
                return Map.entry(passengerApi.get(id), passengerApi.recentOrders(id, 10));
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((details, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.setText("Не удалось загрузить карточку пассажира.");
                return;
            }
            AdminPassengerSummary passenger = details.getKey();
            status.setText("Данные обновлены");
            Alert card = new Alert(Alert.AlertType.INFORMATION);
            card.setTitle("Карточка пассажира");
            card.setHeaderText(passenger.fullName());
            String history = details.getValue().isEmpty() ? "Заказов пока нет"
                    : details.getValue().stream().map(order -> "№" + order.id() + " · "
                            + order.status() + " · " + formatDateTime(order.createdAt()))
                            .collect(java.util.stream.Collectors.joining("\n"));
            card.setContentText("ID: " + passenger.id()
                    + "\nТелефон: " + passenger.phone()
                    + "\nEmail: " + (passenger.email() == null ? "—" : passenger.email())
                    + "\nРегистрация: " + (passenger.registeredAt() == null
                    ? "—" : formatDateTime(passenger.registeredAt()))
                    + "\n\nПоследние заказы (до 10):\n" + history);
            styleDialog(card);
            card.showAndWait();
        }));
    }

    private String orderStatusLabel(String status) {
        return switch (status == null ? "" : status.toUpperCase(java.util.Locale.ROOT)) {
            case "CREATED" -> "Создан";
            case "SEARCHING" -> "Поиск водителя";
            case "DRIVER_ASSIGNED" -> "Водитель назначен";
            case "ACCEPTED" -> "Заказ принят";
            case "ARRIVED" -> "Водитель прибыл";
            case "IN_PROGRESS" -> "Поездка выполняется";
            case "COMPLETED" -> "Завершён";
            case "CANCELLED" -> "Отменён";
            case "NO_DRIVER_FOUND" -> "Водитель не найден";
            default -> status == null || status.isBlank()
                    ? "Статус не указан" : status;
        };
    }

    private void configureOrderStatusFilter(ComboBox<String> filter) {
        filter.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null :
                        "Все статусы".equals(item) ? item : orderStatusLabel(item));
            }
        });
        filter.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null :
                        "Все статусы".equals(item) ? item : orderStatusLabel(item));
            }
        });
    }

    private void showOrders() {
        Label title = new Label("Заказы");
        title.getStyleClass().add("admin-section-title");
        Label description = new Label("Просмотр заказов, этапов поездок и сведений о пассажирах.");
        description.getStyleClass().add("admin-muted");
        Label status = new Label();
        status.getStyleClass().add("admin-muted");

        TextField search = new TextField();
        search.setPromptText("Поиск: номер, пассажир или адрес");
        search.setPrefWidth(330);
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "Все статусы", "CREATED", "SEARCHING", "DRIVER_ASSIGNED", "ACCEPTED",
                "ARRIVED", "IN_PROGRESS", "COMPLETED", "CANCELLED", "NO_DRIVER_FOUND"));
        statusFilter.getSelectionModel().selectFirst();
        configureOrderStatusFilter(statusFilter);
        Button find = new Button("Найти");
        find.getStyleClass().add("admin-primary-button");
        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("admin-secondary-button");
        HBox actions = new HBox(10, search, statusFilter, find, refresh, new Region(), status);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actions.getChildren().get(4), Priority.ALWAYS);

        TableView<AdminOrderSummary> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Заказы не найдены"));
        TableColumn<AdminOrderSummary, String> id = new TableColumn<>("№");
        id.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                Long.toString(cell.getValue().id())));
        TableColumn<AdminOrderSummary, String> state = new TableColumn<>("Статус");
        state.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                orderStatusLabel(cell.getValue().status())));
        styleStatusColumn(state);
        TableColumn<AdminOrderSummary, String> passenger = new TableColumn<>("Пассажир");
        passenger.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().passengerName()));
        TableColumn<AdminOrderSummary, String> pickup = new TableColumn<>("Откуда");
        pickup.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().pickupAddress()));
        TableColumn<AdminOrderSummary, String> destination = new TableColumn<>("Куда");
        destination.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().destinationAddress()));
        TableColumn<AdminOrderSummary, String> fare = new TableColumn<>("Предварительная стоимость");
        fare.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                cell.getValue().estimatedFare().toPlainString() + " " + cell.getValue().currency()));
        TableColumn<AdminOrderSummary, String> created = new TableColumn<>("Создан");
        created.setCellValueFactory(cell -> new javafx.beans.property.SimpleStringProperty(
                formatDateTime(cell.getValue().createdAt())));
        table.getColumns().addAll(id, state, passenger, pickup, destination, fare, created);
        setColumnWidth(id, 68, 58);
        setColumnWidth(state, 142, 120);
        setColumnWidth(passenger, 178, 140);
        setColumnWidth(pickup, 245, 175);
        setColumnWidth(destination, 245, 175);
        setColumnWidth(fare, 140, 110);
        setColumnWidth(created, 155, 130);
        setTooltip(pickup);
        setTooltip(destination);
        setTooltip(passenger);

        Button details = new Button("Карточка заказа");
        details.getStyleClass().add("admin-secondary-button");
        details.setDisable(true);
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, newValue) -> details.setDisable(newValue == null));

        int[] page = {0};
        Button previous = new Button("Назад");
        Button next = new Button("Далее");
        Label pageInfo = new Label();
        pageInfo.getStyleClass().add("admin-muted");
        HBox paging = new HBox(10, details, new Region(), previous, pageInfo, next);
        paging.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(paging.getChildren().get(1), Priority.ALWAYS);

        Runnable reload = () -> loadOrders(table, status, pageInfo, previous, next,
                search.getText(), statusFilter.getValue(), page[0]);
        find.setOnAction(event -> {
            page[0] = 0;
            reload.run();
        });
        search.setOnAction(event -> find.fire());
        statusFilter.setOnAction(event -> {
            page[0] = 0;
            reload.run();
        });
        refresh.setOnAction(event -> reload.run());
        previous.setOnAction(event -> {
            if (page[0] > 0) {
                page[0]--;
                reload.run();
            }
        });
        next.setOnAction(event -> {
            page[0]++;
            reload.run();
        });
        details.setOnAction(event -> {
            AdminOrderSummary selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) loadOrderDetails(selected.id(), status);
        });

        content.getChildren().addAll(title, description, actions, table, paging);
        VBox.setVgrow(table, Priority.ALWAYS);
        reload.run();
    }

    private void loadOrders(
            TableView<AdminOrderSummary> table,
            Label status,
            Label pageInfo,
            Button previous,
            Button next,
            String search,
            String selectedStatus,
            int page
    ) {
        status.setText("Загрузка заказов…");
        previous.setDisable(true);
        next.setDisable(true);
        String filter = "Все статусы".equals(selectedStatus) ? null : selectedStatus;
        CompletableFuture.supplyAsync(() -> {
            try {
                return orderApi.list(search, filter, page, 25);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((result, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.setText("Не удалось загрузить заказы. Проверьте backend.");
                pageInfo.setText("");
                table.getItems().clear();
                return;
            }
            table.setItems(FXCollections.observableArrayList(result.items()));
            status.setText("Всего: " + result.totalElements());
            pageInfo.setText(result.totalPages() == 0 ? "Страница 0 из 0"
                    : "Страница " + (result.page() + 1) + " из " + result.totalPages());
            previous.setDisable(result.page() == 0 || result.totalPages() == 0);
            next.setDisable(result.totalPages() == 0 || result.page() + 1 >= result.totalPages());
        }));
    }

    private void loadOrderDetails(long id, Label status) {
        status.setText("Загрузка карточки заказа…");
        CompletableFuture.supplyAsync(() -> {
            try {
                return orderApi.get(id);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((order, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.setText("Не удалось загрузить карточку заказа.");
                return;
            }
            status.setText("Данные обновлены");
            Alert card = new Alert(Alert.AlertType.INFORMATION);
            card.setTitle("Карточка заказа №" + order.id());
            card.setHeaderText("Статус: " + orderStatusLabel(order.status()));
            card.setContentText("Пассажир: " + order.passengerName()
                    + " (ID " + order.passengerId() + ")"
                    + "\nТелефон: " + order.passengerPhone()
                    + "\nТариф: " + order.tariffName() + " (" + order.tariffCode() + ")"
                    + "\nОткуда: " + order.pickupAddress()
                    + "\nКоординаты места подачи: " + order.pickupLatitude() + ", " + order.pickupLongitude()
                    + "\nКуда: " + order.destinationAddress()
                    + "\nКоординаты места назначения: " + order.destinationLatitude() + ", " + order.destinationLongitude()
                    + "\nРасстояние поездки: " + order.estimatedDistanceKm() + " км"
                    + "\nПримерное время поездки: " + order.estimatedDurationMinutes() + " мин"
                    + "\nПредварительная стоимость: " + order.estimatedFare() + " " + order.currency()
                    + "\nПовышение цены из-за спроса: " + order.demandCoefficient()
                    + "\nСоздан: " + formatDateTime(order.createdAt())
                    + "\nПринят: " + formatDateTime(order.acceptedAt())
                    + "\nОтменён: " + formatDateTime(order.cancelledAt()));
            styleDialog(card);
            card.showAndWait();
        }));
    }

    private void addColumn(
            TableView<JsonNode> table,
            String title,
            String field
    ) {
        TableColumn<JsonNode, String> column =
                new TableColumn<>(title);

        column.setCellValueFactory(data -> {
            JsonNode driver = data.getValue();

            String value;

            if (field.equals("brandModel")) {
                String brand = driver.path("brand").asText("");
                String model = driver.path("model").asText("");
                value = (brand + " " + model).trim();
            } else if (field.equals("rating")) {
                value = driver.path("rating").isMissingNode()
                        ? "—"
                        : driver.path("rating").asText();
            } else {
                value = driver.path(field).asText("—");
            }

            return new javafx.beans.property.SimpleStringProperty(
                    value.isBlank() ? "—" : value
            );
        });

        table.getColumns().add(column);
        if ("status".equals(field)) styleStatusColumn(column);
    }

    private void loadDrivers(
            TableView<JsonNode> table,
            Label count
    ) {
        count.setText("Загрузка водителей...");

        CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return driverApi.getDrivers();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                })
                .whenComplete((drivers, error) ->
                        Platform.runLater(() -> {
                            if (error != null) {
                                count.setText("Ошибка загрузки");
                                showError(
                                        "Не удалось загрузить водителей",
                                        error.getMessage()
                                );
                                return;
                            }

                            table.setItems(
                                    FXCollections.observableArrayList(drivers)
                            );
                            table.setUserData(drivers);

                            count.setText(
                                    "Всего водителей: " + drivers.size()
                            );
                        })
                );
    }

    private void filterDrivers(TableView<JsonNode> table, String searchText, String selectedStatus) {
        Object stored = table.getUserData();
        if (!(stored instanceof List<?> rows)) return;
        String query = searchText == null ? "" : searchText.trim().toLowerCase(java.util.Locale.ROOT);
        String status = "Все статусы".equals(selectedStatus) ? "" : Objects.toString(selectedStatus, "");
        List<JsonNode> filtered = rows.stream()
                .filter(JsonNode.class::isInstance)
                .map(JsonNode.class::cast)
                .filter(driver -> status.isEmpty() || status.equalsIgnoreCase(driver.path("status").asText()))
                .filter(driver -> query.isEmpty() || List.of(
                        driver.path("fullName").asText(""), driver.path("phone").asText(""),
                        driver.path("plateNumber").asText(""), driver.path("brand").asText(""),
                        driver.path("model").asText("")).stream()
                        .anyMatch(value -> value.toLowerCase(java.util.Locale.ROOT).contains(query)))
                .toList();
        table.setItems(FXCollections.observableArrayList(filtered));
    }

    private void showDriverDetails(JsonNode driver) {
        if (driver == null) return;
        String car = (driver.path("brand").asText("") + " " + driver.path("model").asText("")).trim();
        Alert card = new Alert(Alert.AlertType.INFORMATION);
        card.setTitle("Карточка водителя");
        card.setHeaderText(driver.path("fullName").asText("Водитель"));
        card.setContentText("Телефон: " + driver.path("phone").asText("—")
                + "\nСтатус: " + driver.path("status").asText("—")
                + "\nАвтомобиль: " + (car.isBlank() ? "—" : car)
                + "\nГосномер: " + driver.path("plateNumber").asText("—")
                + "\nКласс: " + driver.path("vehicleClass").asText("—")
                + "\nРейтинг: " + driver.path("rating").asText("—"));
        styleDialog(card);
        card.showAndWait();
    }

    private void showCreateDriverDialog(
            TableView<JsonNode> table,
            Label count
    ) {
        Dialog<Map<String, Object>> dialog = new Dialog<>();
        dialog.setTitle("Добавление водителя");
        dialog.setHeaderText("Новая учётная запись водителя");

        ButtonType saveType = new ButtonType(
                "Создать",
                ButtonBar.ButtonData.OK_DONE
        );

        dialog.getDialogPane().getButtonTypes().addAll(
                saveType,
                ButtonType.CANCEL
        );
        styleDialog(dialog);

        TextField fullName = new TextField();
        fullName.setPromptText("Например: Иван Иванов");

        TextField phone = new TextField();
        phone.setPromptText("+996555123456");

        PasswordField password = new PasswordField();
        password.setPromptText("Минимум 8 символов");

        TextField brand = new TextField();
        brand.setPromptText("Toyota");

        TextField model = new TextField();
        model.setPromptText("Camry");

        TextField color = new TextField();
        color.setPromptText("Белый");

        TextField plate = new TextField();
        plate.setPromptText("01 KG 123 ABC");

        ComboBox<String> vehicleClass = new ComboBox<>(
                FXCollections.observableArrayList(
                        "ECONOMY", "COMFORT", "BUSINESS", "MINIVAN"
                )
        );
        vehicleClass.setPromptText("Выберите класс");
        vehicleClass.setMaxWidth(Double.MAX_VALUE);

        TextField fuel = new TextField("8.0");
        fuel.setPromptText("Расход на 100 км");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));

        addFormRow(grid, 0, "ФИО:", fullName);
        addFormRow(grid, 1, "Телефон:", phone);
        addFormRow(grid, 2, "Пароль:", password);
        addFormRow(grid, 3, "Марка:", brand);
        addFormRow(grid, 4, "Модель:", model);
        addFormRow(grid, 5, "Цвет:", color);
        addFormRow(grid, 6, "Госномер:", plate);
        addFormRow(grid, 7, "Класс:", vehicleClass);
        addFormRow(grid, 8, "Расход топлива:", fuel);

        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(button -> {
            if (button != saveType) {
                return null;
            }

            Map<String, Object> data = new HashMap<>();
            data.put("fullName", fullName.getText().trim());
            data.put("phone", phone.getText().trim());
            data.put("password", password.getText());
            data.put("brand", brand.getText().trim());
            data.put("model", model.getText().trim());
            data.put("color", color.getText().trim());
            data.put("plateNumber", plate.getText().trim());
            data.put("vehicleClass", vehicleClass.getValue());

            try {
                data.put(
                        "fuelConsumption",
                        new BigDecimal(fuel.getText().trim())
                );
            } catch (Exception e) {
                throw new IllegalArgumentException(
                        "Расход топлива должен быть числом"
                );
            }

            return data;
        });

        dialog.showAndWait().ifPresent(data -> {
            try {
                if (data.values().stream().anyMatch(
                        value -> value == null || value.toString().isBlank()
                )) {
                    showError(
                            "Не все поля заполнены",
                            "Заполни все поля формы."
                    );
                    return;
                }
            } catch (Exception e) {
                showError("Ошибка формы", e.getMessage());
                return;
            }

            CompletableFuture
                    .supplyAsync(() -> {
                        try {
                            return driverApi.createDriver(data);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .whenComplete((created, error) ->
                            Platform.runLater(() -> {
                                if (error != null) {
                                    showError(
                                            "Не удалось создать водителя",
                                            error.getMessage()
                                    );
                                } else {
                                    showInfo(
                                            "Водитель создан",
                                            "Учётная запись и автомобиль успешно добавлены."
                                    );
                                    loadDrivers(table, count);
                                }
                            })
                    );
        });
    }

    private void addFormRow(
            GridPane grid,
            int row,
            String label,
            Control control
    ) {
        Label caption = new Label(label);
        caption.setMinWidth(125);

        control.setPrefWidth(260);

        grid.add(caption, 0, row);
        grid.add(control, 1, row);
    }

    private void showHome() {
        Label greeting = new Label(
                "Добро пожаловать, " + AdminSession.getFullName()
        );
        greeting.getStyleClass().add("admin-welcome-title");

        Label description = new Label(
                "Обзор системы управления Smart Taxi"
        );
        description.getStyleClass().add("admin-muted");

        Label loadStatus = new Label();
        loadStatus.getStyleClass().add("admin-muted");

        Button refresh = new Button("Обновить данные");
        refresh.getStyleClass().add("admin-secondary-button");

        HBox actions = new HBox(12, loadStatus, new Region(), refresh);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actions.getChildren().get(1), Priority.ALWAYS);

        List<DashboardMetric> metrics = List.of(
                createStatCard("Пассажиры", "—", "Зарегистрированные пассажиры"),
                createStatCard("Водители", "—", "Учётные записи DRIVER"),
                createStatCard("Активные водители", "—", "На линии, включая перерыв"),
                createStatCard("Заказы", "—", "Всего заказов"),
                createStatCard("Завершённые поездки", "—", "Статус COMPLETED"),
                createStatCard("Отменённые поездки", "—", "Статус CANCELLED"),
                createStatCard("Новые жалобы", "—", "Статус NEW"),
                createStatCard("Жалобы в работе", "—", "Статус IN_REVIEW"),
                createStatCard("Выручка", "Недоступна", "Проверяется модель платежей")
        );

        GridPane stats = new GridPane();
        stats.setHgap(16);
        stats.setVgap(16);
        for (int column = 0; column < 3; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(100.0 / 3);
            constraints.setHgrow(Priority.ALWAYS);
            stats.getColumnConstraints().add(constraints);
        }
        for (int index = 0; index < metrics.size(); index++) {
            DashboardMetric metric = metrics.get(index);
            stats.add(metric.card(), index % 3, index / 3);
            GridPane.setHgrow(metric.card(), Priority.ALWAYS);
        }

        content.getChildren().addAll(greeting, description, actions, stats);
        refresh.setOnAction(event -> loadDashboard(metrics, loadStatus, refresh));
        loadDashboard(metrics, loadStatus, refresh);
    }

    private DashboardMetric createStatCard(
            String title, String value, String description) {

        VBox card = new VBox(12);
        card.getStyleClass().add("admin-stat-card");
        card.setPadding(new Insets(20));
        card.setMinWidth(150);

        Label name = new Label(title);
        name.getStyleClass().add("admin-stat-name");

        Label number = new Label(value);
        number.getStyleClass().add("admin-stat-value");

        Label hint = new Label(description);
        hint.getStyleClass().add("admin-muted");
        hint.setWrapText(true);

        hint.setWrapText(true);
        card.getChildren().addAll(name, number, hint);
        return new DashboardMetric(card, number, hint);
    }

    private void loadDashboard(
            List<DashboardMetric> metrics,
            Label loadStatus,
            Button refresh
    ) {
        refresh.setDisable(true);
        loadStatus.setStyle("");
        loadStatus.setText("Загрузка показателей…");
        metrics.forEach(metric -> {
            metric.value().setText("…");
            metric.detail().setText("Загрузка данных из Smart Taxi…");
        });

        CompletableFuture.supplyAsync(() -> {
            try {
                return dashboardApi.getSummary();
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((summary, error) -> Platform.runLater(() -> {
            refresh.setDisable(false);
            if (error != null) {
                loadStatus.setText(
                        "Не удалось загрузить данные. Проверьте сервер и повторите попытку."
                );
                loadStatus.setStyle("-fx-text-fill: #B42318;");
                metrics.forEach(metric -> metric.detail().setText("Данные не загружены"));
                return;
            }

            showDashboardSummary(metrics, summary);
            loadStatus.setText("Данные обновлены");
        }));
    }

    private void showDashboardSummary(
            List<DashboardMetric> metrics,
            AdminDashboardSummary summary
    ) {
        setMetric(metrics, 0, summary.passengers(), "Зарегистрированные пассажиры");
        setMetric(metrics, 1, summary.drivers(), "Учётные записи DRIVER");
        setMetric(metrics, 2, summary.activeDrivers(),
                "AVAILABLE, OFFERED, BUSY и ON_BREAK");
        setMetric(metrics, 3, summary.orders(), "Всего заказов");
        setMetric(metrics, 4, summary.completedTrips(), "Статус COMPLETED");
        setMetric(metrics, 5, summary.cancelledTrips(), "Статус CANCELLED");
        setMetric(metrics, 6, summary.newComplaints(), "Статус NEW");
        setMetric(metrics, 7, summary.inReviewComplaints(), "Статус IN_REVIEW");

        DashboardMetric revenue = metrics.get(8);
        if (summary.revenueAvailable() && summary.totalRevenue() != null) {
            revenue.value().setText(summary.totalRevenue().toPlainString() + " сом");
            revenue.detail().setText("По подтверждённым оплатам");
        } else {
            revenue.value().setText("Недоступна");
            revenue.detail().setText(summary.revenueUnavailableReason());
        }
    }

    private void setMetric(List<DashboardMetric> metrics, int index, long value, String detail) {
        metrics.get(index).value().setText(Long.toString(value));
        metrics.get(index).detail().setText(detail);
    }

    private record DashboardMetric(VBox card, Label value, Label detail) { }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(message == null ? "Неизвестная ошибка" : message);
        styleDialog(alert);
        alert.showAndWait();
    }

    private static String rootMessage(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) cause = cause.getCause();
        String message = cause.getMessage();
        return message == null || message.isBlank() ? "Проверьте соединение с backend" : message;
    }

    private void showInfo(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(message);
        styleDialog(alert);
        alert.showAndWait();
    }

    private String formatDateTime(String value) {
        if (value == null || value.isBlank()) return "—";
        try {
            return LocalDateTime.parse(value).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        } catch (Exception ignored) {
            try {
                return LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            } catch (Exception alsoIgnored) {
                return value;
            }
        }
    }

    private void styleDialog(Dialog<?> dialog) {
        String stylesheet = getClass().getResource("/css/admin.css").toExternalForm();
        if (!dialog.getDialogPane().getStylesheets().contains(stylesheet)) {
            dialog.getDialogPane().getStylesheets().add(stylesheet);
        }
    }

    private <T> void styleStatusColumn(TableColumn<T, String> column) {
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("admin-status-cell");
                PseudoClass positive = PseudoClass.getPseudoClass("positive");
                PseudoClass warning = PseudoClass.getPseudoClass("warning");
                PseudoClass danger = PseudoClass.getPseudoClass("danger");
                pseudoClassStateChanged(positive, false);
                pseudoClassStateChanged(warning, false);
                pseudoClassStateChanged(danger, false);
                if (empty || item == null || item.isBlank()) {
                    setText(null);
                    return;
                }
                setText(item);
                getStyleClass().add("admin-status-cell");
                String status = item.toUpperCase(java.util.Locale.ROOT);
                if (List.of("AVAILABLE", "COMPLETED", "RESOLVED", "ACTIVE", "PAID").contains(status)) {
                    pseudoClassStateChanged(positive, true);
                } else if (List.of("CANCELLED", "NO_DRIVER_FOUND", "SUSPENDED", "FAILED").contains(status)) {
                    pseudoClassStateChanged(danger, true);
                } else {
                    pseudoClassStateChanged(warning, true);
                }
            }
        });
    }

    private void setColumnWidth(TableColumn<?, ?> column, double preferred, double minimum) {
        column.setPrefWidth(preferred);
        column.setMinWidth(minimum);
    }

    private <T> void setTooltip(TableColumn<T, String> column) {
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty || item == null || item.isBlank() ? null : new Tooltip(item));
            }
        });
    }

    @Override
    public void stop() {
        AdminSession.clear();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
