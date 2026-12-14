package kg.smarttaxi.common.admin;

import java.math.BigDecimal;

public record AdminTariffSummary(
        long id,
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
        String validFrom,
        String validUntil,
        String dispatchMode,
        BigDecimal maxPickupMinutes,
        boolean usedInOrders
) { }
