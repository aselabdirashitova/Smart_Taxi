package kg.smarttaxi.common.admin;

import java.math.BigDecimal;

public record AdminTariffRequest(
        String name,
        String description,
        String code,
        String vehicleClass,
        BigDecimal baseFare,
        BigDecimal pricePerKm,
        BigDecimal pricePerMinute,
        BigDecimal minimumFare,
        BigDecimal commissionRate,
        String currency,
        boolean active,
        String dispatchMode,
        BigDecimal maxPickupMinutes
) { }
