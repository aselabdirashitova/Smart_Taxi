package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.common.routing.RoadEdge;

import java.time.Instant;

record TrafficEdgeState(
        double coefficient,
        String congestionLevel,
        String direction,
        String source,
        boolean closed,
        Instant updatedAt,
        Instant validUntil,
        Long roadEdgeId,
        double effectiveSpeedOverrideKmh
) {
    double effectiveSpeed(RoadEdge edge) {
        return closed ? 0 : effectiveSpeedOverrideKmh > 0
                ? Math.min(edge.speedKmh(), effectiveSpeedOverrideKmh)
                : edge.speedKmh() / coefficient;
    }

    double travelSeconds(RoadEdge edge) {
        double speed = effectiveSpeed(edge);
        return speed <= 0 ? Double.POSITIVE_INFINITY : edge.lengthMeters() / (speed / 3.6);
    }
}
