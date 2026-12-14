package kg.smarttaxi.backend.admin.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminDriverResponse(
        Long userId,
        Long driverProfileId,
        String fullName,
        String phone,
        String status,
        BigDecimal rating,
        Integer completedOrders,
        String brand,
        String model,
        String color,
        String plateNumber,
        String vehicleClass,
        BigDecimal fuelConsumption,
        LocalDateTime createdAt
) {
}
