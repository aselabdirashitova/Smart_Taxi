package kg.smarttaxi.backend.admin.dto;

import java.math.BigDecimal;

public record AdminDriverRequest(
        String fullName,
        String phone,
        String password,
        String brand,
        String model,
        String color,
        String plateNumber,
        String vehicleClass,
        BigDecimal fuelConsumption
) {
}
