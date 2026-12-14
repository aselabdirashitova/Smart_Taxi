package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminAnalyticsSummary;
import kg.smarttaxi.common.admin.AdminOrderDailyMetric;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@Service
public class AdminAnalyticsService {
    private static final int MAX_PERIOD_DAYS = 366;
    private final JdbcTemplate jdbc;

    public AdminAnalyticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AdminAnalyticsSummary summary(LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now(ZoneOffset.UTC) : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        if (start.isAfter(end)) throw new IllegalArgumentException("Дата начала позже даты окончания");
        if (start.plusDays(MAX_PERIOD_DAYS - 1L).isBefore(end)) {
            throw new IllegalArgumentException("Период аналитики не может превышать 366 дней");
        }

        Timestamp startAt = Timestamp.valueOf(start.atStartOfDay());
        Timestamp endExclusive = Timestamp.valueOf(end.plusDays(1).atStartOfDay());
        Map<String, Object> totals = jdbc.queryForMap("""
                SELECT count(*) AS total_orders,
                       count(*) FILTER (WHERE status = 'COMPLETED') AS completed_orders,
                       count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled_orders
                FROM orders
                WHERE created_at >= ? AND created_at < ?
                """, startAt, endExclusive);
        List<AdminOrderDailyMetric> daily = jdbc.query("""
                SELECT created_at::date AS day,
                       count(*) AS orders,
                       count(*) FILTER (WHERE status = 'COMPLETED') AS completed_orders,
                       count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled_orders
                FROM orders
                WHERE created_at >= ? AND created_at < ?
                GROUP BY created_at::date
                ORDER BY day
                """, (rs, row) -> new AdminOrderDailyMetric(
                rs.getDate("day").toLocalDate().toString(),
                rs.getLong("orders"), rs.getLong("completed_orders"), rs.getLong("cancelled_orders")
        ), startAt, endExclusive);

        return new AdminAnalyticsSummary(start.toString(), end.toString(),
                number(totals, "total_orders"), number(totals, "completed_orders"),
                number(totals, "cancelled_orders"), daily);
    }

    private long number(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (!(value instanceof Number number)) throw new IllegalStateException("Некорректный агрегат: " + key);
        return number.longValue();
    }
}
