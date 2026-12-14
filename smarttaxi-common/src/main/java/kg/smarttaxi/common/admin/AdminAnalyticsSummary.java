package kg.smarttaxi.common.admin;

import java.util.List;

public record AdminAnalyticsSummary(
        String from,
        String to,
        long totalOrders,
        long completedOrders,
        long cancelledOrders,
        List<AdminOrderDailyMetric> dailyOrders
) {
    public AdminAnalyticsSummary {
        dailyOrders = List.copyOf(dailyOrders);
    }
}
