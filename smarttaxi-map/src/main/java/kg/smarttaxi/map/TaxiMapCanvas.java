
package kg.smarttaxi.map;

import kg.smarttaxi.common.driver.Driver;
import kg.smarttaxi.common.driver.DriverStatus;
import kg.smarttaxi.common.driver.DriverMapMarker;

import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.common.traffic.TrafficSegment;
import java.util.List;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

public class TaxiMapCanvas extends Canvas {

    // Optional visual theme. Passenger/admin map rendering stays unchanged by default.
    private boolean driverAppearance;
    private boolean trafficOverlayEnabled = true;
    private MapPoint presentationPickup;
    private MapPoint presentationDestination;
    private final javafx.scene.effect.ColorAdjust driverTileTone = new javafx.scene.effect.ColorAdjust(0,-0.7,-0.04,0.05);

    public void setDriverAppearance(boolean enabled) {
        driverAppearance=enabled;
        drawMap();
    }
    public void setTrafficOverlayEnabled(boolean enabled) {
        trafficOverlayEnabled = enabled;
        drawMap();
    }

    /** Display order endpoints without changing the existing map click/selection state. */
    public void setPresentationMarkers(MapPoint pickup,MapPoint destination) {
        presentationPickup=pickup;
        presentationDestination=destination;
        drawMap();
    }

    private volatile boolean disposed;

    private static final int TILE_SIZE = 256;
    private static final int MIN_ZOOM = 10;
    private static final int MAX_ZOOM = 19;

    private static final double CENTER_LAT = 42.8746;
    private static final double CENTER_LON = 74.5698;

    private int zoom = 13;

    // Текущий центр карты в мировых пикселях
    private double centerWorldX;
    private double centerWorldY;

    // Данные для перетаскивания
    private double pressMouseX;
    private double pressMouseY;
    private double pressCenterX;
    private double pressCenterY;
    private boolean wasDragged;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final ExecutorService executor =
            Executors.newFixedThreadPool(4, runnable -> {
                Thread thread = new Thread(runnable);
                thread.setDaemon(true);
                return thread;
            });

    // LRU-кэш тайлов (доступ только из потока JavaFX). Раньше кэш рос без
    // ограничений: по 256 КБ на тайл, при долгой работе - сотни МБ.
    private static final int MAX_CACHED_TILES = 300;

