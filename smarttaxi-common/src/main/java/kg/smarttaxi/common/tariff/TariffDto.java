package kg.smarttaxi.common.tariff;

import java.math.BigDecimal;

public record TariffDto(
        Long id,
        String name,
        String code,
        String vehicleClass,
        BigDecimal minimumFare,
        String currency
) {
    @Override
    public String toString() {
        return name + " — от "
                + minimumFare.stripTrailingZeros().toPlainString()
                + " " + currency.trim();
    }
}
