package kg.smarttaxi.common.driver;

import java.math.BigDecimal;

public record DriverOrder(long id, String status, String passengerName, String passengerPhone,
        String pickupAddress, String destinationAddress, double pickupLat, double pickupLon,
        double destinationLat, double destinationLon, BigDecimal distanceKm,
        int durationMinutes, BigDecimal fare) {}
