
package kg.smarttaxi.backend.fare;

import kg.smarttaxi.backend.entity.Tariff;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class FareService {

    private final double base;
    private final double perKm;
    private final double perMinute;
    private final double minimum;

    public FareService(
            @Value("${smarttaxi.fare.base:70}") double base,
            @Value("${smarttaxi.fare.per-km:18}") double perKm,
            @Value("${smarttaxi.fare.per-minute:3}") double perMinute,
            @Value("${smarttaxi.fare.minimum:100}") double minimum
    ) {
        this.base = base;
        this.perKm = perKm;
        this.perMinute = perMinute;
        this.minimum = minimum;
    }

    // Старый расчёт оставляем для совместимости
    public double calculate(double distanceMeters, double durationSeconds) {
        double price = base
                + distanceMeters / 1000.0 * perKm
                + durationSeconds / 60.0 * perMinute;

        price = Math.max(minimum, price);

        return Math.round(price / 5.0) * 5.0;
    }

    // Новый расчёт на основе тарифа из PostgreSQL
    public double calculate(
            Tariff tariff,
            double distanceMeters,
            double durationSeconds
    ) {
        BigDecimal distanceKm = BigDecimal.valueOf(distanceMeters)
                .divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP);

        BigDecimal durationMinutes = BigDecimal.valueOf(durationSeconds)
                .divide(BigDecimal.valueOf(60), 8, RoundingMode.HALF_UP);

        BigDecimal price = tariff.getBaseFare()
                .add(distanceKm.multiply(tariff.getPricePerKm()))
                .add(durationMinutes.multiply(tariff.getPricePerMinute()));

        price = price.max(tariff.getMinimumFare());

        // Округление до ближайших 5 сом
        price = price.divide(BigDecimal.valueOf(5), 0, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(5));

        return price.doubleValue();
    }
}

