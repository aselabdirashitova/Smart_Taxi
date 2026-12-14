package kg.smarttaxi.backend.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderHistoryItem(
        Long id,
        String status,
        String pickupAddress,
        String destinationAddress,
        BigDecimal estimatedFare,
        BigDecimal distanceKm,
        Integer durationMinutes,
        LocalDateTime createdAt
) {
}
