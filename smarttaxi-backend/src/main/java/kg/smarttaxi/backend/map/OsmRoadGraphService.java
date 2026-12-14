package kg.smarttaxi.backend.map;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.geo.GeoUtils;
import kg.smarttaxi.common.routing.NodeSpatialIndex;
import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Загружает дорожный граф из OpenStreetMap (или локального кэша).
 * Область режется на тайлы: каждый скачивается и кэшируется отдельно.
 * Загрузка идёт в фоне при старте приложения, а не в HTTP-запросе.
 */
@Service
public class OsmRoadGraphService implements RoadNetworkProvider {

    private static final Logger log =
            LoggerFactory.getLogger(OsmRoadGraphService.class);

    // Несколько серверов на случай недоступности основного
    private static final String DEFAULT_OVERPASS_URLS =
            "https://overpass-api.de/api/interpreter,"
                    + "https://overpass.private.coffee/api/interpreter,"
                    + "https://overpass.kumi.systems/api/interpreter";

    // Сколько раз пройти по всем серверам для одного тайла
    private static final int TILE_ATTEMPT_ROUNDS = 5;

    private static final String HIGHWAY_TYPES =
            "motorway|trunk|primary|secondary|tertiary|unclassified"
                    + "|residential|living_street|service"
                    + "|motorway_link|trunk_link|primary_link"
                    + "|secondary_link|tertiary_link";

    private static final Pattern SPEED_PATTERN =
            Pattern.compile("(\\d+(?:\\.\\d+)?)");

    // Версия запроса входит в имя кэша: изменили запрос - кэш обновится
    private static final String QUERY_VERSION = "v2";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String bbox;
    private final double south;
    private final double west;
    private final double north;
    private final double east;
    private final Path cacheDir;

    // Размер тайла в градусах (0.05 ~ 5.5 км по широте)
    @Value("${smarttaxi.osm.tile-size-degrees:0.05}")
    private double tileSizeDegrees = 0.05;

    @Value("${smarttaxi.osm.overpass-urls:" + DEFAULT_OVERPASS_URLS + "}")
    private String overpassUrls = DEFAULT_OVERPASS_URLS;

    // Вежливые паузы, чтобы не перегружать публичные серверы
    private long tilePauseMs = 500;
    private long retryPauseMs = 5_000;

    private volatile RoadNetwork network;
    private volatile String lastError;
    private final AtomicBoolean loading = new AtomicBoolean(false);

    public OsmRoadGraphService(
            ObjectMapper objectMapper,
            @Value("${smarttaxi.osm.bbox:42.800,74.450,42.930,74.740}")
            String bbox,
            @Value("${smarttaxi.osm.cache-dir:}") String cacheDir
    ) {
        this.objectMapper = objectMapper;

        double[] box = parseBbox(bbox);
        this.bbox = bbox.replace(" ", "");
        this.south = box[0];
        this.west = box[1];
        this.north = box[2];
        this.east = box[3];

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        this.cacheDir = (cacheDir == null || cacheDir.isBlank())
                ? Path.of(System.getProperty("user.home"), ".smarttaxi")
                : Path.of(cacheDir);
    }

    /** Только для тестов: свои серверы, мелкие тайлы и без пауз. */
    void configureForTest(String urls, double tileSize) {
        this.overpassUrls = urls;
        this.tileSizeDegrees = tileSize;
        this.tilePauseMs = 0;
        this.retryPauseMs = 0;
    }

    // ---------- Публичный API ----------

    @EventListener(ApplicationReadyEvent.class)
    public void loadInBackgroundOnStartup() {
        startLoading();
    }

    /** Запускает фоновую загрузку, если она ещё не идёт и граф не готов. */
    public boolean startLoading() {

        if (network != null || !loading.compareAndSet(false, true)) {
            return false;
        }

        lastError = null;

        Thread thread = new Thread(this::loadSafely, "road-graph-loader");
        thread.setDaemon(true);
        thread.start();

        return true;
    }

    @Override
    public RoadNetwork getNetwork() {

        RoadNetwork current = network;

        if (current != null) {
            return current;
        }

        String error = lastError;

        // Если прошлая попытка упала, запускаем новую
        startLoading();

        if (error != null) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Не удалось загрузить дорожные данные (" + error
                            + "). Повторная попытка запущена."
            );
        }

        throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Дорожная сеть ещё загружается. "
                        + "Повторите запрос через несколько секунд."
        );
    }

    public GraphStatus status() {

        RoadNetwork current = network;

        if (current != null) {
            return new GraphStatus(
                    "READY",
                    current.graph().getNodeCount(),
                    current.graph().getEdgeCount(),
                    null
            );
        }

        if (loading.get()) {
            return new GraphStatus("LOADING", 0, 0, null);
        }

        String error = lastError;

        return error != null
                ? new GraphStatus("FAILED", 0, 0, error)
                : new GraphStatus("NOT_STARTED", 0, 0, null);
    }

    // ---------- Загрузка ----------

    private void loadSafely() {
        try {
            network = buildNetwork();
            log.info("Дорожная сеть готова: узлов={}, рёбер={}",
                    network.graph().getNodeCount(),
                    network.graph().getEdgeCount());

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            lastError = "загрузка прервана";

        } catch (Exception e) {
            lastError = e.getMessage() != null
                    ? e.getMessage() : e.getClass().getSimpleName();
            log.error("Не удалось загрузить дорожную сеть", e);

        } finally {
            loading.set(false);
        }
    }

    /** Package-private: вызывается из тестов. */
    RoadNetwork buildNetwork() throws Exception {

        OsmData data = new OsmData();
        List<double[]> tiles = splitIntoTiles();

        log.info("Область {} разбита на {} тайлов", bbox, tiles.size());

        int index = 0;

        for (double[] tile : tiles) {

            index++;

            String tileBbox = formatBbox(tile);
            Path cache = tileCacheFile(tileBbox);

            if (readTileFromCache(cache, data)) {
                log.info("Тайл {}/{}: из кэша", index, tiles.size());
                continue;
            }

            String body = downloadTile(tileBbox);

            // Сначала проверяем и разбираем, и только потом кэшируем:
            // на диск не попадёт пустой или обрезанный ответ
            readInto(body, data);
            saveCache(cache, body);

            log.info("Тайл {}/{}: загружен с сервера", index, tiles.size());

            if (tilePauseMs > 0 && index < tiles.size()) {
                Thread.sleep(tilePauseMs);
            }
        }

        RoadGraph graph = buildGraph(data);

        return new RoadNetwork(
                graph,
                new NodeSpatialIndex(graph.getAllNodes())
        );
    }

    private List<double[]> splitIntoTiles() {

        int rows = (int) Math.ceil((north - south) / tileSizeDegrees - 1e-9);
        int cols = (int) Math.ceil((east - west) / tileSizeDegrees - 1e-9);

        List<double[]> tiles = new ArrayList<>();

        for (int r = 0; r < Math.max(rows, 1); r++) {
            for (int c = 0; c < Math.max(cols, 1); c++) {
                tiles.add(new double[]{
                        south + r * tileSizeDegrees,
                        west + c * tileSizeDegrees,
                        Math.min(south + (r + 1) * tileSizeDegrees, north),
                        Math.min(west + (c + 1) * tileSizeDegrees, east)
                });
            }
        }

        return tiles;
    }

    private static String formatBbox(double[] tile) {
        return String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f",
                tile[0], tile[1], tile[2], tile[3]);
    }

    // Один файл кэша на тайл: после сбоя загрузка продолжится с него
    private Path tileCacheFile(String tileBbox) {
        return cacheDir.resolve(
                "osm-roads-" + QUERY_VERSION + "-"
                        + tileBbox.replace(',', '_') + ".json"
        );
    }

    private boolean readTileFromCache(Path file, OsmData data) {

        if (!Files.exists(file)) {
            return false;
        }

        try {
            readInto(Files.readString(file, StandardCharsets.UTF_8), data);
            return true;

        } catch (Exception e) {
            log.warn("Кэш тайла {} непригоден ({}), загружаем заново",
                    file.getFileName(), e.getMessage());
            return false;
        }
    }

    private void saveCache(Path file, String body) {

        try {
            Files.createDirectories(file.getParent());

            Path temp = file.resolveSibling(file.getFileName() + ".tmp");

            Files.writeString(temp, body, StandardCharsets.UTF_8);

            try {
                Files.move(temp, file,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file,
                        StandardCopyOption.REPLACE_EXISTING);
            }

        } catch (IOException e) {
            // Не удалось закэшировать - не повод ронять загрузку
            log.warn("Не удалось сохранить кэш: {}", e.getMessage());
        }
    }

    private String buildQuery(String tileBbox) {
        return "[out:json][timeout:60];"
                + "way[\"highway\"~\"^(" + HIGHWAY_TYPES + ")$\"]"
                // Не ездим по закрытым дорогам, парковкам и дворовым проездам
                + "[\"access\"!~\"^(no|private)$\"]"
                + "[\"motor_vehicle\"!~\"^(no|private)$\"]"
                + "[\"service\"!~\"^(parking_aisle|driveway|drive-through"
                + "|emergency_access)$\"]"
                + "(" + tileBbox + ");"
                + "(._;>;);"
                + "out body;";
    }

    private String downloadTile(String tileBbox) throws Exception {

        String encodedQuery = "data=" + URLEncoder.encode(
                buildQuery(tileBbox), StandardCharsets.UTF_8
        );

        List<String> endpoints = new ArrayList<>();

        for (String url : overpassUrls.split(",")) {
            if (!url.isBlank()) {
                endpoints.add(url.trim());
            }
        }

        Exception lastException = null;

        for (int round = 0; round < TILE_ATTEMPT_ROUNDS; round++) {

            for (String endpoint : endpoints) {

                try {
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create(endpoint))
                            .timeout(Duration.ofSeconds(90))
                            .header("Content-Type",
                                    "application/x-www-form-urlencoded; "
                                            + "charset=UTF-8")
                            .header("User-Agent",
                                    "SmartTaxiCourseProject/1.0")
                            .header("Accept", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    encodedQuery, StandardCharsets.UTF_8))
                            .build();

                    HttpResponse<String> response = httpClient.send(
                            request, HttpResponse.BodyHandlers.ofString()
                    );

                    String body = response.body();

                    if (response.statusCode() != 200
                            || body == null || body.isBlank()) {
                        throw new IOException(
                                "HTTP " + response.statusCode() + ": "
                                        + (body == null ? "" : body.substring(
                                        0, Math.min(150, body.length())))
                        );
                    }

                    // HTTP 200, но Overpass сообщает об ошибке в remark:
                    // пробуем другой сервер
                    if (looksLikeOverpassError(body)) {
                        throw new IOException("Overpass: runtime error");
                    }

                    return body;

                } catch (IOException e) {
                    lastException = e;
                    log.warn("Сервер {} не подошёл для тайла {}: {}",
                            endpoint, tileBbox, e.toString());
                }
            }

            if (round + 1 < TILE_ATTEMPT_ROUNDS && retryPauseMs > 0) {

                long pause = retryPauseMs << round;

                log.info("Все серверы заняты, ждём {} с и пробуем снова",
                        pause / 1000);

                Thread.sleep(pause);
            }
        }

        throw new IllegalStateException(
                "не удалось загрузить тайл " + tileBbox + " ни с одного "
                        + "сервера Overpass (последняя ошибка: "
                        + (lastException == null
                        ? "нет" : lastException.toString())
                        + "). Загруженные тайлы сохранены, повтор продолжит "
                        + "с этого места",
                lastException
        );
    }

    private static boolean looksLikeOverpassError(String body) {

        int n = body.length();
        String head = body.substring(0, Math.min(1000, n));
        String tail = body.substring(Math.max(0, n - 1000));

        return (head.contains("\"remark\"") && head.contains("runtime error"))
                || (tail.contains("\"remark\"")
                && tail.contains("runtime error"));
    }

    // ---------- Разбор данных OSM ----------

    /** Дорога из OSM в компактном виде (без дерева JSON). */
    private record WayData(
            long osmWayId,
            String roadType,
            String roadName,
            double speedKmh,
            boolean oneWay,
            long[] nodeIds
    ) {
    }

    /** Накопитель данных со всех тайлов. Дороги на стыках тайлов приходят
     *  дважды, поэтому дороги хранятся по id OSM: дублей рёбер не будет. */
    private static final class OsmData {
        final Map<Long, RoadNode> nodes = new HashMap<>();
        final Map<Long, WayData> ways = new HashMap<>();
    }

    /** Package-private: разбор одного ответа целиком (используется в тестах). */
    RoadGraph parseGraph(String json) throws Exception {
        OsmData data = new OsmData();
        readInto(json, data);
        return buildGraph(data);
    }

    /**
     * Потоковый разбор: элементы читаются по одному, а не всё дерево JSON
     * сразу. Пустой список elements допустим (тайл без дорог, например
     * поле или горы), а ошибка Overpass в remark - нет.
     */
    private void readInto(String json, OsmData data) throws Exception {

        String remark = "";

        try (JsonParser parser = objectMapper.getFactory().createParser(json)) {

            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IllegalStateException(
                        "Ответ OpenStreetMap не является JSON-объектом"
                );
            }

            while (parser.nextToken() == JsonToken.FIELD_NAME) {

                String field = parser.currentName();
                JsonToken value = parser.nextToken();

                if ("elements".equals(field)
                        && value == JsonToken.START_ARRAY) {

                    while (parser.nextToken() == JsonToken.START_OBJECT) {

                        JsonNode element = objectMapper.readTree(parser);
                        String type = element.path("type").asText();

                        if ("node".equals(type)) {

                            RoadNode node = new RoadNode(
                                    element.path("id").asLong(),
                                    element.path("lat").asDouble(),
                                    element.path("lon").asDouble()
                            );

                            data.nodes.put(node.id(), node);

                        } else if ("way".equals(type)) {
                            data.ways.put(
                                    element.path("id").asLong(),
                                    toWayData(element)
                            );
                        }
                    }

                } else if ("remark".equals(field)) {
                    // Overpass при перегрузке отвечает HTTP 200 с remark
                    remark = parser.getValueAsString("");

                } else {
                    parser.skipChildren();
                }
            }
        }

        if (remark.contains("runtime error")) {
            throw new IllegalStateException(
                    "Overpass вернул ошибку: " + remark
            );
        }
    }

    private RoadGraph buildGraph(OsmData data) {

        RoadGraph graph = new RoadGraph();

        for (RoadNode node : data.nodes.values()) {
            graph.addNode(node);
        }

        for (WayData way : data.ways.values()) {

            long[] ids = way.nodeIds();

            for (int i = 0; i < ids.length - 1; i++) {

                RoadNode from = data.nodes.get(ids[i]);
                RoadNode to = data.nodes.get(ids[i + 1]);

                if (from == null || to == null) {
                    continue;
                }

                double distance = GeoUtils.distanceMeters(
                        from.latitude(), from.longitude(),
                        to.latitude(), to.longitude()
                );

                if (distance <= 0) {
                    continue;
                }

                RoadEdge edge = new RoadEdge(
                        from.id(), to.id(), distance,
                        way.speedKmh(), way.roadType(), way.osmWayId(), way.roadName()
                );

                if (way.oneWay()) {
                    graph.addEdge(edge);
                } else {
                    graph.addBidirectionalEdge(edge);
                }
            }
        }

        int nodesBefore = graph.getNodeCount();

        // Оставляем только связную часть: иначе A* может "не найти
        // маршрут" из-за точки на тупиковой или изолированной дороге
        RoadGraph connected = graph.largestStronglyConnectedComponent();

        if (connected.getNodeCount() == 0) {
            throw new IllegalStateException(
                    "В загруженных данных нет пригодных для проезда дорог"
            );
        }

        log.info("Граф: узлов {} -> {} после отсева несвязных участков",
                nodesBefore, connected.getNodeCount());

        return connected;
    }

    private static WayData toWayData(JsonNode way) {

        JsonNode tags = way.path("tags");
        String roadType = tags.path("highway").asText("unknown");
        String roadName = firstText(tags, "name", "name:ru", "name:ky", "ref");

        List<Long> ids = new ArrayList<>();

        for (JsonNode reference : way.path("nodes")) {
            ids.add(reference.asLong());
        }

        // oneway=-1: движение против порядка узлов в линии
        if ("-1".equals(tags.path("oneway").asText())) {
            Collections.reverse(ids);
        }

        return new WayData(
                way.path("id").asLong(),
                roadType,
                roadName,
                getSpeed(tags, roadType),
                isOneWay(tags, roadType),
                ids.stream().mapToLong(Long::longValue).toArray()
        );
    }

    private static String firstText(JsonNode tags, String... names) {
        for (String name : names) {
            String value = tags.path(name).asText("").trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static boolean isOneWay(JsonNode tags, String roadType) {

        String oneway = tags.path("oneway").asText("");

        if (oneway.isEmpty()) {
            // По соглашению OSM эти дороги односторонние без тега
            return "roundabout".equals(tags.path("junction").asText())
                    || "motorway".equals(roadType)
                    || "motorway_link".equals(roadType);
        }

        return switch (oneway) {
            case "yes", "1", "true", "-1" -> true;
            default -> false;
        };
    }

    private static double getSpeed(JsonNode tags, String roadType) {

        String maxSpeed = tags.path("maxspeed").asText("");

        if (!maxSpeed.isBlank()) {

            Matcher matcher = SPEED_PATTERN.matcher(maxSpeed);

            if (matcher.find()) {

                double speed = Double.parseDouble(matcher.group(1));

                if (maxSpeed.toLowerCase(Locale.ROOT).contains("mph")) {
                    speed *= 1.60934;
                }

                if (speed > 0) {
                    return speed;
                }
            }
        }

        return switch (roadType) {
            case "motorway" -> 100;
            case "trunk" -> 80;
            case "primary", "motorway_link", "trunk_link" -> 60;
            case "secondary", "primary_link" -> 50;
            case "tertiary", "secondary_link", "tertiary_link" -> 40;
            case "living_street" -> 10;
            case "service" -> 15;
            default -> 30;
        };
    }

    private static double[] parseBbox(String value) {

        String[] parts = value == null ? new String[0] : value.split(",");

        if (parts.length != 4) {
            throw new IllegalArgumentException(
                    "smarttaxi.osm.bbox: ожидается "
                            + "south,west,north,east");
        }

        double[] numbers = new double[4];

        for (int i = 0; i < 4; i++) {
            numbers[i] = Double.parseDouble(parts[i].trim());
        }

        if (numbers[0] >= numbers[2] || numbers[1] >= numbers[3]) {
            throw new IllegalArgumentException(
                    "smarttaxi.osm.bbox: south < north и west < east");
        }

        return numbers;
    }
}
