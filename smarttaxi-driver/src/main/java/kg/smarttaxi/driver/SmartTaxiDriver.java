package kg.smarttaxi.driver;

import kg.smarttaxi.common.driver.*;
import kg.smarttaxi.common.geo.GeoUtils;
import kg.smarttaxi.driver.api.DriverApiClient;
import kg.smarttaxi.driver.auth.DriverSession;
import kg.smarttaxi.driver.location.GpsdLocationSource;
import kg.smarttaxi.map.TaxiMapCanvas;
import javafx.animation.*;
import javafx.application.*;
import javafx.geometry.*;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class SmartTaxiDriver extends Application {
    private final DriverApiClient api=new DriverApiClient();
    private Stage stage;
    private Timeline polling;
    private GpsdLocationSource gps;
    private DriverProfile profile;
    private DriverOrder order;
    private DriverLocationRequest latestFix;
    private long fixReceivedAt, lastFixSentAt;
    private int generation;
    private boolean loading, command, connected, closing;
    private Label name,phone,car,rating,stats,status,message,orderInfo,gpsStatus,routeStatus;
    private Label avatar,plate,earningsValue,tripsValue,totalValue,ratingValue,connectionIndicator;
    private Label orderTitle,orderBadge,passengerName,passengerPhone,pickupAddress,destinationAddress,fareValue,tripMeta;
    private VBox activeOrder,emptyOrder;
    private HBox tripSteps;
    private final javafx.css.PseudoClass positive=javafx.css.PseudoClass.getPseudoClass("positive");
    private final javafx.css.PseudoClass warning=javafx.css.PseudoClass.getPseudoClass("warning");
    private final javafx.css.PseudoClass danger=javafx.css.PseudoClass.getPseudoClass("danger");
    private String routeKey;
    private double lastRouteLatitude=Double.NaN, lastRouteLongitude=Double.NaN;
    private long lastRouteRequestedAt;
    private boolean routeRequestInFlight;
    private Button shift,accept,arrive,start,complete,sendLocation;
    private TextField latitude,longitude;
    private TaxiMapCanvas map;

    @Override public void start(Stage stage) {
        this.stage=stage;
        stage.setTitle("Smart Taxi — Кабинет водителя");
        stage.setMinWidth(1050); stage.setMinHeight(750);
        stage.setOnCloseRequest(event -> {
            if(DriverSession.isAuthenticated()) { event.consume(); logout(true); }
        });
        showLogin(""); stage.show();
    }
    private void showLogin(String reason) {
        cleanup();
        DriverSession.clear();
        DriverLoginView login=new DriverLoginView(result -> showDashboard());
        VBox view=login.createView();
        if(!reason.isBlank()) {
            Label hint=DriverUi.text(reason,"session-notice");
            hint.setMaxWidth(480);
            view.getChildren().add(hint);
        }
        show(view);
    }
    private void showDashboard() {
        generation++;
        profile=null; order=null; connected=false; loading=false; command=false;
        name=DriverUi.text("Загрузка профиля…","profile-name"); phone=DriverUi.text("","secondary-text");
        car=DriverUi.text("","vehicle-name"); rating=new Label(); stats=new Label();
        status=DriverUi.text("Подключение…","status-pill");
        message=DriverUi.text("","notice-error");
        message.managedProperty().bind(message.textProperty().isNotEmpty());
        message.visibleProperty().bind(message.managedProperty());
        shift=new Button("Загрузка смены…"); shift.setOnAction(e -> {
            if(profile!=null) mutate(() -> api.shift(profile.status()!=DriverStatus.AVAILABLE),p -> profile=p);
        });
        shift.getStyleClass().add("primary-button"); shift.setGraphic(DriverUi.icon("power"));
        shift.setMaxWidth(Double.MAX_VALUE); shift.setWrapText(true);
        Button logout=new Button("Выйти из аккаунта"); logout.setOnAction(e -> logout(false));
        logout.setGraphic(DriverUi.icon("exit")); logout.getStyleClass().add("quiet-button");
        logout.setMaxWidth(Double.MAX_VALUE);
        Button refresh=new Button("Обновить"); refresh.setOnAction(e -> refresh());
        refresh.setGraphic(DriverUi.icon("refresh")); refresh.getStyleClass().add("secondary-button");
        refresh.setTooltip(new Tooltip("Обновить профиль и текущий заказ"));

        VBox side=createSidebar(logout);
        map=new TaxiMapCanvas();
        map.setDriverAppearance(true);
        StackPane mapBox=new StackPane(map); mapBox.setMinSize(0,160);
        map.widthProperty().bind(mapBox.widthProperty()); map.heightProperty().bind(mapBox.heightProperty());
        javafx.scene.shape.Rectangle mapClip=new javafx.scene.shape.Rectangle();
        mapClip.widthProperty().bind(mapBox.widthProperty()); mapClip.heightProperty().bind(mapBox.heightProperty());
        mapClip.setArcWidth(24); mapClip.setArcHeight(24); mapBox.setClip(mapClip);
        mapBox.getStyleClass().add("map-canvas-frame");

        latitude=new TextField(); latitude.setPromptText("Широта"); latitude.setPrefColumnCount(10);
        longitude=new TextField(); longitude.setPromptText("Долгота"); longitude.setPrefColumnCount(10);
        latitude.setAccessibleText("Широта для ручной передачи координат");
        longitude.setAccessibleText("Долгота для ручной передачи координат");
        map.setOnPointSelected((point,pickup) -> {
            latitude.setText(String.format(java.util.Locale.US,"%.7f",point.latitude()));
            longitude.setText(String.format(java.util.Locale.US,"%.7f",point.longitude()));
        });
        sendLocation=new Button("Передать вручную"); sendLocation.getStyleClass().add("secondary-button");
        sendLocation.setGraphic(DriverUi.icon("gps"));
        sendLocation.setTooltip(new Tooltip("Сохранить выбранные координаты с источником MANUAL"));
        sendLocation.setOnAction(e -> {
            try {
                DriverLocationRequest fix=new DriverLocationRequest(Double.parseDouble(latitude.getText().trim()),
                        Double.parseDouble(longitude.getText().trim()),"MANUAL");
                fix.validate(); mutate(() -> api.location(fix),ignored -> gpsStatus.setText("Ручные координаты сохранены"));
            } catch(IllegalArgumentException ex) { message.setText("Введите корректные широту и долготу"); }
        });
        gpsStatus=DriverUi.text("GPS не подключён. Выберите точку на карте или введите координаты вручную (MANUAL)","gps-notice");
        gpsStatus.textProperty().addListener((observable,previous,text) -> {
            gpsStatus.pseudoClassStateChanged(positive,text.contains("сохранены") || text.contains("получены"));
            gpsStatus.pseudoClassStateChanged(warning,text.contains("недоступен") || text.contains("не подключён") || text.contains("ожидается"));
        });
        routeStatus=DriverUi.text("","route-status");
        routeStatus.managedProperty().bind(routeStatus.textProperty().isNotEmpty());
        routeStatus.visibleProperty().bind(routeStatus.managedProperty());
        orderInfo=DriverUi.text("Загрузка заказа…","empty-order-copy");
        accept=actionButton("Принять заказ","accept"); arrive=actionButton("Я на месте","arrive");
        start=actionButton("Начать поездку","start"); complete=actionButton("Завершить поездку","complete");
        for(Button button:List.of(accept,arrive,start,complete)) {
            button.getStyleClass().add("trip-action"); button.setMaxWidth(Double.MAX_VALUE);
        }
        accept.getStyleClass().add("primary-button"); accept.setGraphic(DriverUi.icon("check"));
        arrive.setGraphic(DriverUi.icon("pin")); start.setGraphic(DriverUi.icon("arrow")); complete.setGraphic(DriverUi.icon("check"));

        VBox mapCard=createMapCard(mapBox);
        mapCard.setMinHeight(320);
        VBox.setVgrow(mapCard,Priority.ALWAYS);
        VBox mapColumn=new VBox(16,mapCard,createLocationPanel());
        mapColumn.setMinWidth(0);
        ScrollPane mapScroll=new ScrollPane(mapColumn);
        mapScroll.setFitToWidth(true); mapScroll.setFitToHeight(true);
        mapScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        mapScroll.getStyleClass().add("map-column-scroll");
        HBox.setHgrow(mapScroll,Priority.ALWAYS); mapScroll.setMinWidth(240);
        VBox orderPanel=createOrderPanel();
        orderPanel.setPrefWidth(326); orderPanel.setMinWidth(286); orderPanel.setMaxWidth(350);
        HBox body=new HBox(20,mapScroll,orderPanel);
        VBox.setVgrow(body,Priority.ALWAYS); body.setMinHeight(0);
        VBox workspace=new VBox(20,createHeader(refresh),createMetrics(),message,body);
        workspace.getStyleClass().add("workspace"); workspace.setPadding(new Insets(26)); workspace.setMinWidth(0);
        BorderPane root=new BorderPane(); root.setId("driver-root"); root.setLeft(side); root.setCenter(workspace);
        side.prefWidthProperty().bind(javafx.beans.binding.Bindings.when(root.widthProperty().lessThan(1200)).then(224).otherwise(252));
        root.widthProperty().addListener((observable,previous,width) ->
                root.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("compact"),width.doubleValue()<1200));
        show(root); updateButtons();
        if(Boolean.getBoolean("smarttaxi.gpsd")) startGps();
        polling=new Timeline(new KeyFrame(Duration.seconds(3),e -> refresh()));
        polling.setCycleCount(Timeline.INDEFINITE); polling.play(); refresh();
    }
    private VBox createSidebar(Button logout) {
        avatar=DriverUi.text("…","avatar");
        StackPane portrait=new StackPane(avatar); portrait.getStyleClass().add("portrait");
        Label section=DriverUi.text("ВАШ ПРОФИЛЬ","eyebrow");
        VBox identity=new VBox(10,portrait,name,phone);
        identity.getStyleClass().add("profile-block");
        plate=DriverUi.text("Данные загружаются","plate-label");
        HBox vehicleTitle=new HBox(9,DriverUi.icon("car"),DriverUi.text("АВТОМОБИЛЬ","eyebrow"));
        vehicleTitle.setAlignment(Pos.CENTER_LEFT);
        Label vehicleName=DriverUi.text("","vehicle-name");
        vehicleName.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> car.getText().split("\\n",2)[0],car.textProperty()));
        VBox vehicle=new VBox(12,vehicleTitle,vehicleName,plate); vehicle.getStyleClass().add("vehicle-card");
        VBox shiftCard=new VBox(14,DriverUi.text("СТАТУС СМЕНЫ","eyebrow"),status,shift);
        shiftCard.getStyleClass().add("shift-card");
        totalValue=DriverUi.text("—","total-value");
        HBox totalRow=new HBox(12,DriverUi.text("Всего поездок", "secondary-text"),DriverUi.spacer(),totalValue);
        totalRow.setAlignment(Pos.CENTER_LEFT);
        VBox content=new VBox(22,section,identity,vehicle,shiftCard,totalRow);
        content.setPadding(new Insets(26,22,22,22));
        ScrollPane scroll=new ScrollPane(content); scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); scroll.getStyleClass().add("sidebar-scroll");
        VBox.setVgrow(scroll,Priority.ALWAYS);
        VBox top=new VBox(24,DriverUi.brand(),new Separator()); top.setPadding(new Insets(28,22,0,22));
        VBox footer=new VBox(14,logout,DriverUi.text("Smart Taxi · Кабинет водителя","footer-text"));
        footer.setPadding(new Insets(16,18,24,18));
        VBox sidebar=new VBox(top,scroll,footer); sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(252); sidebar.setMinWidth(224); sidebar.setMaxWidth(252);
        return sidebar;
    }
    private HBox createHeader(Button refresh) {
        VBox heading=new VBox(5,DriverUi.text("КАБИНЕТ ВОДИТЕЛЯ","eyebrow"),DriverUi.text("Ваша смена. Ваш маршрут.","page-title"));
        HBox.setHgrow(heading,Priority.ALWAYS);
        connectionIndicator=DriverUi.text("Подключение…","connection-label");
        HBox header=new HBox(16,heading,connectionIndicator,refresh); header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }
    private HBox createMetrics() {
        earningsValue=DriverUi.text("—","metric-value"); tripsValue=DriverUi.text("—","metric-value"); ratingValue=DriverUi.text("—","metric-value");
        VBox earnings=metric("wallet","Доход сегодня",earningsValue,"После комиссии");
        VBox trips=metric("route","Поездки сегодня",tripsValue,"Завершённые поездки");
        VBox reputation=metric("star","Ваш рейтинг",ratingValue,"По оценкам пассажиров");
        earnings.getStyleClass().add("earnings-card");
        HBox metrics=new HBox(14,earnings,trips,reputation);
        for(VBox card:List.of(earnings,trips,reputation)) { HBox.setHgrow(card,Priority.ALWAYS); card.setMaxWidth(Double.MAX_VALUE); }
        return metrics;
    }
    private VBox metric(String icon,String title,Label value,String detail) {
        HBox caption=new HBox(9,DriverUi.icon(icon),DriverUi.text(title,"metric-caption")); caption.setAlignment(Pos.CENTER_LEFT);
        VBox card=new VBox(10,caption,value,DriverUi.text(detail,"metric-detail"));
        card.setMinWidth(0); card.getStyleClass().add("metric-card"); return card;
    }
    private VBox createMapCard(StackPane canvas) {
        HBox heading=new HBox(10,DriverUi.icon("route"),DriverUi.text("Карта маршрута","card-title"),DriverUi.spacer(),DriverUi.text("БИШКЕК","map-city"));
        heading.setAlignment(Pos.CENTER_LEFT);
        Label hint=DriverUi.text("Перетаскивайте карту · Масштаб — прокруткой","map-help");
        HBox legend=new HBox(14,mapLegend("Вы","legend-driver"),mapLegend("Пассажир","legend-pickup"),mapLegend("Назначение","legend-destination"));
        legend.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(canvas,Priority.ALWAYS);
        VBox card=new VBox(14,heading,canvas,legend,hint,routeStatus);
        card.getStyleClass().add("map-card"); card.setMinHeight(0); return card;
    }
    private HBox mapLegend(String title,String style) {
        Region dot=new Region(); dot.getStyleClass().addAll("legend-dot",style);
        HBox item=new HBox(7,dot,DriverUi.text(title,"legend-text")); item.setAlignment(Pos.CENTER_LEFT); return item;
    }
    private VBox createLocationPanel() {
        HBox title=new HBox(9,DriverUi.icon("gps"),DriverUi.text("Местоположение","card-title")); title.setAlignment(Pos.CENTER_LEFT);
        HBox coordinates=new HBox(10,latitude,longitude); HBox.setHgrow(latitude,Priority.ALWAYS); HBox.setHgrow(longitude,Priority.ALWAYS);
        latitude.setMinWidth(70); longitude.setMinWidth(70);
        sendLocation.setMaxWidth(Double.MAX_VALUE);
        VBox details=new VBox(12,DriverUi.text("Ручной ввод сохраняется с источником MANUAL. Можно выбрать точку на карте.","secondary-text"),coordinates,sendLocation);
        TitledPane manual=new TitledPane("Указать координаты вручную",details); manual.setExpanded(false); manual.setAnimated(true);
        manual.getStyleClass().add("manual-pane");
        VBox panel=new VBox(12,title,gpsStatus,manual); panel.getStyleClass().add("location-card"); return panel;
    }
    private VBox createOrderPanel() {
        orderTitle=DriverUi.text("Текущий заказ","card-title");
        orderBadge=DriverUi.text("ОЖИДАНИЕ","order-badge");
        HBox title=new HBox(orderTitle,DriverUi.spacer()); title.setAlignment(Pos.CENTER_LEFT);
        VBox emptyGraphic=new VBox(16,DriverUi.icon("route"),DriverUi.text("Всё готово к поездке","empty-order-title"),orderInfo);
        emptyGraphic.setAlignment(Pos.CENTER); emptyGraphic.getStyleClass().add("empty-order");
        emptyOrder=new VBox(emptyGraphic);
        passengerName=DriverUi.text("","passenger-name"); passengerPhone=DriverUi.text("","secondary-text");
        StackPane passengerIcon=new StackPane(DriverUi.icon("person")); passengerIcon.getStyleClass().add("passenger-avatar");
        VBox passengerCopy=new VBox(5,passengerName,passengerPhone); passengerCopy.setMinWidth(0); HBox.setHgrow(passengerCopy,Priority.ALWAYS);
        HBox passenger=new HBox(12,passengerIcon,passengerCopy); passenger.setAlignment(Pos.CENTER_LEFT);
        pickupAddress=DriverUi.text("","address-text"); destinationAddress=DriverUi.text("","address-text");
        VBox stops=new VBox(20,stopRow("A","ПОДАЧА",pickupAddress,"pickup-stop"),stopRow("B","НАЗНАЧЕНИЕ",destinationAddress,"destination-stop"));
        stops.getStyleClass().add("route-stops");
        fareValue=DriverUi.text("—","fare-value"); tripMeta=DriverUi.text("","secondary-text");
        VBox fare=new VBox(7,DriverUi.text("СТОИМОСТЬ ПОЕЗДКИ","eyebrow"),fareValue,tripMeta); fare.getStyleClass().add("fare-card");
        tripSteps=new HBox(5); tripSteps.getStyleClass().add("trip-steps");
        String[] stepNames={"Принятие","Подача","В пути","Финиш"};
        for(int i=0;i<stepNames.length;i++) {
            Label number=DriverUi.text(Integer.toString(i+1),"step-number");
            VBox step=new VBox(7,number,DriverUi.text(stepNames[i],"step-caption")); step.setAlignment(Pos.CENTER);
            step.getStyleClass().add("trip-step"); HBox.setHgrow(step,Priority.ALWAYS); step.setMaxWidth(Double.MAX_VALUE); tripSteps.getChildren().add(step);
        }
        VBox actions=new VBox(9,accept,arrive,start,complete);
        for(Button button:List.of(accept,arrive,start,complete)) {
            button.setVisible(false); button.managedProperty().bind(button.visibleProperty());
        }
        activeOrder=new VBox(22,passenger,stops,fare,tripSteps);
        activeOrder.setVisible(false); activeOrder.setManaged(false);
        VBox details=new VBox(emptyOrder,activeOrder);
        ScrollPane detailScroll=new ScrollPane(details); detailScroll.setFitToWidth(true);
        detailScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        detailScroll.getStyleClass().add("order-scroll"); detailScroll.setMinHeight(0);
        VBox.setVgrow(detailScroll,Priority.ALWAYS);
        VBox panel=new VBox(18,title,orderBadge,new Separator(),detailScroll,actions);
        panel.getStyleClass().add("order-panel"); panel.setMinWidth(0); return panel;
    }
    private HBox stopRow(String letter,String title,Label address,String style) {
        Label marker=DriverUi.text(letter,"stop-letter"); marker.getStyleClass().add(style);
        VBox copy=new VBox(7,DriverUi.text(title,"eyebrow"),address); copy.setMinWidth(0); HBox.setHgrow(copy,Priority.ALWAYS);
        HBox row=new HBox(12,marker,copy); row.setAlignment(Pos.TOP_LEFT); return row;
    }
    /** Only projects already-loaded DTO fields into visual components. */
    private void updatePresentation() {
        if(profile==null) return;
        String fullName=java.util.Objects.toString(profile.fullName(),"").trim();
        String[] words=fullName.split("\\s+");
        avatar.setText(fullName.isBlank()?"В":words[0].substring(0,1)+(words.length>1?words[words.length-1].substring(0,1):""));
        plate.setText(java.util.Objects.toString(profile.plateNumber(),"Госномер не указан"));
        earningsValue.setText(formatAmount(profile.earningsToday())+" сом"); tripsValue.setText(Integer.toString(profile.tripsToday()));
        ratingValue.setText(profile.rating()==null?"—":profile.rating().stripTrailingZeros().toPlainString());
        totalValue.setText(Integer.toString(profile.completedOrders()));
        status.pseudoClassStateChanged(positive,profile.status()==DriverStatus.AVAILABLE);
        status.pseudoClassStateChanged(warning,profile.status()==DriverStatus.OFFERED || profile.status()==DriverStatus.ON_BREAK);
        status.pseudoClassStateChanged(danger,profile.status()==DriverStatus.SUSPENDED);
        shift.pseudoClassStateChanged(warning,profile.status()==DriverStatus.AVAILABLE);
        if(profile.status()==DriverStatus.BUSY) shift.setText("В поездке");
        if(profile.status()==DriverStatus.OFFERED) shift.setText("Предложен заказ");
        if(profile.status()==DriverStatus.SUSPENDED) shift.setText("Смена недоступна");
        boolean hasOrder=order!=null;
        accept.setVisible(hasOrder && "DRIVER_ASSIGNED".equals(order.status()));
        arrive.setVisible(hasOrder && "ACCEPTED".equals(order.status()));
        start.setVisible(hasOrder && "ARRIVED".equals(order.status()));
        complete.setVisible(hasOrder && "IN_PROGRESS".equals(order.status()));
        for(Button button:List.of(arrive,start,complete)) {
            if(!button.getStyleClass().contains("primary-button")) button.getStyleClass().add("primary-button");
        }
        emptyOrder.setVisible(!hasOrder); emptyOrder.setManaged(!hasOrder);
        activeOrder.setVisible(hasOrder); activeOrder.setManaged(hasOrder);
        if(!hasOrder) {
            orderTitle.setText("Текущий заказ"); orderBadge.setText("ОЖИДАНИЕ ЗАКАЗА");
            orderBadge.pseudoClassStateChanged(positive,false);
            orderInfo.setText("Новые заказы появятся здесь. Выйдите на линию, чтобы получать предложения.");
            map.setPresentationMarkers(null,null);
            return;
        }
        orderTitle.setText("Заказ №"+order.id());
        String stageName=switch(order.status()) {
            case "DRIVER_ASSIGNED" -> "НОВОЕ ПРЕДЛОЖЕНИЕ";
            case "ACCEPTED" -> "К ПАССАЖИРУ";
            case "ARRIVED" -> "ОЖИДАНИЕ ПАССАЖИРА";
            case "IN_PROGRESS" -> "ПОЕЗДКА НАЧАЛАСЬ";
            case "COMPLETED" -> "ПОЕЗДКА ЗАВЕРШЕНА";
            case "CANCELLED" -> "ЗАКАЗ ОТМЕНЁН";
            default -> order.status();
        };
        boolean stageChanged=!stageName.equals(orderBadge.getText());
        orderBadge.setText(stageName); orderBadge.pseudoClassStateChanged(positive,true);
        if(stageChanged) DriverUi.enter(activeOrder);
        passengerName.setText(order.passengerName()); passengerPhone.setText(order.passengerPhone());
        pickupAddress.setText(order.pickupAddress()); destinationAddress.setText(order.destinationAddress());
        fareValue.setText(formatAmount(order.fare())+" сом"); tripMeta.setText(order.distanceKm()+" км  ·  "+order.durationMinutes()+" мин");
        int currentStep=switch(order.status()) { case "DRIVER_ASSIGNED" -> 0; case "ACCEPTED","ARRIVED" -> 1; case "IN_PROGRESS" -> 2; default -> 3; };
        for(int i=0;i<tripSteps.getChildren().size();i++) {
            tripSteps.getChildren().get(i).pseudoClassStateChanged(positive,i<=currentStep);
        }
        map.setPresentationMarkers(new TaxiMapCanvas.MapPoint(order.pickupLat(),order.pickupLon()),new TaxiMapCanvas.MapPoint(order.destinationLat(),order.destinationLon()));
    }
    private String formatAmount(java.math.BigDecimal amount) {
        if(amount==null) return "—";
        java.text.DecimalFormat format=new java.text.DecimalFormat("#,##0.##",
                java.text.DecimalFormatSymbols.getInstance(java.util.Locale.forLanguageTag("ru-RU")));
        return format.format(amount);
    }
    private void updateConnectionAppearance() {
        if(connectionIndicator==null) return;
        connectionIndicator.setText(loading || command ? "Обновление…" : connected ? "Данные обновлены" : profile==null ? "Подключение…" : "Нет связи");
        connectionIndicator.pseudoClassStateChanged(positive,connected && !loading && !command);
        connectionIndicator.pseudoClassStateChanged(warning,!connected);
    }
    private Button actionButton(String text,String action) {
        Button button=new Button(text);
        button.setOnAction(e -> { if(order!=null) { long id=order.id(); mutate(() -> api.action(id,action),value -> order=value); } });
        return button;
    }
    private void show(javafx.scene.Parent view) {
        Scene scene=new Scene(view,1440,900);
        var css=getClass().getResource("/css/driver.css");
        if(css!=null) scene.getStylesheets().add(css.toExternalForm());
        scene.setFill(javafx.scene.paint.Color.web("#101C32"));
        stage.setScene(scene);
        DriverUi.enter(view);
    }
    private record Snapshot(DriverProfile profile,DriverOrder order) {}
    private void refresh() {
        if(loading || command || closing || !DriverSession.isAuthenticated()) return;
        loading=true; updateButtons(); int session=generation;
        api.profile().thenCompose(p -> api.order().thenApply(o -> new Snapshot(p,o)))
                .whenComplete((snapshot,error)->Platform.runLater(() -> {
                    if(session!=generation) return;
                    loading=false;
                    if(error!=null) { fail(error); return; }
                    profile=snapshot.profile(); order=snapshot.order(); connected=true; message.setText(""); render(); sendGps();
                }));
    }
    private <T> void mutate(java.util.function.Supplier<CompletableFuture<T>> request,Consumer<T> success) {
        if(command || loading || closing) return;
        command=true; int session=generation; updateButtons();
        CompletableFuture<T> future;
        try { future=request.get(); } catch(Exception e) { future=CompletableFuture.failedFuture(e); }
        future.whenComplete((result,error)->Platform.runLater(() -> {
            if(session!=generation) return;
            command=false;
            if(error!=null) { fail(error); return; }
            success.accept(result); connected=true; message.setText(""); render(); refresh();
        }));
    }
    private void render() {
        if(profile==null) return;
        name.setText(profile.fullName()); phone.setText(profile.phone());
        car.setText(profile.brand()==null ? "Активный автомобиль не указан" :
                profile.brand()+" "+java.util.Objects.toString(profile.model(),"")+"\n"+profile.plateNumber());
        rating.setText("Рейтинг: "+profile.rating());
        stats.setText("Всего поездок: "+profile.completedOrders()+"\nСегодня: "+profile.tripsToday()+
                "\nДоход сегодня после комиссии: "+profile.earningsToday()+" сом");
        status.setText(statusText(profile.status())+(profile.simulation()?" · Симуляция":""));
        shift.setText(profile.status()==DriverStatus.AVAILABLE ? "Завершить смену" : "Выйти на линию");
        if(profile.latitude()!=null && profile.longitude()!=null) {
            map.setDrivers(List.of(new Driver(profile.id(),profile.fullName(),car.getText(),profile.plateNumber(),0,
                    profile.latitude(),profile.longitude(),profile.status())));
        }
        if(order==null) { orderInfo.setText("Назначенного заказа нет"); map.clearRoute(); }
        else {
            orderInfo.setText("Заказ №"+order.id()+" · "+order.status()+"\n"+order.passengerName()+" · "+order.passengerPhone()+
                    "\nПодача: "+order.pickupAddress()+"\nНазначение: "+order.destinationAddress()+
                    "\n"+order.distanceKm()+" км · "+order.durationMinutes()+" мин · "+order.fare()+" сом");
        }
        updatePresentation();
        updateButtons();
        showRoute();
    }
    private void showRoute() {
        if(order==null || !("DRIVER_ASSIGNED".equals(order.status())
                || "ACCEPTED".equals(order.status()) || "IN_PROGRESS".equals(order.status()))) {
            routeKey=null; routeStatus.setText(""); map.clearRoute(); return;
        }
        String key=order.id()+":"+order.status();
        double latitude=profile.latitude()==null?order.pickupLat():profile.latitude();
        double longitude=profile.longitude()==null?order.pickupLon():profile.longitude();
        long now=System.currentTimeMillis();
        boolean changedStage=!key.equals(routeKey);
        if(changedStage) routeKey=key;
        boolean moved=Double.isFinite(lastRouteLatitude)
                && GeoUtils.distanceMeters(lastRouteLatitude,lastRouteLongitude,latitude,longitude)>=80;
        if(routeRequestInFlight || (!changedStage && !moved && now-lastRouteRequestedAt<12_000)) return;
        routeRequestInFlight=true; lastRouteRequestedAt=now;
        lastRouteLatitude=latitude; lastRouteLongitude=longitude;
        int session=generation;
        api.route(profile,order).whenComplete((plan,error)->Platform.runLater(() -> {
            routeRequestInFlight=false;
            if(session!=generation || order==null
                    || !key.equals(order.id()+":"+order.status())) return;
            if(error==null) {
                map.setRoute(plan.points());
                routeStatus.setText(String.format(java.util.Locale.forLanguageTag("ru-RU"),
                        "Маршрут по дорожному графу · %.1f км · ≈ %d мин",
                        plan.distanceMeters()/1000.0,
                        Math.max(1,Math.round(plan.estimatedTimeSeconds()/60.0))));
            }
            else { map.clearRoute(); routeStatus.setText("Маршрут временно недоступен. Повторная попытка через несколько секунд"); }
        }));
    }
    private String statusText(DriverStatus status) {
        return switch(status) {
            case OFFLINE -> "Не на линии"; case AVAILABLE -> "На линии"; case OFFERED -> "Предложен заказ";
            case BUSY -> "Выполняется заказ"; case ON_BREAK -> "Перерыв"; case SUSPENDED -> "Заблокирован";
        };
    }
    private void updateButtons() {
        if(shift==null) return;
        boolean blocked=command || loading || closing || !connected || profile==null;
        shift.setDisable(blocked || profile.status()==DriverStatus.BUSY || profile.status()==DriverStatus.OFFERED || profile.status()==DriverStatus.SUSPENDED);
        sendLocation.setDisable(blocked || profile.status()==DriverStatus.SUSPENDED || profile.simulation());
        boolean noOrder=blocked || order==null || profile.simulation();
        accept.setDisable(noOrder || !"DRIVER_ASSIGNED".equals(order.status()));
        arrive.setDisable(noOrder || !"ACCEPTED".equals(order.status()));
        start.setDisable(noOrder || !"ARRIVED".equals(order.status()));
        complete.setDisable(noOrder || !"IN_PROGRESS".equals(order.status()));
        updateConnectionAppearance();
    }
    private void fail(Throwable error) {
        Throwable cause=error;
        while(cause.getCause()!=null) cause=cause.getCause();
        if(cause instanceof DriverApiClient.ApiFailure failure) {
            if(failure.status()==401 || failure.status()==403) { showLogin(failure.getMessage()); return; }
            message.setText(failure.getMessage());
        } else message.setText("Нет связи с сервером. Проверьте подключение. Повторное подключение выполняется автоматически");
        connected=false; updateButtons();
    }
    private void startGps() {
        int session=generation; gps=new GpsdLocationSource();
        gps.start(fix -> Platform.runLater(() -> {
            if(session!=generation) return;
            latestFix=fix; fixReceivedAt=System.currentTimeMillis(); gpsStatus.setText("GPS: получены координаты приёмника");
            sendGps();
        }),text -> Platform.runLater(() -> {
            if(session==generation) { latestFix=null; gpsStatus.setText(text); }
        }));
    }
    private void sendGps() {
        long now=System.currentTimeMillis();
        if(latestFix==null || now-fixReceivedAt>15000 || now-lastFixSentAt<5000 || command || loading || !connected
                || profile==null || profile.simulation() || profile.status()==DriverStatus.SUSPENDED) return;
        lastFixSentAt=now;
        DriverLocationRequest fix=latestFix;
        mutate(() -> api.location(fix),ignored -> gpsStatus.setText("GPS: координаты сохранены на сервере"));
    }
    private void logout(boolean closeWindow) {
        if(command || loading || closing) { if(message!=null) message.setText("Дождитесь завершения запроса"); return; }
        if(order!=null) {
            if(confirm("Заказ останется назначенным вам. Выйти из аккаунта?")) finishLogout(closeWindow);
            return;
        }
        closing=true; updateButtons(); int session=generation;
        api.shift(false).whenComplete((ignored,error)->Platform.runLater(() -> {
            if(session!=generation) return;
            closing=false;
            if(error!=null && !confirm("Сервер не подтвердил завершение смены. Статус на сервере мог сохраниться. Выйти только из приложения?")) {
                fail(error); return;
            }
            finishLogout(closeWindow);
        }));
    }
    private boolean confirm(String text) {
        Alert dialog=new Alert(Alert.AlertType.CONFIRMATION,text,ButtonType.OK,ButtonType.CANCEL);
        dialog.initOwner(stage);
        dialog.setTitle("Smart Taxi"); dialog.setHeaderText("Выход из кабинета");
        dialog.setGraphic(DriverUi.icon("exit"));
        var css=getClass().getResource("/css/driver.css");
        if(css!=null) dialog.getDialogPane().getStylesheets().add(css.toExternalForm());
        dialog.getDialogPane().getStyleClass().add("driver-dialog");
        ((Button)dialog.getDialogPane().lookupButton(ButtonType.OK)).setText("Выйти");
        ((Button)dialog.getDialogPane().lookupButton(ButtonType.CANCEL)).setText("Остаться");
        return dialog.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;
    }
    private void finishLogout(boolean closeWindow) {
        DriverSession.clear(); cleanup();
        if(closeWindow) stage.close(); else showLogin("");
    }
    private void cleanup() {
        generation++;
        if(polling!=null) { polling.stop(); polling=null; }
        if(gps!=null) { gps.close(); gps=null; }
        if(map!=null) { map.dispose(); map=null; }
        latestFix=null; lastFixSentAt=0; closing=false; routeKey=null;
        lastRouteLatitude=Double.NaN; lastRouteLongitude=Double.NaN;
        lastRouteRequestedAt=0; routeRequestInFlight=false;
    }
    @Override public void stop() { cleanup(); DriverSession.clear(); }
    public static void main(String[] args) { launch(args); }
}
