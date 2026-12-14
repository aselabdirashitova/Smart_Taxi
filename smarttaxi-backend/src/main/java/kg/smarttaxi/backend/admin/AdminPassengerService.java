package kg.smarttaxi.backend.admin;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.admin.AdminPageRequest;
import kg.smarttaxi.common.admin.AdminPageResponse;
import kg.smarttaxi.common.admin.AdminPassengerSummary;
import kg.smarttaxi.common.admin.AdminOrderSummary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

@Service
public class AdminPassengerService {
    private final JdbcTemplate jdbc;

    public AdminPassengerService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AdminPageResponse<AdminPassengerSummary> list(AdminPageRequest request) {
        String search = request.search() == null ? "" : request.search().trim();
        boolean filtered = !search.isEmpty();
        String where = filtered
                ? " AND (full_name ILIKE ? OR phone ILIKE ? OR COALESCE(email, '') ILIKE ?)"
                : "";
        String pattern = "%" + search + "%";

        Long total = filtered
                ? jdbc.queryForObject(
                        "SELECT count(*) FROM users WHERE role = 'PASSENGER'" + where,
                        Long.class, pattern, pattern, pattern)
                : jdbc.queryForObject(
                        "SELECT count(*) FROM users WHERE role = 'PASSENGER'",
                        Long.class);
        long totalElements = total == null ? 0 : total;

        String sql = """
                SELECT id, full_name, phone, email, created_at
                FROM users
                WHERE role = 'PASSENGER'
                """ + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";

        List<Object> args = new ArrayList<>();
        if (filtered) {
            args.add(pattern);
            args.add(pattern);
            args.add(pattern);
        }
        args.add(request.size());
        args.add((long) request.page() * request.size());

        List<AdminPassengerSummary> items = jdbc.query(sql, (rs, row) -> {
            Timestamp registeredAt = rs.getTimestamp("created_at");
            return new AdminPassengerSummary(
                    rs.getLong("id"),
                    rs.getString("full_name"),
                    rs.getString("phone"),
                    rs.getString("email"),
                    registeredAt == null ? null : registeredAt.toLocalDateTime().toString()
            );
        }, args.toArray());

        int totalPages = totalElements == 0
                ? 0
                : (int) ((totalElements + request.size() - 1) / request.size());
        return new AdminPageResponse<>(items, request.page(), request.size(),
                totalElements, totalPages);
    }

    public AdminPassengerSummary get(long id) {
        List<AdminPassengerSummary> result = jdbc.query("""
                SELECT id, full_name, phone, email, created_at
                FROM users
                WHERE id = ? AND role = 'PASSENGER'
                """, (rs, row) -> {
            Timestamp registeredAt = rs.getTimestamp("created_at");
            return new AdminPassengerSummary(
                    rs.getLong("id"),
                    rs.getString("full_name"),
                    rs.getString("phone"),
                    rs.getString("email"),
                    registeredAt == null ? null : registeredAt.toLocalDateTime().toString()
            );
        }, id);

        if (result.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Пассажир не найден");
        }
        return result.get(0);
    }

    public List<AdminOrderSummary> recentOrders(long id, int size) {
        int limit = Math.max(1, Math.min(size, 50));
        return jdbc.query("""
                SELECT o.id, o.status, o.passenger_id, u.full_name,
                       o.pickup_address, o.destination_address,
                       o.estimated_fare, tf.currency, o.created_at
                FROM orders o
                JOIN users u ON u.id = o.passenger_id
                JOIN tariffs tf ON tf.id = o.tariff_id
                WHERE o.passenger_id = ? AND u.role = 'PASSENGER'
                ORDER BY o.created_at DESC, o.id DESC
                LIMIT ?
                """, (rs, row) -> {
            Timestamp createdAt = rs.getTimestamp("created_at");
            return new AdminOrderSummary(rs.getLong("id"), rs.getString("status"),
                    rs.getLong("passenger_id"), rs.getString("full_name"),
                    rs.getString("pickup_address"), rs.getString("destination_address"),
                    rs.getBigDecimal("estimated_fare"), rs.getString("currency").trim(),
                    createdAt == null ? null : createdAt.toLocalDateTime().toString());
        }, id, limit);
    }
}
