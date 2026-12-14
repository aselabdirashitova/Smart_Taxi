package kg.smarttaxi.common.admin;

import java.math.BigDecimal;

public record AdminOrderDetails(
        long id,
        String status,
        long passengerId,
        String passengerName,
        String passengerPhone,
        String tariffCode,
        String tariffName,
        String pickupAddress,
        BigDecimal pickupLatitude,
        BigDecimal pickupLongitude,
        String destinationAddress,
        BigDecimal destinationLatitude,
        BigDecimal destinationLongitude,
        BigDecimal estimatedDistanceKm,
        int estimatedDurationMinutes,
        BigDecimal estimatedFare,
        String currency,
        BigDecimal demandCoefficient,
        String createdAt,
        String acceptedAt,
        String cancelledAt
) { }
