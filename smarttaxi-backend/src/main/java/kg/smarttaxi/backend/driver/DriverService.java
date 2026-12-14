package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.map.RoadNetwork;
import kg.smarttaxi.backend.map.RoadNetworkProvider;
import kg.smarttaxi.common.driver.Driver;
import kg.smarttaxi.common.driver.DriverStatus;
import kg.smarttaxi.common.driver.DriverMapMarker;
import kg.smarttaxi.common.routing.RoadNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class DriverService {

    private static final double MAX_NODE_DISTANCE_METERS = 2000;
    private static final long LOCATION_WRITE_INTERVAL_MS = 5000;

    private final JdbcTemplate jdbcTemplate;
    private final RoadNetworkProvider networkProvider;
    private final boolean simulationEnabled;

    private final Map<Long, Long> lastLocationWrite =
            new ConcurrentHashMap<>();

    @Autowired
    public DriverService(
            JdbcTemplate jdbcTemplate,
            RoadNetworkProvider networkProvider,
            @Value("${smarttaxi.simulation.enabled:false}") boolean simulationEnabled
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.networkProvider = networkProvider;
        this.simulationEnabled = simulationEnabled;
    }

    public DriverService(JdbcTemplate jdbcTemplate,RoadNetworkProvider networkProvider) {
        this(jdbcTemplate,networkProvider,false);
    }

    /**
     * Возвращает водителей с сохранёнными координатами,
     * сопоставленными с узлами дорожного графа.
     */
    public List<Driver> getDrivers() {

        RoadNetwork network = networkProvider.getNetwork();

        return jdbcTemplate.query(
                """
                SELECT dp.id AS driver_id,
                       u.full_name,
                       v.brand,
                       v.model,
                       v.plate_number,
                       dp.status,
                       dl.latitude,
                       dl.longitude
                FROM driver_profiles dp
                JOIN users u ON u.id = dp.user_id
                LEFT JOIN LATERAL (
                    SELECT brand,model,plate_number FROM vehicles
                    WHERE driver_id=dp.id AND active ORDER BY id DESC LIMIT 1
                ) v ON TRUE
                JOIN LATERAL (
                    SELECT latitude, longitude
                    FROM driver_locations
                    WHERE driver_id = dp.id
                      AND COALESCE(source, 'GPS') <> 'SIMULATION'
                    ORDER BY recorded_at DESC, id DESC
                    LIMIT 1
                ) dl ON TRUE
                WHERE u.role = 'DRIVER'
                ORDER BY dp.id
                """,
                (rs, rowNum) -> {
                    long id = rs.getLong("driver_id");
                    double latitude = rs.getBigDecimal("latitude").doubleValue();
                    double longitude = rs.getBigDecimal("longitude").doubleValue();

                    Optional<RoadNode> nearest =
                            network.index().findNearest(
                                    latitude,
                                    longitude,
                                    MAX_NODE_DISTANCE_METERS
                            );

                    if (nearest.isEmpty()) {
                        return null;
                    }

                    String brand = rs.getString("brand");
                    String model = rs.getString("model");

                    String car = brand == null
                            ? "Автомобиль не указан"
                            : brand + (model == null ? "" : " " + model);

                    return new Driver(
                            id,
                            rs.getString("full_name"),
                            car,
                            rs.getString("plate_number"),
                            nearest.get().id(),
                            latitude,
                            longitude,
                            DriverStatus.valueOf(rs.getString("status"))
                    );
                }
        ).stream()
                .filter(driver -> driver != null)
                .toList();
    }

    /** Public passenger-map feed; personal and vehicle-identifying fields are omitted. */
    public List<DriverMapMarker> getMapMarkers() {
        RoadNetwork network = networkProvider.getNetwork();
        String locationFilter = simulationEnabled ? """
                AND ((COALESCE(source,'GPS') <> 'SIMULATION' AND NOT EXISTS
                        (SELECT 1 FROM simulation_runs WHERE status='RUNNING'))
                  OR (source='SIMULATION' AND simulation_run_id IN
                        (SELECT id FROM simulation_runs WHERE status='RUNNING')))
                """ : "AND COALESCE(source,'GPS') <> 'SIMULATION'";
        String sql = """
                SELECT dp.id AS driver_id, dp.status, dl.latitude, dl.longitude
                FROM driver_profiles dp
                JOIN users u ON u.id = dp.user_id
                JOIN LATERAL (
                    SELECT latitude, longitude
                    FROM driver_locations
                    WHERE driver_id = dp.id
                """ + locationFilter + """
                    ORDER BY recorded_at DESC, id DESC
                    LIMIT 1
                ) dl ON TRUE
                WHERE u.role = 'DRIVER'
                ORDER BY dp.id
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            double latitude = rs.getBigDecimal("latitude").doubleValue();
            double longitude = rs.getBigDecimal("longitude").doubleValue();
            if (network.index().findNearest(latitude, longitude,
                    MAX_NODE_DISTANCE_METERS).isEmpty()) return null;
            return new DriverMapMarker(rs.getLong("driver_id"), latitude, longitude,
                    DriverStatus.valueOf(rs.getString("status")));
        }).stream().filter(java.util.Objects::nonNull).toList();
    }

    public List<Driver> availableDrivers() {
        return getDrivers().stream()
                .filter(driver -> driver.status() == DriverStatus.AVAILABLE)
                .toList();
    }

    public Optional<Driver> find(long id) {
        return getDrivers().stream()
                .filter(driver -> driver.id() == id)
                .findFirst();
    }

    /** Uses the same tariff compatibility rule as the PostgreSQL trip trigger. */
    public boolean suitsTariff(long driverId,String vehicleClass) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT COALESCE((SELECT fn_vehicle_suits_tariff(vehicle_class,?) FROM vehicles WHERE driver_id=? AND active ORDER BY id DESC LIMIT 1),FALSE)",
                Boolean.class,vehicleClass,driverId));
    }

    /**
     * Lock an available row until the surrounding order transaction inserts dispatch_runs.
     * Its existing trigger performs AVAILABLE -> OFFERED atomically. Updating to BUSY here
     * would violate that trigger and prevent trip creation on acceptance.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean reserve(Driver expected) {
        List<Long> locked = jdbcTemplate.query(
                """
                SELECT id FROM driver_profiles
                WHERE id = ? AND status = 'AVAILABLE'
                FOR UPDATE
                """,
                (rs, rowNum) -> rs.getLong("id"),
                expected.id()
        );
        return !locked.isEmpty();
    }

    /**
     * Сохраняет координаты симуляции не чаще одного раза в 5 секунд
     * для каждого водителя, чтобы не перегружать таблицу истории.
     */
    public synchronized void updatePosition(
            long driverId,
            RoadNode lastNode,
            double latitude,
            double longitude
    ) {
        updatePosition(driverId, lastNode, latitude, longitude, null);
    }

    public synchronized void updatePosition(
            long driverId, RoadNode lastNode, double latitude, double longitude,
            Long simulationRunId
    ) {
        if (lastNode == null) {
            return;
        }

        long now = System.currentTimeMillis();
        Long previous = lastLocationWrite.get(driverId);

        if (previous != null
                && now - previous < LOCATION_WRITE_INTERVAL_MS) {
            return;
        }

        jdbcTemplate.update(
                """
                INSERT INTO driver_locations (
                    driver_id, latitude, longitude, source, simulation_run_id
                )
                VALUES (?, ?, ?, 'SIMULATION', ?)
                """,
                driverId,
                latitude,
                longitude,
                simulationRunId
        );

        lastLocationWrite.put(driverId, now);
    }

    /**
     * Сохраняет конечную позицию; освобождение проверяет активные назначения и поездки.
     */
    @Transactional
    public void releaseAt(long driverId, RoadNode node) {
        releaseAt(driverId, node, null);
    }

    @Transactional
    public void releaseAt(long driverId, RoadNode node, Long simulationRunId) {
        jdbcTemplate.update(
                """
                INSERT INTO driver_locations (
                    driver_id, latitude, longitude, source, simulation_run_id
                )
                VALUES (?, ?, ?, 'SIMULATION', ?)
                """,
                driverId,
                node.latitude(),
                node.longitude(),
                simulationRunId
        );

        jdbcTemplate.queryForObject("SELECT fn_release_driver(?)",Object.class,driverId);

        lastLocationWrite.put(driverId, System.currentTimeMillis());
    }

    public void release(long driverId) {
        jdbcTemplate.queryForObject("SELECT fn_release_driver(?)", Object.class, driverId);
    }
}
