package kg.smarttaxi.common.order;

import kg.smarttaxi.common.driver.Driver;

/**
 * Заказ такси. Расстояние, время и цена посчитаны сервером;
 * driver равен null, если свободных водителей не нашлось.
 */
public record TaxiOrder(
        Long id,
        double pickupLat,
        double pickupLon,
        double destinationLat,
        double destinationLon,
        double distanceMeters,
        double durationSeconds,
        double price,
        OrderStatus status,
        Driver driver,
        double driverEtaSeconds
) {

    public TaxiOrder withStatus(OrderStatus newStatus) {
        return new TaxiOrder(
                id, pickupLat, pickupLon, destinationLat, destinationLon,
                distanceMeters, durationSeconds, price, newStatus,
                driver, driverEtaSeconds
        );
    }
}