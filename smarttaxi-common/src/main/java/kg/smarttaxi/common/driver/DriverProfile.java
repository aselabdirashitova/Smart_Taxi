package kg.smarttaxi.common.driver;

import java.math.BigDecimal;

public record DriverProfile(long id, long userId, String fullName, String phone,
        String brand, String model, String plateNumber, DriverStatus status,
        BigDecimal rating, int completedOrders, int tripsToday, BigDecimal earningsToday,
        Double latitude, Double longitude, boolean simulation) {}
