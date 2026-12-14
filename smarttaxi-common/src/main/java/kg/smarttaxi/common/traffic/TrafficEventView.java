package kg.smarttaxi.common.traffic;

import java.time.Instant;

public record TrafficEventView(
        long id,
        long roadEdgeId,
        long osmWayId,
        String roadName,
        String direction,
        String congestionLevel,
        double coefficient,
        Instant startsAt,
        Instant endsAt,
        String reason,
        boolean closed,
        int priority,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt
) { }
