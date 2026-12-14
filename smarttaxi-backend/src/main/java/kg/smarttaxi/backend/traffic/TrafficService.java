package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.routing.EdgeTravelTime;
import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import kg.smarttaxi.common.traffic.TrafficEventRequest;
import kg.smarttaxi.common.traffic.TrafficEventHistory;
import kg.smarttaxi.common.traffic.TrafficEventView;
import kg.smarttaxi.common.traffic.TrafficSegment;
import kg.smarttaxi.common.traffic.TrafficSummary;
import kg.smarttaxi.common.traffic.TrafficSimulationRun;
import kg.smarttaxi.common.driver.DriverMapMarker;
import kg.smarttaxi.common.driver.DriverStatus;
import org.springframework.dao.DataAccessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Single source of truth for automatic and manually overridden road state. */
@Service
public class TrafficService {
    public static final ZoneId BISHKEK = ZoneId.of("Asia/Bishkek");
    private final JdbcTemplate jdbc;
    private final AutomaticTrafficModel model;
    private final ObjectMapper objectMapper;
    private final AtomicReference<TrafficScenario> simulationScenario = new AtomicReference<>(TrafficScenario.AUTO);
    private volatile Map<TrafficEdgeKey, List<ManualTrafficOverride>> overrides = Map.of();
    private volatile Map<TrafficEdgeKey, TrafficEdgeState> observedTraffic = Map.of();
    private volatile Map<TrafficEdgeKey, Long> edgeIds = Map.of();
    private volatile Instant cacheUntil = Instant.EPOCH;
    private volatile boolean schemaAvailable = true;
    private static final double HEAVY_THRESHOLD = 1.3; // как в level(): HEAVY начинается с 1.3
    private final Object summaryLock = new Object();
    private volatile TrafficSummary summaryCache;
    private volatile Instant summaryCacheUntil = Instant.EPOCH;
    private volatile Instant edgeIdsUntil = Instant.EPOCH;

    @org.springframework.beans.factory.annotation.Value("${smarttaxi.traffic.observation-ttl-seconds:900}") private long observedTtlSeconds;

    public TrafficService(JdbcTemplate jdbc, AutomaticTrafficModel model, ObjectMapper objectMapper) { this.jdbc = jdbc; this.model = model; this.objectMapper=objectMapper; }

    public TrafficScenario scenario() { return simulationScenario.get(); }

    public TrafficScenario setScenario(TrafficScenario value) {
        simulationScenario.set(Objects.requireNonNull(value));
        summaryCacheUntil = Instant.EPOCH;
        return value;
    }

    public EdgeTravelTime costs(RoadGraph graph, Instant at) {
        refreshCachesIfNeeded(at);
        return edge -> state(graph, edge, at, false).travelSeconds(edge);
    }

    public EdgeTravelTime simulationCosts(RoadGraph graph, Instant virtualTime) {
        refreshCachesIfNeeded(virtualTime);
        return edge -> state(graph, edge, virtualTime, true).travelSeconds(edge);
    }

    public TrafficEdgeState state(RoadGraph graph, RoadEdge edge, Instant at) {
        return state(graph,edge,at,false);
    }

    private TrafficEdgeState state(RoadGraph graph, RoadEdge edge, Instant at, boolean simulation) {
        refreshCachesIfNeeded(at);
        TrafficEdgeKey key = key(edge);
        String direction = AutomaticTrafficModel.direction(graph, edge);
        TrafficEdgeState manual = ManualTrafficResolver.resolve(overrides.getOrDefault(key,List.of()),at,direction);
        if (manual != null)

            return new TrafficEdgeState(manual.coefficient(), manual.congestionLevel(), direction,
                    "MANUAL", manual.closed(), manual.updatedAt(), manual.validUntil(), manual.roadEdgeId(), 0);
        TrafficEdgeState observed = simulation ? null : observedTraffic.get(key);
        if (observed != null && observed.updatedAt() != null
                && observed.updatedAt().plusSeconds(observedTtlSeconds).isAfter(at)) {
            double speed = observed.effectiveSpeedOverrideKmh();
            double factor = Math.max(1.0, edge.speedKmh() / speed);
            return new TrafficEdgeState(factor, level(factor), direction, observed.source(),
                    false, observed.updatedAt(), observed.validUntil(), edgeIds.get(key), speed);
        }
        double coefficient = model.coefficient(graph, edge, at, simulation ? simulationScenario.get() : TrafficScenario.AUTO);
        return new TrafficEdgeState(coefficient, level(coefficient), direction,
                "AUTOMATIC", false, at, nextBoundary(at), edgeIds.get(key), 0);
    }

