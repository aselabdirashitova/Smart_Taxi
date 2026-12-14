package kg.smarttaxi.common.driver;

/**
 * Водитель. Позиция всегда совпадает с узлом дорожного графа (nodeId),
 * поэтому поиск маршрута от водителя не требует привязки к дороге.
 */
public record Driver(
        long id,
        String name,
        String car,
        String plate,
        long nodeId,
        double latitude,
        double longitude,
        DriverStatus status
) {

    public Driver withStatus(DriverStatus newStatus) {
        return new Driver(
                id, name, car, plate, nodeId, latitude, longitude, newStatus
        );
    }
}