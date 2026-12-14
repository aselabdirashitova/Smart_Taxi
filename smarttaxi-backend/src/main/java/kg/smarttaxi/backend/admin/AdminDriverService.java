package kg.smarttaxi.backend.admin;

import kg.smarttaxi.backend.admin.dto.AdminDriverRequest;
import kg.smarttaxi.backend.admin.dto.AdminDriverResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.Locale;

@Service
public class AdminDriverService {

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;

    public AdminDriverService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public AdminDriverResponse createDriver(AdminDriverRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Заполните данные водителя");
        }

        String fullName = required(request.fullName(), "Укажите имя водителя");
        String phone = required(request.phone(), "Укажите телефон");
        String password = required(request.password(), "Укажите пароль");
        String brand = required(request.brand(), "Укажите марку автомобиля");
        String model = required(request.model(), "Укажите модель автомобиля");
        String color = required(request.color(), "Укажите цвет автомобиля");
        String plateNumber = required(request.plateNumber(), "Укажите госномер")
                .toUpperCase(Locale.ROOT);
        String vehicleClass = required(request.vehicleClass(), "Укажите класс автомобиля")
                .toUpperCase(Locale.ROOT);
        BigDecimal fuel = request.fuelConsumption();

        if (!phone.matches("^\\+?[0-9]{9,15}$")) {
            throw new IllegalArgumentException("Некорректный номер телефона");
        }
        if (password.length() < 8) {
            throw new IllegalArgumentException("Пароль должен содержать минимум 8 символов");
        }
        if (!vehicleClass.matches("ECONOMY|COMFORT|BUSINESS|MINIVAN")) {
            throw new IllegalArgumentException("Некорректный класс автомобиля");
        }
        if (fuel == null || fuel.compareTo(BigDecimal.ZERO) <= 0
                || fuel.compareTo(new BigDecimal("40")) > 0) {
            throw new IllegalArgumentException("Расход топлива должен быть от 0 до 40 л/100 км");
        }

        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM users WHERE phone = ?)",
                Boolean.class, phone))) {
            throw new IllegalArgumentException("Этот номер телефона уже зарегистрирован");
        }

        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM vehicles WHERE plate_number = ?)",
                Boolean.class, plateNumber))) {
            throw new IllegalArgumentException("Автомобиль с таким госномером уже зарегистрирован");
        }

        Long userId = jdbcTemplate.queryForObject(
                """
                INSERT INTO users (full_name, phone, password_hash, role)
                VALUES (?, ?, ?, 'DRIVER')
                RETURNING id
                """,
                Long.class,
                fullName,
                phone,
                passwordEncoder.encode(password)
        );

        Long profileId = jdbcTemplate.queryForObject(
                """
                INSERT INTO driver_profiles (user_id)
                VALUES (?)
                RETURNING id
                """,
                Long.class,
                userId
        );

        jdbcTemplate.update(
                """
                INSERT INTO vehicles (
                    driver_id, plate_number, brand, model, color,
                    vehicle_class, fuel_consumption_l_per_100km, active
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, TRUE)
                """,
                profileId,
                plateNumber,
                brand,
                model,
                color,
                vehicleClass,
                fuel
        );

        return findDriver(userId);
    }

    public List<AdminDriverResponse> getDrivers() {
        return jdbcTemplate.query(
                """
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
                       v.fuel_consumption_l_per_100km,
                       u.created_at
                FROM users u
                JOIN driver_profiles dp ON dp.user_id = u.id
                LEFT JOIN vehicles v ON v.driver_id = dp.id AND v.active = TRUE
                WHERE u.role = 'DRIVER'
                ORDER BY u.id DESC
                """,
                (rs, rowNum) -> mapDriver(rs)
        );
    }

    private AdminDriverResponse findDriver(Long userId) {
        List<AdminDriverResponse> result = jdbcTemplate.query(
                """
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
                       v.fuel_consumption_l_per_100km,
                       u.created_at
                FROM users u
                JOIN driver_profiles dp ON dp.user_id = u.id
                LEFT JOIN vehicles v ON v.driver_id = dp.id AND v.active = TRUE
                WHERE u.id = ? AND u.role = 'DRIVER'
                """,
                (rs, rowNum) -> mapDriver(rs),
                userId
        );

        if (result.isEmpty()) {
            throw new IllegalStateException("Не удалось получить созданного водителя");
        }
        return result.get(0);
    }

    private AdminDriverResponse mapDriver(java.sql.ResultSet rs)
            throws java.sql.SQLException {
        Timestamp createdAt = rs.getTimestamp("created_at");

        return new AdminDriverResponse(
                rs.getLong("user_id"),
                rs.getLong("driver_profile_id"),
                rs.getString("full_name"),
                rs.getString("phone"),
                rs.getString("status"),
                rs.getBigDecimal("rating"),
                rs.getInt("completed_orders"),
                rs.getString("brand"),
                rs.getString("model"),
                rs.getString("color"),
                rs.getString("plate_number"),
                rs.getString("vehicle_class"),
                rs.getBigDecimal("fuel_consumption_l_per_100km"),
                createdAt == null ? null : createdAt.toLocalDateTime()
        );
    }

    private String required(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
