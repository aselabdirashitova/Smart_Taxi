package kg.smarttaxi.common.admin;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminDispatcherDriver(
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
        BigDecimal latitude,
        BigDecimal longitude,
        String locationSource,
        LocalDateTime locationRecordedAt,
        boolean locationStale
) {
    public boolean hasLocation() {
        return latitude != null && longitude != null;
    }
}