    public List<TrafficSegment> map(RoadGraph graph, double south, double west,
                                    double north, double east, int limit) {
        return map(graph, south, west, north, east, limit, 19);
    }

    public List<TrafficSegment> map(RoadGraph graph, double south, double west,
                                    double north, double east, int limit, int zoom) {
        if (!validBounds(south, west, north, east)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Некорректная область карты.");
        }
        Instant now = Instant.now();
        refreshCachesIfNeeded(now);
        int max = Math.max(1, Math.min(limit, 10_000));
        int minRank = minRankForZoom(zoom);
        record Candidate(RoadNode from, RoadNode to, RoadEdge edge, int rank) { }
        List<Candidate> candidates = new ArrayList<>();
        double margin = 0.01;
        for (RoadNode from : graph.getNodesInBounds(south - margin, west - margin, north + margin, east + margin)) {
            for (RoadEdge edge : graph.getOutgoingEdges(from.id())) {
                RoadNode to = graph.getNode(edge.toNodeId());
                if (to == null || !intersects(from, to, south, west, north, east)) continue;
                int rank = roadRank(edge.roadType());
                if (rank < minRank) continue;
                candidates.add(new Candidate(from, to, edge, rank));
            }
        }
        // Если участков больше лимита — остаются самые важные дороги (сортировка устойчивая).
        if (candidates.size() > max) candidates.sort((a, b) -> Integer.compare(b.rank(), a.rank()));
        List<TrafficSegment> result = new ArrayList<>(Math.min(max, candidates.size()));
        for (Candidate c : candidates) {
            if (result.size() >= max) break;
            RoadEdge edge = c.edge();
            TrafficEdgeState s = state(graph, edge, now);
            result.add(new TrafficSegment(s.roadEdgeId(), edge.osmWayId(),
                    edge.fromNodeId(), edge.toNodeId(), edge.roadName(), s.direction(),
                    s.congestionLevel(), s.coefficient(), edge.speedKmh(),
                    s.effectiveSpeed(edge), s.source(), s.updatedAt(), s.validUntil(),
                    s.closed(), edge.lengthMeters(), c.from().latitude(), c.from().longitude(),
                    c.to().latitude(), c.to().longitude()));
        }
        return List.copyOf(result);
    }

    private static int roadRank(String type) {
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        if (t.startsWith("motorway") || t.startsWith("trunk")) return 5;
        if (t.startsWith("primary")) return 4;
        if (t.startsWith("secondary")) return 3;
        if (t.startsWith("tertiary")) return 2;
        if (t.startsWith("residential") || t.startsWith("unclassified") || t.startsWith("living_street")) return 1;
        return 0;
    }

    private static int minRankForZoom(int zoom) {
        if (zoom <= 12) return 3;   // secondary и выше
        if (zoom == 13) return 2;   // tertiary и выше
        if (zoom == 14) return 1;   // + жилые улицы
        return 0;                   // всё
    }

    public TrafficSummary summary(RoadGraph graph) {
        Instant now = Instant.now();
        TrafficSummary cached = summaryCache;
        if (cached != null && now.isBefore(summaryCacheUntil)) return cached;
        synchronized (summaryLock) {
            now = Instant.now();
            if (summaryCache != null && now.isBefore(summaryCacheUntil)) return summaryCache;
            long total = 0, heavy = 0, closed = 0;
            double lengthSum = 0, timeSum = 0;
            for (RoadNode from : graph.getAllNodes()) for (RoadEdge edge : graph.getOutgoingEdges(from.id())) {
                TrafficEdgeState state = state(graph, edge, now);
                total++;
                if (state.closed()) { closed++; continue; }
                if (state.coefficient() >= HEAVY_THRESHOLD) heavy++;
                double v = state.effectiveSpeed(edge);
                if (v > 0 && Double.isFinite(v)) {
                    lengthSum += edge.lengthMeters();
                    timeSum += edge.lengthMeters() / (v / 3.6);
                }
            }
            long activeSims = 0;
            try {
                activeSims = Optional.ofNullable(jdbc.queryForObject(
                        "SELECT count(*) FROM simulation_runs WHERE status IN ('CREATED','RUNNING')", Long.class)).orElse(0L);
            } catch (DataAccessException ignored) { /* optional until the simulation schema is available */ }
            double average = timeSum > 0 ? lengthSum / timeSum * 3.6 : 0;
            TrafficSummary result = new TrafficSummary((int) Math.min(Integer.MAX_VALUE, total), (int) heavy,
                    (int) closed, average, activeEventCount(now), activeSims,
                    simulationScenario.get().name(), now.toString());
            summaryCache = result;
            summaryCacheUntil = now.plusSeconds(10);
            return result;
        }
    }

