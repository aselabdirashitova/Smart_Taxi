
package kg.smarttaxi.common.order;

/** Запрос на создание заказа такси. */
public record CreateOrderRequest(
        double pickupLat,
        double pickupLon,
        double destinationLat,
        double destinationLon,
        String tariffCode,
        String pickupAddress,
        String destinationAddress
) {
    public CreateOrderRequest(
            double pickupLat,
            double pickupLon,
            double destinationLat,
            double destinationLon
    ) {
        this(
                pickupLat,
                pickupLon,
                destinationLat,
                destinationLon,
                "ECONOMY",
                null,
                null
        );
    }

    public CreateOrderRequest(
            double pickupLat,
            double pickupLon,
            double destinationLat,
            double destinationLon,
            String tariffCode
    ) {
        this(
                pickupLat,
                pickupLon,
                destinationLat,
                destinationLon,
                tariffCode,
                null,
                null
        );
    }
}
