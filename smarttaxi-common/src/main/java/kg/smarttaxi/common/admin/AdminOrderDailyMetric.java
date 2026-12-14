package kg.smarttaxi.common.admin;

public record AdminOrderDailyMetric(
        String day,
        long orders,
        long completedOrders,
        long cancelledOrders
) { }