    public List<TrafficEventView> events() {
        ensureSchema();
        return jdbc.query("""
                SELECT ev.id, ev.road_edge_id, re.osm_way_id, ev.direction,
                       ev.congestion_level, ev.coefficient, ev.starts_at, ev.ends_at,
                       ev.reason, ev.closed, ev.priority, ev.enabled, ev.created_at, ev.updated_at,
                       '' AS road_name
                FROM smarttaxi_traffic_events ev
                JOIN road_edges re ON re.id = ev.road_edge_id
                ORDER BY ev.enabled DESC, ev.priority DESC, ev.created_at ASC, ev.id ASC
                """, (rs, n) -> new TrafficEventView(rs.getLong("id"), rs.getLong("road_edge_id"),
                rs.getLong("osm_way_id"), rs.getString("road_name"), rs.getString("direction"),
                rs.getString("congestion_level"), rs.getDouble("coefficient"),
                instant(rs.getTimestamp("starts_at")), instant(rs.getTimestamp("ends_at")),
                rs.getString("reason"), rs.getBoolean("closed"), rs.getInt("priority"),
                rs.getBoolean("enabled"), instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("updated_at"))));
    }

    public List<TrafficEventHistory> history(long eventId) {
        ensureSchema();
        eventById(eventId);
        return jdbc.query("SELECT id,event_id,actor_user_id,action,before_data::text AS before_data,after_data::text AS after_data,changed_at FROM smarttaxi_traffic_event_history WHERE event_id=? ORDER BY changed_at DESC,id DESC",
                (rs,n)->new TrafficEventHistory(rs.getLong("id"),rs.getLong("event_id"),rs.getLong("actor_user_id"),rs.getString("action"),rs.getString("before_data"),rs.getString("after_data"),instant(rs.getTimestamp("changed_at"))),eventId);
    }

    public List<TrafficSimulationRun> simulations() {
        return jdbc.query("SELECT id,name,algorithm_name,status,driver_count,order_count,traffic_level,started_at,finished_at FROM simulation_runs ORDER BY id DESC LIMIT 100",
                (rs,n)->new TrafficSimulationRun(rs.getLong("id"),rs.getString("name"),rs.getString("algorithm_name"),rs.getString("status"),rs.getInt("driver_count"),rs.getInt("order_count"),rs.getString("traffic_level"),instant(rs.getTimestamp("started_at")),instant(rs.getTimestamp("finished_at"))));
    }

    public List<DriverMapMarker> simulationVehicles(long runId) {
        return jdbc.query("""
                SELECT DISTINCT ON (dp.id) dp.id AS driver_id,dp.status,loc.latitude,loc.longitude
                FROM driver_locations loc JOIN driver_profiles dp ON dp.id=loc.driver_id
                WHERE loc.source='SIMULATION' AND loc.simulation_run_id=?
                ORDER BY dp.id,loc.recorded_at DESC,loc.id DESC
                """,(rs,n)->new DriverMapMarker(rs.getLong("driver_id"),rs.getDouble("latitude"),rs.getDouble("longitude"),DriverStatus.valueOf(rs.getString("status"))),runId);
    }

    @Transactional
    public TrafficEventView create(TrafficEventRequest request, long actorId) {
        validate(request);
        ensureSchema();
        if (!edgeExists(request.roadEdgeId())) throw new ApiException(HttpStatus.NOT_FOUND, "Дорожный участок не найден.");
        long id = jdbc.queryForObject("""
                INSERT INTO smarttaxi_traffic_events
                  (road_edge_id,direction,congestion_level,coefficient,starts_at,ends_at,reason,closed,priority,enabled,created_by_user_id,updated_by_user_id)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """, Long.class, request.roadEdgeId(), request.direction(), request.congestionLevel(),
                request.coefficient(), Timestamp.from(request.startsAt()), Timestamp.from(request.endsAt()),
                request.reason().trim(), request.closed(), request.priority(), request.enabled(), actorId, actorId);
        writeHistory(id, actorId, "CREATED", null, eventJson(request));
        invalidate();
        return eventById(id);
    }

    @Transactional
    public TrafficEventView update(long id, TrafficEventRequest request, long actorId) {
        validate(request);
        ensureSchema();
        if (!edgeExists(request.roadEdgeId())) throw new ApiException(HttpStatus.NOT_FOUND, "Дорожный участок не найден.");
        TrafficEventView before = eventById(id);
        jdbc.update("""
                UPDATE smarttaxi_traffic_events SET road_edge_id=?,direction=?,congestion_level=?,coefficient=?,starts_at=?,ends_at=?,reason=?,closed=?,priority=?,enabled=?,updated_by_user_id=?,updated_at=CURRENT_TIMESTAMP
                WHERE id=?
                """, request.roadEdgeId(), request.direction(), request.congestionLevel(), request.coefficient(),
                Timestamp.from(request.startsAt()), Timestamp.from(request.endsAt()), request.reason().trim(),
                request.closed(), request.priority(), request.enabled(), actorId, id);
        writeHistory(id, actorId, "UPDATED", eventJson(before), eventJson(request));
        invalidate();
        return eventById(id);
    }

    @Transactional
    public TrafficEventView setEnabled(long id, boolean enabled, long actorId) {
        ensureSchema();
        TrafficEventView before = eventById(id);
        jdbc.update("UPDATE smarttaxi_traffic_events SET enabled=?,updated_by_user_id=?,updated_at=CURRENT_TIMESTAMP WHERE id=?", enabled, actorId, id);
        writeHistory(id, actorId, enabled ? "ENABLED" : "DISABLED", eventJson(before), "{\"enabled\":" + enabled + "}");
        invalidate();
        return eventById(id);
    }

    private void refreshCachesIfNeeded(Instant now) {
        Instant wallNow=Instant.now();
        if (wallNow.isBefore(cacheUntil)) return;
        synchronized (this) {
            wallNow=Instant.now();
            Map<TrafficEdgeKey, Long> ids = new HashMap<>();
            if (wallNow.isAfter(edgeIdsUntil) || edgeIds.isEmpty()) {
                try {
                    jdbc.query("""
                            SELECT re.id, re.osm_way_id, src.osm_node_id AS from_osm_id, dst.osm_node_id AS to_osm_id
                            FROM road_edges re
                            JOIN road_nodes src ON src.id=re.source_node_id
                            JOIN road_nodes dst ON dst.id=re.target_node_id
                            """, rs -> { ids.put(new TrafficEdgeKey(rs.getLong("osm_way_id"),
                            rs.getLong("from_osm_id"), rs.getLong("to_osm_id")), rs.getLong("id")); });
                    edgeIds = Map.copyOf(ids);
                    schemaAvailable = true;
                    edgeIdsUntil = wallNow.plusSeconds(600);
                } catch (DataAccessException ex) {
                    edgeIds = Map.of();
                    schemaAvailable = false;
                    edgeIdsUntil = Instant.EPOCH;
                }
            }
            Map<TrafficEdgeKey, List<ManualTrafficOverride>> active = new HashMap<>();
            if (schemaAvailable) {
                try {
                    jdbc.query("""
                            SELECT ev.id AS event_id, ev.road_edge_id, re.osm_way_id, src.osm_node_id AS from_osm_id,
                                   dst.osm_node_id AS to_osm_id, ev.direction, ev.congestion_level,
                                   ev.coefficient, ev.closed, ev.priority, ev.updated_at, ev.created_at, ev.starts_at, ev.ends_at
                            FROM smarttaxi_traffic_events ev
                            JOIN road_edges re ON re.id=ev.road_edge_id
                            JOIN road_nodes src ON src.id=re.source_node_id
                            JOIN road_nodes dst ON dst.id=re.target_node_id
                            WHERE ev.enabled=true AND ev.ends_at>?
                            ORDER BY ev.priority DESC, ev.created_at ASC, ev.id ASC
                            """, rs -> {
                        TrafficEdgeKey key = new TrafficEdgeKey(rs.getLong("osm_way_id"),
                                rs.getLong("from_osm_id"), rs.getLong("to_osm_id"));
                        TrafficEdgeState state = new TrafficEdgeState(rs.getDouble("coefficient"),
                                rs.getString("congestion_level"), rs.getString("direction"), "MANUAL",
                                rs.getBoolean("closed"), instant(rs.getTimestamp("updated_at")),
                                instant(rs.getTimestamp("ends_at")), rs.getLong("road_edge_id"), 0);
                        ManualTrafficOverride override=new ManualTrafficOverride(rs.getLong("event_id"),rs.getInt("priority"),instant(rs.getTimestamp("created_at")),instant(rs.getTimestamp("starts_at")),instant(rs.getTimestamp("ends_at")),state);
                        active.computeIfAbsent(key,k->new ArrayList<>()).add(override);
                        if ("BOTH".equals(rs.getString("direction"))) {
                            active.computeIfAbsent(new TrafficEdgeKey(key.wayId(), key.toNodeId(), key.fromNodeId()),k->new ArrayList<>()).add(override);
                        }
                    }, Timestamp.from(wallNow));
                } catch (DataAccessException ignored) { /* explicit migration is required for manual overrides */ }
            }
            Map<TrafficEdgeKey,List<ManualTrafficOverride>> frozen=new HashMap<>();
            active.forEach((key,list)->frozen.put(key,List.copyOf(list)));
            overrides = Map.copyOf(frozen);
            Map<TrafficEdgeKey, TrafficEdgeState> observed = new HashMap<>();
            if (schemaAvailable) {
                try {
                    jdbc.query("""
                            SELECT re.osm_way_id, src.osm_node_id AS from_osm_id,
                                   dst.osm_node_id AS to_osm_id, rt.current_speed_kmh,
                                   rt.traffic_level, ts.captured_at
                            FROM road_traffic rt
                            JOIN traffic_snapshots ts ON ts.id=rt.snapshot_id
                            JOIN road_edges re ON re.id=rt.road_edge_id
                            JOIN road_nodes src ON src.id=re.source_node_id
                            JOIN road_nodes dst ON dst.id=re.target_node_id
                            WHERE ts.captured_at>=?
                            ORDER BY ts.captured_at DESC, rt.id DESC
                            """, rs -> {
                        TrafficEdgeKey key = new TrafficEdgeKey(rs.getLong("osm_way_id"),rs.getLong("from_osm_id"),rs.getLong("to_osm_id"));
                        double speed = rs.getDouble("current_speed_kmh");
                        Instant observedAt = instant(rs.getTimestamp("captured_at"));
                        if (speed > 0 && observedAt != null) {
                            observed.putIfAbsent(key, new TrafficEdgeState(1.0,
                                    rs.getString("traffic_level"), "UNKNOWN", "AUTOMATIC", false,
                                    observedAt, observedAt.plusSeconds(observedTtlSeconds), null, speed));
                        }
                    }, Timestamp.from(wallNow.minusSeconds(Math.max(1,observedTtlSeconds))));
                    observedTraffic = Map.copyOf(observed);
                } catch (DataAccessException ignored) { observedTraffic = Map.of(); }
            } else observedTraffic = Map.of();
            cacheUntil = wallNow.plusSeconds(5);
        }
    }

    private static String level(double c) {
        if (c < 1.1) return "FREE";
        if (c < 1.3) return "MODERATE";
        if (c < 1.55) return "HEAVY";
        if (c < 1.85) return "SEVERE";
        return "VERY_HEAVY";
    }

    private static Instant nextBoundary(Instant at) {
        ZonedDateTime local = at.atZone(BISHKEK);
        int[] boundaries = {6,7,9,11,16,18,20,23};
        int hour=local.getHour();
        for(int boundary:boundaries) if(boundary>hour) return local.withHour(boundary).withMinute(0).withSecond(0).withNano(0).toInstant();
        return local.plusDays(1).withHour(0).withMinute(0).withSecond(0).withNano(0).toInstant();
    }

    private static TrafficEdgeKey key(RoadEdge edge) {
        return new TrafficEdgeKey(edge.osmWayId(), edge.fromNodeId(), edge.toNodeId());
    }

    private int activeEventCount(Instant now) {
        try { return Optional.ofNullable(jdbc.queryForObject("SELECT count(*) FROM smarttaxi_traffic_events WHERE enabled=true AND starts_at<=? AND ends_at>?", Integer.class, Timestamp.from(now), Timestamp.from(now))).orElse(0); }
        catch (DataAccessException ignored) { return 0; }
    }

    private boolean edgeExists(Long id) {
        if (id == null) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM road_edges WHERE id=?)", Boolean.class, id));
    }

    private void ensureSchema() {
        try { jdbc.queryForObject("SELECT 1 FROM smarttaxi_traffic_events LIMIT 1", Integer.class); }
        catch (DataAccessException e) { throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Для ручного управления трафиком сначала требуется применить подготовленную миграцию."); }
    }

    private TrafficEventView eventById(long id) {
        List<TrafficEventView> values = jdbc.query("""
                SELECT ev.*, re.osm_way_id, '' AS road_name FROM smarttaxi_traffic_events ev
                JOIN road_edges re ON re.id=ev.road_edge_id WHERE ev.id=?
                """, (rs,n) -> new TrafficEventView(rs.getLong("id"),rs.getLong("road_edge_id"),rs.getLong("osm_way_id"),rs.getString("road_name"),rs.getString("direction"),rs.getString("congestion_level"),rs.getDouble("coefficient"),instant(rs.getTimestamp("starts_at")),instant(rs.getTimestamp("ends_at")),rs.getString("reason"),rs.getBoolean("closed"),rs.getInt("priority"),rs.getBoolean("enabled"),instant(rs.getTimestamp("created_at")),instant(rs.getTimestamp("updated_at"))), id);
        if (values.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND,"Событие трафика не найдено.");
        return values.getFirst();
    }

    private void writeHistory(long id, long actor, String action, String before, String after) {
        jdbc.update("INSERT INTO smarttaxi_traffic_event_history(event_id,actor_user_id,action,before_data,after_data) VALUES (?,?,?,?::jsonb,?::jsonb)", id, actor, action, before, after);
    }

    private String eventJson(TrafficEventRequest r) {
        try { return objectMapper.writeValueAsString(r); }
        catch (Exception e) { throw new IllegalStateException("Не удалось сохранить аудит события трафика.",e); }
    }

    private String eventJson(TrafficEventView r) {
        try { return objectMapper.writeValueAsString(r); }
        catch (Exception e) { throw new IllegalStateException("Не удалось сохранить аудит события трафика.",e); }
    }

    private static void validate(TrafficEventRequest r) {
        if (r == null || r.roadEdgeId() == null || r.startsAt() == null || r.endsAt() == null
                || r.startsAt().isBefore(Instant.now().minus(Duration.ofDays(365)))
                || !r.endsAt().isAfter(r.startsAt()) || Duration.between(r.startsAt(),r.endsAt()).compareTo(Duration.ofDays(30)) > 0
                || r.reason() == null || r.reason().isBlank() || r.reason().length() > 500
                || r.priority() < 0 || r.priority() > 1000
                || r.coefficient() == null || !Double.isFinite(r.coefficient()) || r.coefficient() < 1 || r.coefficient() > 3
                || !Set.of("BOTH","NORTHBOUND","SOUTHBOUND","EASTBOUND","WESTBOUND").contains(r.direction())
                || !Set.of("FREE","MODERATE","HEAVY","SEVERE","VERY_HEAVY").contains(r.congestionLevel())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,"Параметры события трафика некорректны.");
        }
    }

    private static boolean validBounds(double s,double w,double n,double e) {
        return Double.isFinite(s)&&Double.isFinite(w)&&Double.isFinite(n)&&Double.isFinite(e)
                && s>=-90&&n<=90&&w>=-180&&e<=180&&s<n&&w<e;
    }
    private static boolean intersects(RoadNode a,RoadNode b,double s,double w,double n,double e) {
        return Math.max(a.latitude(),b.latitude())>=s&&Math.min(a.latitude(),b.latitude())<=n
                && Math.max(a.longitude(),b.longitude())>=w&&Math.min(a.longitude(),b.longitude())<=e;
    }
    private static Instant instant(Timestamp t) { return t == null ? null : t.toInstant(); }
    private void invalidate() { cacheUntil = Instant.EPOCH; summaryCacheUntil = Instant.EPOCH; }
}
