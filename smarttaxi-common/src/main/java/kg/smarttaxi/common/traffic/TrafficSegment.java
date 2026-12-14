package kg.smarttaxi.common.traffic;

import java.time.Instant;

/** Public, non-sensitive road state used by maps and admin tools. */
public record TrafficSegment(
        Long roadEdgeId,
        long osmWayId,
        long fromNodeId,
        long toNodeId,
        String roadName,
        String direction,
        String congestionLevel,
        double congestionCoefficient,
        double baseSpeedKmh,
        double effectiveSpeedKmh,
        String source,
        Instant updatedAt,
        Instant validUntil,
        boolean closed,
        double lengthMeters,
        double fromLatitude,
        double fromLongitude,
        double toLatitude,
        double toLongitude
) { }
