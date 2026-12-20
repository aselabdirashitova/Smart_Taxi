package kg.smarttaxi.backend.admin;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.admin.AdminOrderDetails;
import kg.smarttaxi.common.admin.AdminOrderSummary;
import kg.smarttaxi.common.admin.AdminPageRequest;
import kg.smarttaxi.common.admin.AdminPageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

@Service
public class AdminOrderService {
    private static final List<String> STATUSES = List.of(
            "CREATED", "SEARCHING", "DRIVER_ASSIGNED", "ACCEPTED", "ARRIVED",
            "IN_PROGRESS", "COMPLETED", "CANCELLED", "NO_DRIVER_FOUND"
    );

    private final JdbcTemplate jdbc;

    public AdminOrderService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AdminPageResponse<AdminOrderSummary> list(AdminPageRequest request) {
        String status = request.status() == null ? "" : request.status().trim().toUpperCase();
        if (!status.isEmpty() && !STATUSES.contains(status)) {
            throw new IllegalArgumentException("Недопустимый статус заказа");
        }
        String search = request.search() == null ? "" : request.search().trim();
        boolean filteredSearch = !search.isEmpty();
        String filterSql = (status.isEmpty() ? "" : " AND o.status = ?")
                + (filteredSearch ? " AND (CAST(o.id AS text) ILIKE ? OR u.full_name ILIKE ?"
                + " OR u.phone ILIKE ? OR o.pickup_address ILIKE ? OR o.destination_address ILIKE ?)" : "");

        List<Object> filterArgs = new ArrayList<>();
        if (!status.isEmpty()) filterArgs.add(status);
        if (filteredSearch) {
            String pattern = "%" + search + "%";
            for (int i = 0; i < 5; i++) filterArgs.add(pattern);
        }

        Long count = jdbc.queryForObject("""
                SELECT count(*)
                FROM orders o
                JOIN users u ON u.id = o.passenger_id
                WHERE u.role = 'PASSENGER'
                """ + filterSql, Long.class, filterArgs.toArray());
        long totalElements = count == null ? 0 : count;

        String sql = """
                SELECT o.id, o.status, o.passenger_id, u.full_name,
                       o.pickup_address, o.destination_address,
                       o.estimated_fare, tf.currency, o.created_at
                FROM orders o
                JOIN users u ON u.id = o.passenger_id
                JOIN tariffs tf ON tf.id = o.tariff_id
                WHERE u.role = 'PASSENGER'
                """ + filterSql + " ORDER BY o.created_at DESC, o.id DESC LIMIT ? OFFSET ?";
        List<Object> args = new ArrayList<>(filterArgs);
        args.add(request.size());
        args.add((long) request.page() * request.size());

        List<AdminOrderSummary> items = jdbc.query(sql, (rs, row) -> new AdminOrderSummary(
                rs.getLong("id"),
                rs.getString("status"),
                rs.getString("full_name"),
                rs.getString("pickup_address"),
                rs.getString("destination_address"),
                rs.getBigDecimal("estimated_fare"),
                rs.getString("currency").trim(),
                rs.getString("created_at")
        ), args.toArray());

        int totalPages = totalElements == 0 ? 0
                : (int) ((totalElements + request.size() - 1) / request.size());
        return new AdminPageResponse<>(items, request.page(), request.size(), totalElements, totalPages);
    }

    public AdminOrderDetails get(long id) {
        List<AdminOrderDetails> result = jdbc.query("""
                SELECT o.id, o.status, o.passenger_id, u.full_name, u.phone,
                       tf.code AS tariff_code, tf.name AS tariff_name,
                       o.pickup_address, o.pickup_latitude, o.pickup_longitude,
                       o.destination_address, o.destination_latitude, o.destination_longitude,
                       o.estimated_distance_km, o.estimated_duration_minutes,
                       o.estimated_fare, tf.currency, o.demand_coefficient,
                       o.created_at, o.accepted_at, o.cancelled_at
                FROM orders o
                JOIN users u ON u.id = o.passenger_id
                JOIN tariffs tf ON tf.id = o.tariff_id
                WHERE o.id = ? AND u.role = 'PASSENGER'
                """, (rs, row) -> new AdminOrderDetails(
                rs.getLong("id"), rs.getString("status"), rs.getLong("passenger_id"),
                rs.getString("full_name"), rs.getString("phone"), rs.getString("tariff_code"),
                rs.getString("tariff_name"), rs.getString("pickup_address"),
                rs.getBigDecimal("pickup_latitude"), rs.getBigDecimal("pickup_longitude"),
                rs.getString("destination_address"), rs.getBigDecimal("destination_latitude"),
                rs.getBigDecimal("destination_longitude"), rs.getBigDecimal("estimated_distance_km"),
                rs.getInt("estimated_duration_minutes"), rs.getBigDecimal("estimated_fare"),
                rs.getString("currency").trim(), rs.getBigDecimal("demand_coefficient"),
                timestamp(rs, "created_at"), timestamp(rs, "accepted_at"), timestamp(rs, "cancelled_at")
        ), id);

        if (result.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Заказ не найден");
        return result.get(0);
    }

    private String timestamp(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime().toString();
    }
}
