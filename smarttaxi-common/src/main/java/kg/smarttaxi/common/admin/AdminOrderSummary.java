package kg.smarttaxi.common.admin;

import java.math.BigDecimal;

public record AdminOrderSummary(
        long id,
        String status,
        long passengerId,
        String passengerName,
        String pickupAddress,
        String destinationAddress,
        BigDecimal estimatedFare,
        String currency,
        String createdAt
) { }