    private final Map<String, Image> tileCache =
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, Image> eldest) {
                    return size() > MAX_CACHED_TILES;
                }
            };

    // Тайлы, которые не удалось загрузить: повторяем не чаще раза в 30 с.
    // Раньше каждая перерисовка заново слала запрос на сервер OSM.
    private static final long TILE_RETRY_DELAY_MS = 30_000;

    private final ConcurrentHashMap<String, Long> failedTiles =
            new ConcurrentHashMap<>();

    private static final double SCROLL_STEP = 40;
    private double scrollAccumulator;

    private final Set<String> loadingTiles =
            ConcurrentHashMap.newKeySet();

    private MapPoint pickupPoint;
    private MapPoint destinationPoint;
    private String pickupAddressLabel;
    private String destinationAddressLabel;
    private List<MapPoint> routePoints = List.of();

    // Водители и маршрут назначенного водителя до клиента
    private List<MapDriver> drivers = List.of();
    private List<MapPoint> driverRoutePoints = List.of();
    private volatile List<TrafficSegment> trafficSegments = List.of();
    private final AtomicBoolean trafficRequestRunning = new AtomicBoolean();
    private final ObjectMapper trafficMapper = new ObjectMapper().findAndRegisterModules();
    private final String trafficApiBase = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));
    private Timeline trafficRefresh;
    private javafx.animation.PauseTransition trafficDebounce;

    private BiConsumer<MapPoint, Boolean> pointSelectedListener;
    private Boolean nextPointIsPickup;

    public record MapPoint(double latitude, double longitude) {}
    private record MapDriver(long id, double latitude, double longitude, DriverStatus status) { }

    public TaxiMapCanvas() {

        centerWorldX = longitudeToPixel(CENTER_LON, zoom);
        centerWorldY = latitudeToPixel(CENTER_LAT, zoom);

        widthProperty().addListener(
                (obs, oldValue, newValue) -> { drawMap(); if (trafficDebounce != null) trafficDebounce.playFromStart(); }
        );

        heightProperty().addListener(
                (obs, oldValue, newValue) -> { drawMap(); if (trafficDebounce != null) trafficDebounce.playFromStart(); }
        );

        // Нажатие мыши
        setOnMousePressed(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                pressMouseX = event.getX();
                pressMouseY = event.getY();

                pressCenterX = centerWorldX;
                pressCenterY = centerWorldY;

                wasDragged = false;
            }
        });

        // Перетаскивание карты
        setOnMouseDragged(event -> {
            if (event.isPrimaryButtonDown()) {

                double dx = event.getX() - pressMouseX;
                double dy = event.getY() - pressMouseY;

                if (Math.abs(dx) > 3 || Math.abs(dy) > 3) {
                    wasDragged = true;
                }

                if (wasDragged) {
                    centerWorldX = pressCenterX - dx;
                    centerWorldY = pressCenterY - dy;

                    clampCenterY();
                    drawMap();
                    trafficDebounce.playFromStart();
                }
            }
        });

        // Выбор точек на карте
        setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY
                    && !wasDragged) {
                handleMapClick(event.getX(), event.getY());
            }
        });

        // Приближение и отдаление колёсиком
        setOnScroll(event -> {

            // Тачпад (Mac) шлёт много мелких delta, поэтому накапливаем
            scrollAccumulator += event.getDeltaY();

            if (scrollAccumulator >= SCROLL_STEP) {
                changeZoom(1, event.getX(), event.getY());
                scrollAccumulator = 0;
            } else if (scrollAccumulator <= -SCROLL_STEP) {
                changeZoom(-1, event.getX(), event.getY());
                scrollAccumulator = 0;
            }

            event.consume();
        });

        drawMap();
        trafficDebounce = new javafx.animation.PauseTransition(javafx.util.Duration.millis(450));
        trafficDebounce.setOnFinished(e -> refreshTraffic());
        trafficRefresh = new Timeline(new KeyFrame(javafx.util.Duration.seconds(20), e -> refreshTraffic()));
        trafficRefresh.setCycleCount(Timeline.INDEFINITE);
        trafficRefresh.play();
        refreshTraffic();
    }

    public void setOnPointSelected(
            BiConsumer<MapPoint, Boolean> listener) {
        this.pointSelectedListener = listener;
    }

    /** Set address-selected markers without simulating a map click. */
    public void setSelectedPoints(MapPoint pickup, MapPoint destination) {
        Runnable update = () -> {
            pickupPoint = pickup;
            destinationPoint = destination;
            routePoints = List.of();
            drawMap();
        };
        if (Platform.isFxApplicationThread()) update.run();
        else Platform.runLater(update);
    }

    public void setSelectedPointLabels(String pickupLabel, String destinationLabel) {
        Runnable update = () -> {
            pickupAddressLabel = pickupLabel;
            destinationAddressLabel = destinationLabel;
            drawMap();
        };
        if (Platform.isFxApplicationThread()) update.run();
        else Platform.runLater(update);
    }

    /** Make the next map click refine a specific marker. */
    public void selectNextPoint(boolean pickup) {
        nextPointIsPickup = pickup;
    }
    // Устанавливаем маршрут, полученный от Backend
    public void setRoute(List<MapPoint> points) {

        Runnable update = () -> {
            routePoints = points == null
                    ? List.of()
                    : List.copyOf(points);

            drawMap();
        };

        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    // Удаляем маршрут с карты
    public void clearRoute() {
        setRoute(List.of());
    }
    // Водители на карте (жёлтые - свободны, серые - заняты)
    public void setDrivers(List<Driver> newDrivers) {

        Runnable update = () -> {
            drivers = newDrivers == null ? List.of() : newDrivers.stream()
                    .map(driver -> new MapDriver(driver.id(), driver.latitude(),
                            driver.longitude(), driver.status())).toList();

            drawMap();
        };

        if (Platform.isFxApplicationThread()) update.run();
        else Platform.runLater(update);
    }

    public void setDriverMarkers(List<DriverMapMarker> newDrivers) {
        Runnable update = () -> {
            drivers = newDrivers == null ? List.of() : newDrivers.stream()
                    .map(driver -> new MapDriver(driver.id(), driver.latitude(),
                            driver.longitude(), driver.status())).toList();

            drawMap();
        };

        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    // Путь назначенного водителя до клиента (оранжевый пунктир)
    public void setDriverRoute(List<MapPoint> points) {

        Runnable update = () -> {
            driverRoutePoints = points == null
                    ? List.of()
                    : List.copyOf(points);

            drawMap();
        };

        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }
    private void changeZoom(int direction, double mouseX, double mouseY) {

        int newZoom = zoom + direction;

        if (newZoom < MIN_ZOOM || newZoom > MAX_ZOOM) {
            return;
        }

        // Географическая точка под курсором остаётся на месте
        double worldX = centerWorldX + mouseX - getWidth() / 2;
        double worldY = centerWorldY + mouseY - getHeight() / 2;

        double scale = Math.pow(2, newZoom - zoom);

        centerWorldX = worldX * scale - mouseX + getWidth() / 2;
        centerWorldY = worldY * scale - mouseY + getHeight() / 2;

        zoom = newZoom;

        clampCenterY();
        drawMap();
        trafficDebounce.playFromStart();
    }

    private void clampCenterY() {
        double worldSize = TILE_SIZE * (double) (1 << zoom);

        centerWorldY = Math.max(
                0,
                Math.min(worldSize, centerWorldY)
        );
    }

    private void handleMapClick(double mouseX, double mouseY) {

        double worldX = centerWorldX - getWidth() / 2 + mouseX;
        double worldY = centerWorldY - getHeight() / 2 + mouseY;

        double worldSize = TILE_SIZE * (double) (1 << zoom);

        double longitude = worldX / worldSize * 360.0 - 180.0;

        // Нормализация долготы
        longitude = ((longitude + 180) % 360 + 360) % 360 - 180;

        double mercator = Math.PI - 2.0 * Math.PI * worldY / worldSize;

        double latitude = Math.toDegrees(
                Math.atan(Math.sinh(mercator))
        );

        MapPoint point = new MapPoint(latitude, longitude);

        boolean isPickup;

        if (nextPointIsPickup != null) {
            isPickup = nextPointIsPickup;
            nextPointIsPickup = null;
            if (isPickup) pickupPoint = point;
            else destinationPoint = point;
        } else if (pickupPoint == null || destinationPoint != null) {
            pickupPoint = point;
            destinationPoint = null;

            routePoints = List.of();

            isPickup = true;
        } else {
            destinationPoint = point;
            isPickup = false;
        }

        if (pointSelectedListener != null) {
            pointSelectedListener.accept(point, isPickup);
        }

        drawMap();
    }

    private void drawMap() {

        double width = getWidth();
        double height = getHeight();

        if (width <= 0 || height <= 0) {
            return;
        }

        GraphicsContext gc = getGraphicsContext2D();

        gc.setFill(driverAppearance ? Color.web("#15233A") : Color.rgb(235, 235, 235));
        gc.fillRect(0, 0, width, height);

        double left = centerWorldX - width / 2;
        double top = centerWorldY - height / 2;

        int minTileX = (int) Math.floor(left / TILE_SIZE);
        int maxTileX = (int) Math.floor((left + width) / TILE_SIZE);

        int minTileY = (int) Math.floor(top / TILE_SIZE);
        int maxTileY = (int) Math.floor((top + height) / TILE_SIZE);

        int tilesCount = 1 << zoom;

        for (int tileX = minTileX; tileX <= maxTileX; tileX++) {

            for (int tileY = minTileY; tileY <= maxTileY; tileY++) {

                if (tileY < 0 || tileY >= tilesCount) {
                    continue;
                }

                int normalizedX = Math.floorMod(tileX, tilesCount);

                double screenX = tileX * TILE_SIZE - left;
                double screenY = tileY * TILE_SIZE - top;

                String key = zoom + "/" + normalizedX + "/" + tileY;

                Image tile = tileCache.get(key);

                if (tile != null) {
                    if(driverAppearance) gc.setEffect(driverTileTone);
                    gc.drawImage(tile, screenX, screenY);
                    if(driverAppearance) gc.setEffect(null);
                } else {
                    gc.setFill(driverAppearance ? Color.web("#233650") : Color.rgb(225, 225, 225));
                    gc.fillRect(screenX, screenY, TILE_SIZE, TILE_SIZE);

                    loadTile(key);
                }
            }
        }

        // Отображаем пробки только если это разрешено для данной карты.
        if (trafficOverlayEnabled) {
            gc.setLineCap(StrokeLineCap.ROUND);
            for (TrafficSegment segment : trafficSegments) {
            double x1 = getPointWorldX(new MapPoint(segment.fromLatitude(), segment.fromLongitude())) - left;
            double y1 = latitudeToPixel(segment.fromLatitude(), zoom) - top;
            double x2 = getPointWorldX(new MapPoint(segment.toLatitude(), segment.toLongitude())) - left;
            double y2 = latitudeToPixel(segment.toLatitude(), zoom) - top;
            if (Math.max(x1, x2) < 0 || Math.min(x1, x2) > width
                    || Math.max(y1, y2) < 0 || Math.min(y1, y2) > height) continue;
            gc.setStroke(trafficColor(segment));
            gc.setLineWidth(segment.closed() ? 6 : 4);
            if ("MANUAL".equals(segment.source())) gc.setLineDashes(5, 3);
            gc.strokeLine(x1, y1, x2, y2);
            gc.setLineDashes((double[]) null);
        }}

        // Рисуем настоящий маршрут по дорожным узлам
        if (!routePoints.isEmpty()) {

            gc.setLineCap(StrokeLineCap.ROUND);
            gc.setLineJoin(StrokeLineJoin.ROUND);

            // Сначала белая обводка для контраста
            gc.setStroke(driverAppearance ? Color.web("#101C32") : Color.WHITE);
            gc.setLineWidth(driverAppearance ? 10 : 9);

            gc.beginPath();

            for (int i = 0; i < routePoints.size(); i++) {

                MapPoint point = routePoints.get(i);

                double x = getPointWorldX(point) - left;
                double y = latitudeToPixel(point.latitude(), zoom) - top;

                if (i == 0) {
                    gc.moveTo(x, y);
                } else {
                    gc.lineTo(x, y);
                }
            }

            gc.stroke();

            // Затем основная синяя линия
            gc.setStroke(driverAppearance ? Color.web("#20C878") : Color.rgb(30, 110, 230));
            gc.setLineWidth(5);

            gc.beginPath();

            for (int i = 0; i < routePoints.size(); i++) {

                MapPoint point = routePoints.get(i);

                double x = getPointWorldX(point) - left;
                double y = latitudeToPixel(point.latitude(), zoom) - top;

                if (i == 0) {
                    gc.moveTo(x, y);
                } else {
                    gc.lineTo(x, y);
                }
            }

            gc.stroke();

        } else if (pickupPoint != null && destinationPoint != null) {

            // Пока маршрут не рассчитан, показываем прямую линию
            double x1 = getPointWorldX(pickupPoint) - left;
            double y1 = latitudeToPixel(pickupPoint.latitude(), zoom) - top;

            double x2 = getPointWorldX(destinationPoint) - left;
            double y2 = latitudeToPixel(destinationPoint.latitude(), zoom) - top;

            gc.setStroke(Color.rgb(35, 110, 220));
            gc.setLineWidth(4);
            gc.strokeLine(x1, y1, x2, y2);
        }
        // Путь водителя до клиента
        if (driverRoutePoints.size() >= 2) {

            gc.setLineCap(StrokeLineCap.ROUND);
            gc.setLineJoin(StrokeLineJoin.ROUND);
            gc.setStroke(Color.rgb(245, 140, 20));
            gc.setLineWidth(4);
            gc.setLineDashes(10, 8);

            gc.beginPath();

            for (int i = 0; i < driverRoutePoints.size(); i++) {

                MapPoint point = driverRoutePoints.get(i);

                double x = getPointWorldX(point) - left;
                double y = latitudeToPixel(point.latitude(), zoom) - top;

                if (i == 0) {
                    gc.moveTo(x, y);
                } else {
                    gc.lineTo(x, y);
                }
            }

            gc.stroke();
            gc.setLineDashes((double[]) null);
        }

        // Водители
        for (MapDriver driver : drivers) {

            double x = getPointWorldX(
                    new MapPoint(driver.latitude(), driver.longitude())
            ) - left;
            double y = latitudeToPixel(driver.latitude(), zoom) - top;

            if (x < -20 || x > width + 20 || y < -20 || y > height + 20) {
                continue;
            }

            if(driverAppearance) {
                gc.setFill(Color.web("#20C878",0.20));
                gc.fillOval(x-25,y-25,50,50);
                gc.setFill(Color.web("#101C32")); gc.fillOval(x-17,y-17,34,34);
                gc.setStroke(Color.web("#20C878")); gc.setLineWidth(2.5); gc.strokeOval(x-17,y-17,34,34);
                // A compact car silhouette instead of a database id.
                gc.setFill(Color.web("#20C878")); gc.fillRoundRect(x-9,y-7,18,14,5,5);
                gc.setFill(Color.web("#101C32")); gc.fillRoundRect(x-6,y-4,12,5,2,2);
                gc.setFill(Color.WHITE); gc.fillRect(x-7,y+4,3,2); gc.fillRect(x+4,y+4,3,2);
            } else {
            boolean free = driver.status() == DriverStatus.AVAILABLE;
            Color carColor = free ? Color.web("#F4B942") : Color.web("#9AA8B8");
            gc.setFill(Color.color(carColor.getRed(), carColor.getGreen(), carColor.getBlue(), 0.22));
            gc.fillOval(x - 17, y - 17, 34, 34);
            gc.setFill(Color.web("#202A36"));
            gc.fillRoundRect(x - 12, y - 10, 24, 20, 8, 8);
            gc.setFill(carColor);
            gc.fillRoundRect(x - 10, y - 9, 20, 18, 7, 7);
            gc.setFill(Color.web("#263442"));
            gc.fillRoundRect(x - 6, y - 6, 12, 6, 4, 4);
            gc.fillRoundRect(x - 6, y + 1, 12, 5, 3, 3);
            gc.setFill(Color.WHITE);
            gc.fillRoundRect(x - 8, y - 8, 4, 2, 1, 1);
            gc.fillRoundRect(x + 4, y - 8, 4, 2, 1, 1);
            gc.setFill(Color.web("#263442"));
            gc.fillRoundRect(x - 8, y - 11, 5, 3, 2, 2);
            gc.fillRoundRect(x + 3, y - 11, 5, 3, 2, 2);
            gc.fillRoundRect(x - 8, y + 8, 5, 3, 2, 2);
            gc.fillRoundRect(x + 3, y + 8, 5, 3, 2, 2);
            }
        }
        if(driverAppearance) {
            if(presentationPickup!=null) drawMarker(gc,presentationPickup,left,top,"A",Color.web("#20C878"));
            if(presentationDestination!=null) drawMarker(gc,presentationDestination,left,top,"B",Color.web("#101C32"));
        }
        // Маркер подачи
        if (pickupPoint != null) {
            drawMarker(gc, pickupPoint, left, top, "P",
                    Color.rgb(30, 160, 80));
            drawAddressLabel(gc, pickupPoint, left, top, pickupAddressLabel);
        }

        // Маркер назначения
        if (destinationPoint != null) {
            drawMarker(gc, destinationPoint, left, top, "D",
                    Color.rgb(220, 55, 55));
            drawAddressLabel(gc, destinationPoint, left, top, destinationAddressLabel);
        }

        // Подсказка
        gc.setFill(driverAppearance ? Color.web("#101C32",0.94) : Color.rgb(255, 255, 255, 0.9));
        gc.fillRoundRect(10, 10, driverAppearance ? 255 : 245, 32, 12, 12);

        gc.setFill(driverAppearance ? Color.web("#FFFFFF") : Color.BLACK);
        gc.setFont(Font.font("System",12));

        String hint = driverAppearance ? "Выберите точку для ручных координат"
                : destinationPoint == null ? "Выберите точки на карте"
                : "Точки выбраны. Нажмите снова для сброса";

        gc.fillText(hint, 18, 29);

        // Авторство карты
        gc.setFill(driverAppearance ? Color.web("#101C32",0.92) : Color.rgb(255, 255, 255, 0.85));
        gc.fillRoundRect(width - 190, height - 27, 182, 20, 5, 5);

        gc.setFill(driverAppearance ? Color.web("#A8B5C8") : Color.BLACK);
        gc.setFont(Font.font(11));

        gc.fillText("© OpenStreetMap contributors",
                width - 184, height - 13);
    }

    private double getPointWorldX(MapPoint point) {

        double worldSize = TILE_SIZE * (double) (1 << zoom);

        double x = longitudeToPixel(point.longitude(), zoom);

        // Выбираем ближайшую копию мира при переносе через границу
        x += Math.round((centerWorldX - x) / worldSize) * worldSize;

        return x;
    }

    private void drawMarker(
            GraphicsContext gc,
            MapPoint point,
            double left,
            double top,
            String label,
            Color color) {

        double x = getPointWorldX(point) - left;
        double y = latitudeToPixel(point.latitude(), zoom) - top;

        if(driverAppearance) {
            gc.setFill(Color.web("#101C32",0.18)); gc.fillOval(x-20,y-16,40,40);
            gc.setFill(Color.WHITE); gc.fillOval(x-16,y-16,32,32);
            Color markerColor="P".equals(label) ? Color.web("#20C878") : "D".equals(label) ? Color.web("#101C32") : color;
            gc.setFill(markerColor); gc.fillOval(x-12,y-12,24,24);
            gc.setFill(markerColor.equals(Color.web("#20C878")) ? Color.web("#101C32") : Color.WHITE);
            gc.setFont(Font.font("System",javafx.scene.text.FontWeight.BOLD,12));
            gc.fillText(label,x-4,y+4);
            return;
        }
        gc.setFill(Color.WHITE);
        gc.fillOval(x - 12, y - 12, 24, 24);

        gc.setFill(color);
        gc.fillOval(x - 9, y - 9, 18, 18);

        gc.setFill(Color.WHITE);
        gc.setFont(Font.font("Arial", 11));
        gc.fillText(label, x - 4, y + 4);
    }

    private void drawAddressLabel(GraphicsContext gc, MapPoint point, double left,
                                  double top, String value) {
        if (value == null || value.isBlank()) return;
        double x = getPointWorldX(point) - left + 15;
        double y = latitudeToPixel(point.latitude(), zoom) - top - 13;
        String label = value.length() > 32 ? value.substring(0, 31) + "…" : value;
        gc.setFont(Font.font("System", javafx.scene.text.FontWeight.SEMI_BOLD, 11));
        double width = Math.min(230, gc.getFont().getSize() * label.length() * 0.58 + 14);
        x = Math.max(4, Math.min(getWidth() - width - 4, x));
        y = Math.max(40, Math.min(getHeight() - 8, y));
        gc.setFill(Color.web("#101C32", 0.92));
        gc.fillRoundRect(x, y - 13, width, 19, 7, 7);
        gc.setFill(Color.WHITE);
        gc.fillText(label, x + 7, y);
    }

    /** Release the driver dashboard's tile workers when its session ends. Call on the FX thread. */
    public void dispose() {
        disposed=true;
        if (trafficRefresh != null) trafficRefresh.stop();
        if (trafficDebounce != null) trafficDebounce.stop();
        executor.shutdownNow();
        tileCache.clear();
        failedTiles.clear();
    }

    public void setTrafficSegments(List<TrafficSegment> segments) {
        Runnable update = () -> {
            trafficSegments = segments == null ? List.of() : List.copyOf(segments);
            drawMap();
        };
        if (Platform.isFxApplicationThread()) update.run(); else Platform.runLater(update);
    }

    private void refreshTraffic() {
        if (disposed || getWidth() <= 0 || getHeight() <= 0
                || !trafficRequestRunning.compareAndSet(false, true)) return;
        double left = centerWorldX - getWidth() / 2, top = centerWorldY - getHeight() / 2;
        double right = left + getWidth(), bottom = top + getHeight();
        double worldSize = TILE_SIZE * (double) (1 << zoom);
        double west = left / worldSize * 360.0 - 180.0;
        double east = right / worldSize * 360.0 - 180.0;
        double north = pixelToLatitude(top, zoom), south = pixelToLatitude(bottom, zoom);
        String url = String.format(java.util.Locale.ROOT,
                "%s/api/traffic/map?south=%.7f&west=%.7f&north=%.7f&east=%.7f&limit=4000",
                trafficApiBase, south, west, north, east);
        executor.submit(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url))
                        .timeout(Duration.ofSeconds(12)).GET().build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    TrafficSegment[] segments = trafficMapper.readValue(response.body(), TrafficSegment[].class);
                    setTrafficSegments(List.of(segments));
                }
            } catch (Exception ignored) {
                // Keep last known overlay; the map remains usable offline.
            } finally {
                trafficRequestRunning.set(false);
            }
        });
    }

    private static double pixelToLatitude(double pixel, int zoom) {
        double worldSize = TILE_SIZE * (double) (1 << zoom);
        double mercator = Math.PI - 2.0 * Math.PI * pixel / worldSize;
        return Math.toDegrees(Math.atan(Math.sinh(mercator)));
    }

    private static Color trafficColor(TrafficSegment segment) {
        if (segment.closed()) return Color.web("#343B4A");
        double c = segment.congestionCoefficient();
        if (c < 1.1) return Color.web("#20C878");
        if (c < 1.3) return Color.web("#E7D34A");
        if (c < 1.55) return Color.web("#F29E38");
        if (c < 1.85) return Color.web("#E4534F");
        return Color.web("#B44FE2");
    }

    private void loadTile(String key) {
        if(disposed) return;

        Long failedAt = failedTiles.get(key);

        if (failedAt != null && System.currentTimeMillis() - failedAt
                < TILE_RETRY_DELAY_MS) {
            return;
        }

        if (!loadingTiles.add(key)) {
            return;
        }

        executor.submit(() -> {

            try {

                String url = "https://tile.openstreetmap.org/"
                        + key + ".png";

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "SmartTaxiCourseProject/1.0")
                        .GET()
                        .build();

                HttpResponse<byte[]> response = httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.ofByteArray()
                );

                if (response.statusCode() == 200) {

                    Image image = new Image(
                            new ByteArrayInputStream(response.body())
                    );

                    failedTiles.remove(key);

                    Platform.runLater(() -> {
                        if(disposed) return;
                        tileCache.put(key, image);
                        drawMap();
                    });

                } else {

                    failedTiles.put(key, System.currentTimeMillis());
                    System.err.println(
                            "Ошибка загрузки тайла: HTTP "
                                    + response.statusCode()
                    );
                }

            } catch (Exception e) {

                failedTiles.put(key, System.currentTimeMillis());
                    System.err.println(
                        "Ошибка загрузки карты: " + e.getMessage()
                );

            } finally {
                loadingTiles.remove(key);
            }
        });
    }

    private static double longitudeToPixel(double longitude, int zoom) {

        double x = (longitude + 180.0) / 360.0;

        return x * TILE_SIZE * (1 << zoom);
    }

    private static double latitudeToPixel(double latitude, int zoom) {

        double latRad = Math.toRadians(latitude);

        double mercator = Math.log(
                Math.tan(latRad) + 1.0 / Math.cos(latRad)
        );

        double y = (1.0 - mercator / Math.PI) / 2.0;

        return y * TILE_SIZE * (1 << zoom);
    }
}
