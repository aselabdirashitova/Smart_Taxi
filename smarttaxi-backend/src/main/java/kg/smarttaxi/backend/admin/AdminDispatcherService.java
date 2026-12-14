package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminDispatcherDriver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class AdminDispatcherService {

    private final JdbcTemplate jdbcTemplate;

    public AdminDispatcherService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<AdminDispatcherDriver> getDrivers() {
        String sql = """
                SELECT u.id AS user_id,
                       dp.id AS driver_profile_id,
                       u.full_name,
                       u.phone,
                       dp.status,
                       dp.rating,
                       dp.completed_orders,
                       v.brand,
                       v.model,
                       v.color,
                       v.plate_number,
                       v.vehicle_class,
                       dl.latitude,
                       dl.longitude,
                       dl.source AS location_source,
                       dl.recorded_at AS location_recorded_at
                FROM users u
                JOIN driver_profiles dp ON dp.user_id = u.id
                LEFT JOIN LATERAL (
                    SELECT brand, model, color, plate_number, vehicle_class
                    FROM vehicles
                    WHERE driver_id = dp.id AND active = TRUE
                    ORDER BY id DESC
                    LIMIT 1
                ) v ON TRUE
                LEFT JOIN LATERAL (
                    SELECT latitude, longitude, source, recorded_at
                    FROM driver_locations
                    WHERE driver_id = dp.id
                    ORDER BY recorded_at DESC, id DESC
                    LIMIT 1
                ) dl ON TRUE
                WHERE u.role = 'DRIVER'
                ORDER BY u.id DESC
                """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Timestamp timestamp = rs.getTimestamp("location_recorded_at");
            LocalDateTime recordedAt = timestamp == null
                    ? null
                    : timestamp.toLocalDateTime();

            boolean locationStale = recordedAt == null
                    || recordedAt.isBefore(LocalDateTime.now().minusMinutes(2));

            return new AdminDispatcherDriver(
                    rs.getLong("user_id"),
                    rs.getLong("driver_profile_id"),
                    rs.getString("full_name"),
                    rs.getString("phone"),
                    rs.getString("status"),
                    rs.getBigDecimal("rating"),
                    (Integer) rs.getObject("completed_orders"),
                    rs.getString("brand"),
                    rs.getString("model"),
                    rs.getString("color"),
                    rs.getString("plate_number"),
                    rs.getString("vehicle_class"),
                    rs.getBigDecimal("latitude"),
                    rs.getBigDecimal("longitude"),
                    rs.getString("location_source"),
                    recordedAt,
                    locationStale
            );
        });
    }
}
