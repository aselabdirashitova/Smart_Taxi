package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminDashboardSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class AdminDashboardService {
    private static final String SUMMARY_SQL = """
            SELECT
              (SELECT count(*) FROM users WHERE role = 'PASSENGER') AS passengers,
              (SELECT count(*) FROM users WHERE role = 'DRIVER') AS drivers,
              (SELECT count(*) FROM driver_profiles dp
                 JOIN users u ON u.id = dp.user_id
                 WHERE u.role = 'DRIVER'
                   AND dp.status IN ('AVAILABLE', 'OFFERED', 'BUSY', 'ON_BREAK')) AS active_drivers,
              (SELECT count(*) FROM orders) AS orders,
              (SELECT count(*) FROM trips WHERE status = 'COMPLETED') AS completed_trips,
              (SELECT count(*) FROM trips WHERE status = 'CANCELLED') AS cancelled_trips,
              (SELECT count(*) FROM complaints WHERE status = 'NEW') AS new_complaints,
              (SELECT count(*) FROM complaints WHERE status = 'IN_REVIEW') AS in_review_complaints
            """;

    private static final String REVENUE_UNAVAILABLE_REASON =
            "Выручка пока не рассчитывается: требуется подтвердить поля суммы, " +
            "статусы возвратов и связь платежей с завершёнными поездками.";

    private final JdbcTemplate jdbcTemplate;

    public AdminDashboardService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AdminDashboardSummary summary() {
        Map<String, Object> counts = jdbcTemplate.queryForMap(SUMMARY_SQL);
        return new AdminDashboardSummary(
                count(counts, "passengers"),
                count(counts, "drivers"),
                count(counts, "active_drivers"),
                count(counts, "orders"),
                count(counts, "completed_trips"),
                count(counts, "cancelled_trips"),
                count(counts, "new_complaints"),
                count(counts, "in_review_complaints"),
                null,
                false,
                REVENUE_UNAVAILABLE_REASON
        );
    }

    private long count(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Некорректное значение агрегата: " + column);
        }
        return number.longValue();
    }

    static String summarySqlForTest() {
        return SUMMARY_SQL;
    }
}
