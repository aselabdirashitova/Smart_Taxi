
package kg.smarttaxi.common.routing;

public record RoadEdge(
        long fromNodeId,
        long toNodeId,
        double lengthMeters,
        double speedKmh,
        String roadType,
        long osmWayId,
        String roadName
) {

    public RoadEdge(long fromNodeId, long toNodeId, double lengthMeters,
                    double speedKmh, String roadType) {
        this(fromNodeId, toNodeId, lengthMeters, speedKmh, roadType, -1L, "");
    }

    public RoadEdge {
        if (lengthMeters <= 0) {
            throw new IllegalArgumentException(
                    "Длина дороги должна быть положительной"
            );
        }

        if (speedKmh <= 0) {
            throw new IllegalArgumentException(
                    "Скорость должна быть положительной"
            );
        }
        roadName = roadName == null ? "" : roadName;
    }

    // Время проезда участка в секундах
    public double travelTimeSeconds() {
        double speedMetersPerSecond = speedKmh / 3.6;
        return lengthMeters / speedMetersPerSecond;
    }
}
